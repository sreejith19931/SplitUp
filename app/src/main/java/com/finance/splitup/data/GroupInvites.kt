package com.finance.splitup.data

import java.security.SecureRandom
import java.util.Base64

/**
 * An invite is a capability token, not the group id. The token is long and
 * random, works once, and expires after seven days.
 *
 * The preview document holds only what a person needs to decide: the group
 * name, the owner's display name and the member count. It never holds an
 * email, an amount or an expense.
 */
data class InvitePreview(
    val groupId: String,
    val groupName: String,
    val ownerName: String,
    val memberCount: Int,
    val createdAt: Long,
    val expiresAt: Long,
    val used: Boolean = false
) {
    fun isValid(now: Long): Boolean = !used && now < expiresAt
}

/** A request to join, written by the invited person and applied by the owner. */
data class JoinRequest(
    val groupId: String,
    val uid: String,
    val email: String,
    val name: String,
    val requestedAt: Long,
    /** The token the person used, so the owner can mark it used. */
    val token: String = ""
)

object GroupInvites {
    /** Seven days, in milliseconds. */
    const val VALIDITY_MS = 7L * 24L * 60L * 60L * 1000L

    /** 32 random bytes, base64url without padding: 43 characters. */
    const val TOKEN_BYTES = 32

    fun newToken(random: SecureRandom = SecureRandom()): String {
        val bytes = ByteArray(TOKEN_BYTES)
        random.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    /** A token is well formed when it is long enough and URL safe. */
    fun isWellFormed(token: String): Boolean =
        token.length >= 40 && token.all { it.isLetterOrDigit() || it == '-' || it == '_' }

    fun previewOf(
        group: Group,
        token: String,
        now: Long,
        ownerName: String = group.createdBy
    ): InvitePreview = InvitePreview(
        groupId = group.id,
        groupName = group.name,
        ownerName = ownerName,
        memberCount = group.members.size,
        createdAt = now,
        expiresAt = now + VALIDITY_MS,
        used = false
    )

    /** The invite link the owner shares. The group id alone is not enough. */
    fun link(groupId: String, token: String): String =
        "https://splitupfin.vercel.app/invite?groupId=$groupId&token=$token"

    /**
     * Reads the token and the group id from a link. Returns null when either is
     * missing, so an old link without a token cannot open a group.
     */
    fun parseLink(url: String?): Pair<String, String>? {
        if (url.isNullOrBlank()) return null
        val query = try {
            java.net.URI(url).rawQuery
        } catch (_: Exception) {
            null
        } ?: return null
        val params = query.split("&").mapNotNull { part ->
            val split = part.indexOf('=')
            if (split <= 0) null
            else part.substring(0, split) to java.net.URLDecoder.decode(part.substring(split + 1), "UTF-8")
        }.toMap()
        val groupId = params["groupId"] ?: params["id"] ?: return null
        val token = params["token"] ?: return null
        if (groupId.isBlank() || !isWellFormed(token)) return null
        return groupId to token
    }

    /** The owner may apply a request only when the invite is still valid. */
    fun canApply(preview: InvitePreview?, request: JoinRequest, now: Long): Boolean {
        if (preview == null || !preview.isValid(now)) return false
        if (preview.groupId != request.groupId) return false
        return request.uid.isNotBlank() && request.email.isNotBlank()
    }

    /**
     * The member list after the owner applies a request, without duplicates.
     * Deduplication is by account (email/uid), never by display name: two
     * accounts can share a name and both must keep their own row.
     */
    fun membersAfterJoin(group: Group, request: JoinRequest): List<String> {
        val name = request.name.ifBlank { request.email.substringBefore("@") }
        val email = request.email.trim().lowercase()
        val uid = request.uid.trim()
        val alreadyMemberByAccount =
            (email.isNotBlank() && group.memberEmails.any { it.trim().lowercase() == email }) ||
                (email.isNotBlank() && group.memberAccounts.any { it.email.trim().lowercase() == email }) ||
                (uid.isNotBlank() && group.memberAccounts.any { it.uid.trim() == uid }) ||
                (uid.isNotBlank() && group.memberUids.any { it.trim() == uid })
        if (alreadyMemberByAccount) return group.members
        // A member row with this exact name and no known different address is
        // the same already-added row (covers a list without an email entry).
        val sameName = group.members.firstOrNull { it.trim().equals(name, ignoreCase = true) }
        if (sameName != null) {
            val paired = GroupIdentity.emailOf(group, sameName)
            if (paired.isBlank() || paired.equals(email, ignoreCase = true)) return group.members
        }
        return group.members + name
    }
}
