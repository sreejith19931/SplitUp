package com.finance.splitup.data

import kotlinx.serialization.Serializable
import androidx.compose.runtime.Immutable
import java.util.UUID

@Immutable
@Serializable
data class GroupExpense(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "",
    val amount: Double = 0.0,
    val paidBy: String = "",
    val date: String = "Today",
    val splitAmong: List<String> = emptyList(),
    val currency: String = Currencies.EUR,
    val splitMode: String = "EQUAL",
    val memberSplits: Map<String, Double> = emptyMap(),
    val category: String = ExpenseCategories.OTHER,
    val receiptImagePath: String? = null,
    val receiptUrl: String? = null,
    val lineItems: List<ReceiptLineItem> = emptyList(),
    // The exchange rate of the day this expense was entered: how many units of
    // `currency` one euro bought. A later rate refresh must not change a past
    // balance, so the stored rate wins. 0 = a row from before this field
    // existed; it converts with the live rate.
    val fxRateToEur: Double = 0.0,
    // When that rate was fetched, in milliseconds (shown next to a converted
    // balance). 0 when the row needs no conversion.
    val fxRateDate: Long = 0L,
    // Milliseconds of the last local edit of THIS expense. Drives per-expense
    // last-writer-wins during cloud sync (0 = legacy rows created before the
    // field existed — treated as oldest).
    val updatedAt: Long = 0L
)

@Immutable
@Serializable
data class Group(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val type: String = "", // "Roommates", "Trip", "Dinner", "Other"
    val members: List<String> = emptyList(),
    val pendingMembers: List<String> = emptyList(),
    val memberUids: List<String> = emptyList(),
    val memberEmails: List<String> = emptyList(),
    // The member list keyed by account id. New groups write this from the first
    // save; older groups leave it empty and are mapped by GroupMembers.of().
    val memberAccounts: List<GroupMember> = emptyList(),
    val expenses: List<GroupExpense> = emptyList(),
    val createdBy: String = "",
    // Gap #12/#13: the owner is identified by account, not by display name.
    // Written on create and on migration of an older group. Older documents
    // have no value here and fall back to [GroupOwnership].
    val ownerEmail: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    val emoji: String = "✈️",
    val colorHex: String = "#3B82F6",
    @com.google.firebase.firestore.PropertyName("isArchived")
    var isArchived: Boolean = false,
    @com.google.firebase.firestore.PropertyName("requireApproval")
    var requireApproval: Boolean = true,
    // Expense ids deleted on SOME device. Append-only tombstone list carried
    // inside the group doc so a stale device can never resurrect a deleted
    // expense when it pushes its mirror, and a push can keep (adopt) a
    // concurrently-added expense from another device instead of deleting it.
    @com.google.firebase.firestore.PropertyName("deletedExpenseIds")
    val deletedExpenseIds: List<String> = emptyList(),
    // Names and emails of members a device removed. Without this list a removal
    // could not leave one phone: removing the LAST pending invite left the local
    // pending list empty, the push merge then took the cloud list back, and the
    // invite returned after every sync.
    @com.google.firebase.firestore.PropertyName("removedMemberKeys")
    val removedMemberKeys: List<String> = emptyList()
) {
    val allMembers: List<String>
        get() = (members + invitedMembers).distinct()

    /**
     * Pending invites that have not joined yet. A person who accepted can be
     * left in `pendingMembers` by an older client, which listed them twice:
     * once as a member and once as "(Pending)". A pending row that names a
     * joined member is noise, so it is not shown and not counted.
     */
    val invitedMembers: List<String>
        get() = pendingMembers.filterNot { p ->
            // Exact text only: an older client leaves the row it accepted behind
            // word for word, while a real invite for another account can differ
            // in little more than the capitalisation of the same name.
            members.any { it.trim() == p.trim() }
        }



    /**
     * Keeps the owner fields a cloud copy lost. An older client does not know
     * `ownerEmail` and rewrites the whole document without it, which made the
     * creator a plain member: the menu lost "Delete Group" and every owner
     * control with it (two-phone test, 10 Dec).
     */
    fun keepingKnownOwner(local: Group?): Group {
        if (local == null) return this
        return copy(
            createdBy = createdBy.ifBlank { local.createdBy },
            ownerEmail = ownerEmail.ifBlank { local.ownerEmail }
        )
    }

    /**
     * Drops every member, invite, uid and email that [removedMemberKeys] names.
     *
     * A pending row holds a display NAME, and a shared name must never be a
     * removal key (it would delete the other namesake). The address is the safe
     * key, so a pending row is also dropped when the address paired to its slot
     * is a removed key. [memberEmails] is positionally aligned with
     * `members ++ pendingMembers`, which is what makes that pairing possible.
     */
    fun prunedRemovedMembers(): Group {
        val keys = removedMemberKeys.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        if (keys.isEmpty()) return this
        fun gone(value: String) = value.trim().lowercase() in keys
        val rows = members + pendingMembers
        val aligned = memberEmails.map { it.trim().lowercase() }
        val paired = if (aligned.size == rows.size) aligned else emptyList()
        fun pairedAddressGone(index: Int): Boolean {
            val address = paired.getOrNull(index).orEmpty()
            return address.contains('@') && address in keys
        }
        return copy(
            members = members.filterNot { gone(it) },
            pendingMembers = pendingMembers.filterIndexed { i, name ->
                !gone(name) && !pairedAddressGone(members.size + i)
            },
            memberEmails = memberEmails.filterNot { gone(it) },
            memberUids = memberUids.filterNot { gone(it) },
            // Account rows are identity: a removed account id/email must not
            // survive here or it can be picked as the next owner.
            memberAccounts = memberAccounts.filterNot { account ->
                gone(account.uid) || gone(account.email) || gone(account.name)
            }
        )
    }
}

/**
 * Picks the row that belongs to the signed-in account.
 *
 * Display names are not unique, so a name match alone labelled the other
 * account "You (Creator)" too. The paired email decides when the name is
 * unique; when two rows share a name the pairing cannot tell them apart, so
 * the creator row (and, for the owner, only the creator row) is used.
 */
object GroupIdentity {

    /**
     * Pairs every member row with its email by giving each row a DISTINCT
     * address. [GroupMemberEmails.of] answers "which address fits this name"
     * and gives up when two rows share a name; this one first gives the owner
     * email to the creator row, then hands the remaining addresses out one at a
     * time. Without it, two namesakes could not be told apart at all, so the
     * owner could not remove the other account and both rows read "You".
     */
    fun emailOf(group: Group, member: String, index: Int = -1): String {
        val row = member.trim()
        if (row.isEmpty()) return ""
        if (row.contains('@')) return row.lowercase()
        // members first, then invites, without de-duplication: the index must
        // line up with the row the screen drew, even when two rows are equal.
        val rows = (group.members + group.invitedMembers).map { it.trim() }.filter { it.isNotEmpty() }
        if (rows.isEmpty()) return ""
        val emails = group.memberEmails.map { it.trim().lowercase() }
            .filter { it.contains('@') }.distinct()

        fun key(value: String) = value.lowercase().replace(" ", "").replace(".", "").replace("_", "").replace("-", "")

        // Position based: two rows can hold the very same text, so a map keyed by
        // the name would hand both rows one address.
        val used = mutableSetOf<String>()
        val assigned = MutableList(rows.size) { "" }

        fun assign(at: Int, email: String) {
            assigned[at] = email
            used += email
        }

        // 1. The creator row belongs to the owner account — anchored by
        // ownerEmail even when memberEmails is empty (an invite-pending copy
        // of a group often carries no member addresses at all).
        val owner = group.ownerEmail.trim().lowercase()
        val creator = group.createdBy.trim()
        if (owner.contains('@') && creator.isNotBlank()) {
            val at = rows.indexOfFirst { it == creator }.takeIf { it >= 0 }
                ?: rows.indices.filter { rows[it].equals(creator, ignoreCase = true) }
                    .takeIf { it.size == 1 }?.first()
            if (at != null && assigned[at].isBlank()) assign(at, owner)
        }
        // Namesake guard: two rows whose texts normalise to the same key (the
        // same name differing in case or spacing) cannot be told apart by the
        // key — key-matching one of them would pair the WRONG address.
        val rowKeyCounts = rows.groupingBy { key(it) }.eachCount()

        // 2. Rows whose name is exactly the address' user part.
        rows.indices.forEach { i ->
            if (assigned[i].isNotBlank()) return@forEach
            if (rowKeyCounts[key(rows[i])] != 1) return@forEach
            val matches = emails.filter { it !in used && key(it.substringBefore('@')) == key(rows[i]) }
            if (matches.size == 1) assign(i, matches.first())
        }
        // 3. A display name longer than its address ("Akshay Narayan
        // Sivasubramanian" vs akshay@): a prefix counts when only one is left.
        rows.indices.forEach { i ->
            if (assigned[i].isNotBlank()) return@forEach
            if (rowKeyCounts[key(rows[i])] != 1) return@forEach
            val partial = emails.filter { it !in used }.filter { email ->
                val local = key(email.substringBefore('@'))
                local.length >= 4 && (local.startsWith(key(rows[i])) || key(rows[i]).startsWith(local))
            }
            if (partial.size == 1) assign(i, partial.first())
        }
        // 4. Positional pairing for whatever is left. The stored format pairs
        // members[i] with memberEmails[i], so equal leftovers pair by
        // position; identical/namesake rows (same normalised text) consume
        // the remaining addresses in order.
        val leftRows = rows.indices.filter { assigned[it].isBlank() }
        val leftEmails = emails.filter { it !in used }
        if (leftRows.isNotEmpty() && leftEmails.isNotEmpty() &&
            (leftRows.size == leftEmails.size || leftRows.all { key(rows[it]) == key(rows[leftRows.first()]) })
        ) {
            for (i in leftEmails.indices) assign(leftRows[i], leftEmails[i])
        }

        if (index in rows.indices) return assigned[index]
        // No index given: only an EXACT text match may borrow that row's
        // address. A case-insensitive first match would hand a namesake row
        // (same name, other account) the wrong address.
        val at = rows.indexOfFirst { it == row }
        return if (at >= 0) assigned[at] else ""
    }

    /**
     * True when my account joined the group. An address in `memberEmails` does
     * NOT count: an invite stores the invited person's address there, and
     * treating it as membership hid the "Accept Invitation" banner from the very
     * person who was invited (two-phone QA, 11 Dec).
     */
    fun isJoinedMember(group: Group, selfName: String, selfEmail: String): Boolean =
        group.members.withIndex().any { (index, name) -> isMe(group, name, selfName, selfEmail, index) }

    fun isMe(group: Group, member: String, selfName: String, selfEmail: String, index: Int = -1): Boolean {
        val row = member.trim()
        if (row.isEmpty()) return false
        if (row.equals("You", ignoreCase = true)) return true
        val me = selfEmail.trim().lowercase()
        val paired = emailOf(group, row, index)
        if (paired.isNotBlank() && me.isNotBlank()) return paired == me
        // Namesakes: two accounts can carry the same name differing only in
        // capitalisation, and a loose match made BOTH rows resolve as the
        // signed-in user (QA two-phone test, 10 Dec). When the group carries
        // any account addresses, a row must match self's name EXACTLY to
        // resolve as self; only addressless legacy groups keep the loose
        // case-insensitive fallback.
        val groupHasAddresses = group.memberEmails.any { it.contains('@') } || group.ownerEmail.contains('@')
        return if (groupHasAddresses) row == selfName.trim()
        else row.equals(selfName.trim(), ignoreCase = true)
    }
}

/**
 * Decides whether an invite target is the signed-in account, or is already in
 * the group.
 *
 * A known email decides on its own. Display names are not unique: two people
 * can have the same name, and a name match used to make the second account
 * look like the first one, so its invite was dropped without a message
 * (QA two-phone test, 10 Dec). The name check stays only for entries that
 * carry no address at all.
 */
/**
 * R28: lines up member addresses with the final member rows, in order, even
 * when "self" is not the first row or a namesake is first.
 */
object GroupRename {
    /**
     * R23: rename only the signed-in account's own row, account entry and
     * (when the old name is unique) expense attribution. Returns null when
     * nothing changes. Never touches a namesake's row, attribution or account.
     */
    fun renameSelf(
        group: Group,
        oldName: String,
        newName: String,
        myEmail: String,
        myUid: String
    ): Group? {
        val me = myEmail.trim().lowercase()
        val uid = myUid.trim()
        val rows = group.members
        val selfIndices = rows.indices.filter { index ->
            val paired = GroupIdentity.emailOf(group, rows[index], index)
            if (paired.isNotBlank()) return@filter me.isNotBlank() && paired.equals(me, ignoreCase = true)
            // Without a paired address, match the account only when its name row
            // is unambiguous; a shared name must never select both namesakes.
            val accountMatches = group.memberAccounts.filter { acc ->
                (uid.isNotBlank() && acc.uid.trim() == uid) ||
                    (me.isNotBlank() && acc.email.trim().equals(me, ignoreCase = true))
            }
            accountMatches.size == 1 &&
                rows.count { it.trim().equals(accountMatches.first().name.trim(), ignoreCase = true) } == 1 &&
                accountMatches.first().name.trim().equals(rows[index].trim(), ignoreCase = true)
        }
        // No account data at all (a legacy guest group): fall back to the old
        // exact creator-name row so the existing single-account behaviour stays.
        val effectiveSelf = if (selfIndices.isNotEmpty()) selfIndices else {
            if (me.isBlank() && uid.isBlank() && group.createdBy.trim().equals(oldName.trim(), ignoreCase = false)) {
                rows.indices.filter { rows[it].trim() == oldName.trim() }
            } else emptyList()
        }
        val myRowText = effectiveSelf.map { rows[it].trim() }.firstOrNull() ?: oldName.trim()
        val otherNamesakes = rows.indices.any { index ->
            index !in effectiveSelf && rows[index].equals(myRowText, ignoreCase = true)
        }
        val ownedAccount = group.memberAccounts.firstOrNull { acc ->
            (uid.isNotBlank() && acc.uid.trim() == uid) ||
                (me.isNotBlank() && acc.email.trim().equals(me, ignoreCase = true))
        }
        val needsMemberUpdate = effectiveSelf.isNotEmpty()
        val isOwnerAccount = group.ownerEmail.isBlank() ||
            (me.isNotBlank() && group.ownerEmail.trim().equals(me, ignoreCase = true))
        val needsCreatorUpdate = isOwnerAccount && group.createdBy.trim() == myRowText &&
            (group.createdBy.trim().equals(oldName.trim(), ignoreCase = true) ||
                (ownedAccount != null && group.createdBy.trim() == ownedAccount.name.trim()))
        val safeNameRewrite = !otherNamesakes
        val needsExpenseUpdate = safeNameRewrite && group.expenses.any {
            it.paidBy.equals(oldName, ignoreCase = true) ||
                it.splitAmong.any { s -> s.equals(oldName, ignoreCase = true) } ||
                it.memberSplits.keys.any { k -> k.equals(oldName, ignoreCase = true) }
        }
        if (!needsMemberUpdate && !needsCreatorUpdate && !needsExpenseUpdate) return null
        val updatedMembers = rows.mapIndexed { index, row ->
            if (index in effectiveSelf) newName else row
        }
        val updatedExpenses = if (safeNameRewrite) group.expenses.map { exp ->
            val updatedPaidBy = if (exp.paidBy.equals(oldName, ignoreCase = true)) newName else exp.paidBy
            val updatedSplitAmong = exp.splitAmong.map { if (it.equals(oldName, ignoreCase = true)) newName else it }
            val updatedSplits = exp.memberSplits.mapKeys { if (it.key.equals(oldName, ignoreCase = true)) newName else it.key }
            val touched = !updatedPaidBy.equals(exp.paidBy) || updatedSplitAmong != exp.splitAmong || updatedSplits.keys != exp.memberSplits.keys
            exp.copy(
                paidBy = updatedPaidBy,
                splitAmong = updatedSplitAmong,
                memberSplits = updatedSplits,
                updatedAt = if (touched) System.currentTimeMillis() else exp.updatedAt
            )
        } else group.expenses
        val updatedAccounts = group.memberAccounts.map { acc ->
            if ((uid.isNotBlank() && acc.uid.trim() == uid) ||
                (me.isNotBlank() && acc.email.trim().equals(me, ignoreCase = true))
            ) acc.copy(name = newName) else acc
        }
        return group.copy(
            members = updatedMembers,
            createdBy = if (needsCreatorUpdate) newName else group.createdBy,
            memberAccounts = updatedAccounts,
            expenses = updatedExpenses,
            updatedAt = System.currentTimeMillis()
        )
    }
}

object GroupEmailAlignment {
    fun align(
        finalMembers: List<String>,
        finalPending: List<String>,
        selfName: String,
        selfEmail: String,
        providedEmails: List<String>
    ): List<String> {
        val rows = finalMembers + finalPending
        val me = selfEmail.trim().lowercase()
        val inviteEmails = providedEmails.map { it.trim().lowercase() }
            .filter { it.contains('@') && it != me }
        val used = mutableSetOf<String>()
        val result = MutableList(rows.size) { "" }
        var selfRowPlaced = false
        // First pass: known addresses and self.
        rows.forEachIndexed { index, row ->
            val r = row.trim()
            when {
                r.contains('@') -> {
                    val e = r.lowercase()
                    result[index] = e
                    used += e
                }
                !selfRowPlaced && me.isNotBlank() && r == selfName.trim() -> {
                    result[index] = me
                    used += me
                    selfRowPlaced = true
                }
            }
        }
        // Second pass: match a provided address by its local part when unique.
        val leftovers = inviteEmails.filter { it !in used }
        rows.forEachIndexed { index, row ->
            if (result[index].isNotBlank()) return@forEachIndexed
            val key = row.trim().lowercase().replace(" ", "").replace(".", "").replace("_", "").replace("-", "")
            val exact = leftovers.filter { email ->
                email.substringBefore('@').replace(" ", "").replace(".", "").replace("_", "").replace("-", "") == key
            }
            if (exact.size == 1 && exact.first() !in used) {
                result[index] = exact.first()
                used += exact.first()
            }
        }
        // Third pass: pair the rest in order.
        val remaining = leftovers.filter { it !in used }
        var next = 0
        rows.forEachIndexed { index, _ ->
            if (result[index].isBlank() && next < remaining.size) {
                result[index] = remaining[next++]
            }
        }
        return result
    }
}

object GroupMembership {

    fun isSelf(
        name: String,
        email: String,
        selfName: String,
        selfEmail: String,
        nameMatches: (String) -> Boolean = { it.equals(selfName.trim(), ignoreCase = true) }
    ): Boolean {
        val e = email.trim().lowercase()
        if (e.isNotBlank()) return e == selfEmail.trim().lowercase()
        return nameMatches(name.trim())
    }

    fun isAlreadyIn(
        group: Group,
        name: String,
        email: String,
        nameMatches: (String) -> Boolean = { n ->
            group.members.any { it.trim().equals(n, ignoreCase = true) } ||
                group.pendingMembers.any { it.trim().equals(n, ignoreCase = true) }
        }
    ): Boolean {
        val e = email.trim().lowercase()
        if (e.isNotBlank()) {
            return group.memberEmails.any { it.trim().lowercase() == e } ||
                group.members.any { it.trim().lowercase() == e }
        }
        return nameMatches(name.trim())
    }
}

/**
 * Decides who owns a group: who may delete it, approve requests and remove
 * members.
 *
 * Gap #12/#13: ownership used to be a display-name match, so a second account
 * with the same name could act as the owner, and an empty `createdBy` made every
 * member an owner. The account email or uid now decides. A display name is only
 * accepted for older groups when exactly one member has that name.
 */
object GroupOwnership {

    /**
     * Stamps the owner account on a group that lost it, when the stored creator
     * is this account and its email is in the group. The display name must
     * match exactly: a namesake must not adopt someone else's group.
     */
    fun adoptMissingOwner(group: Group, uid: String?, email: String?, displayName: String?): Group {
        if (group.ownerEmail.isNotBlank()) return group
        val me = email?.trim()?.lowercase().orEmpty()
        if (me.isBlank()) return group
        val creator = group.createdBy.trim()
        if (creator.isBlank()) return group
        val mine = (!displayName.isNullOrBlank() && creator == displayName.trim()) ||
            (!uid.isNullOrBlank() && creator == uid.trim())
        if (!mine) return group
        if (!group.memberEmails.any { it.trim().equals(me, ignoreCase = true) }) return group
        return group.copy(ownerEmail = me)
    }

    fun isOwner(group: Group, uid: String?, email: String?, displayName: String?): Boolean {
        val myEmail = email?.trim()?.lowercase().orEmpty()
        val ownerEmail = group.ownerEmail.trim().lowercase()
        if (ownerEmail.isNotBlank()) return myEmail.isNotBlank() && ownerEmail == myEmail

        val createdBy = group.createdBy.trim()
        if (createdBy.isBlank()) return false
        if (createdBy.equals("You", ignoreCase = true)) return true

        val myUid = uid?.trim().orEmpty()
        if (myUid.isNotBlank() && createdBy.equals(myUid, ignoreCase = true)) return true
        if (myEmail.isNotBlank() && createdBy.equals(myEmail, ignoreCase = true)) return true

        // Legacy display-name value. Safe only while the name is unique in the
        // group: with two "Sreejith" accounts neither one becomes the owner.
        if (displayName.isNullOrBlank() || !createdBy.equals(displayName.trim(), ignoreCase = true)) return false
        val sameName = group.members.count { it.equals(createdBy, ignoreCase = true) } +
            group.pendingMembers.count { it.equals(createdBy, ignoreCase = true) }
        return sameName <= 1
    }

    /**
     * The word to show after "Created by", or null when nothing readable is
     * stored. Never returns a Firebase user id: an older build stamped the uid
     * into `createdBy`, and the header printed it to the user.
     *
     * Order: my account -> "You"; a real display name -> that name; the member
     * row that holds the owner email -> that name; the owner email's first part.
     * [userId] is my own account id: when an older build stamped the creator's
     * id here, only my own id is known to be a name, so only that one becomes
     * "You" and the header keeps its line instead of showing an id.
     */
    fun creatorLabel(group: Group, email: String?, displayName: String?, userId: String? = null): String? {
        val me = email?.trim()?.lowercase().orEmpty()
        val ownerEmail = group.ownerEmail.trim().lowercase()
        if (ownerEmail.isNotBlank() && me.isNotBlank() && ownerEmail == me) return "You"

        val createdBy = group.createdBy.trim()
        if (createdBy.equals("You", ignoreCase = true)) return "You"
        if (!userId.isNullOrBlank() && createdBy.equals(userId.trim(), ignoreCase = true)) return "You"
        // Only while the group has no owner email: with one, a namesake must
        // not read as the creator (two-phone test, 10 Dec).
        if (ownerEmail.isBlank() && !displayName.isNullOrBlank() && createdBy.equals(displayName.trim(), ignoreCase = true)) return "You"
        if (createdBy.isNotBlank() && !looksLikeUserId(createdBy)) return createdBy

        if (ownerEmail.isNotBlank()) {
            val memberName = group.allMembers.firstOrNull {
                GroupMemberEmails.of(group, it).equals(ownerEmail, ignoreCase = true)
            }
            if (!memberName.isNullOrBlank() && !looksLikeUserId(memberName)) return memberName
            return ownerEmail.substringBefore("@")
        }
        return null
    }
}

/**
 * The one place that pairs a member name with an email address.
 *
 * A group stores two separate lists: `members` (grows in join order) and
 * `memberEmails` (grows in invite order). They differ in length and in order,
 * so `memberEmails[members.indexOf(name)]` hands back ANOTHER member's address.
 * That mis-pairing decided "is this me?" and moved one member's whole balance
 * onto another member, and it changed again every time a list grew.
 *
 * The pairing here uses the name only, never a position:
 *  - a member row that is an email address is its own email;
 *  - otherwise the ONE email whose part before "@" equals the name (spaces,
 *    dots, underscores and dashes ignored) is that member's email;
 *  - when no email matches, or more than one could, the answer is "" — the
 *    caller must treat that as "cannot tell", not as a guess.
 */
object GroupMemberEmails {

    private fun clean(value: String): String =
        value.trim().lowercase().replace(" ", "").replace(".", "").replace("_", "").replace("-", "")

    fun of(group: Group, member: String): String {
        val name = member.trim()
        if (name.isEmpty()) return ""
        if (name.contains('@')) return name.lowercase()
        val key = clean(name)
        if (key.isEmpty()) return ""

        val emails = group.memberEmails.map { it.trim().lowercase() }
            .filter { it.contains('@') }
            .distinct()

        val exact = emails.filter { clean(it.substringBefore('@')) == key }
        if (exact.size == 1) return exact.first()
        if (exact.size > 1) return ""

        // Display names are often longer than the address ("Akshay Narayan
        // Sivasubramanian" vs akshaynarayan@): accept a one-way prefix, but only
        // when exactly one email can be the answer.
        val partial = emails.filter { email ->
            val local = clean(email.substringBefore('@'))
            local.length >= 4 && (local.startsWith(key) || key.startsWith(local))
        }
        return if (partial.size == 1) partial.first() else ""
    }

    /** True when more than one member or invite row carries this name. */
    fun sharedName(group: Group, member: String): Boolean {
        val key = clean(member)
        if (key.isEmpty()) return false
        return (group.members + group.pendingMembers).count { clean(it) == key } > 1
    }

    /** Every member of [group] paired with its email ("" when unknown). */
    fun byMember(group: Group): Map<String, String> = group.allMembers.associateWith { of(group, it) }
}

/** Firebase user ids are 20 or more characters, with no space and no "@". */
fun looksLikeUserId(value: String): Boolean =
    value.length >= 20 && !value.contains('@') && value.none { it.isWhitespace() }

/**
 * Takes the id from the Firestore document path.
 *
 * A cloud group document that has no `id` field deserializes with a NEW random
 * id, because [Group.id] defaults to a random UUID. Every pull then looked like
 * a brand-new group: it was inserted locally and pushed back as ANOTHER cloud
 * document, so one group became many (Saturday Plan split into ten copies in
 * eight seconds). A group read from the cloud must always keep the id of the
 * document it came from.
 */
fun Group.withDocumentId(documentId: String): Group = if (id == documentId) this else copy(id = documentId)

@Immutable
data class Settlement(
    val from: String,
    val to: String,
    val amount: Double
)

@Immutable
@Serializable
data class AppContact(
    val name: String,
    val email: String,
    val isSplitUpMember: Boolean = false,
    val upiVpa: String = "",
    val paypalHandle: String = "",
    val venmoHandle: String = "",
    val revolutHandle: String = ""
)

object SampleContacts {
    fun loadDeviceContacts(context: android.content.Context): List<AppContact> {
        val list = mutableListOf<AppContact>()
        try {
            val emailCursor = context.contentResolver.query(
                android.provider.ContactsContract.CommonDataKinds.Email.CONTENT_URI,
                arrayOf(
                    android.provider.ContactsContract.CommonDataKinds.Email.DISPLAY_NAME,
                    android.provider.ContactsContract.CommonDataKinds.Email.ADDRESS
                ),
                null,
                null,
                null
            )
            emailCursor?.use {
                val nameIdx = it.getColumnIndex(android.provider.ContactsContract.CommonDataKinds.Email.DISPLAY_NAME)
                val emailIdx = it.getColumnIndex(android.provider.ContactsContract.CommonDataKinds.Email.ADDRESS)
                while (it.moveToNext()) {
                    val name = if (nameIdx >= 0) it.getString(nameIdx) else "Contact"
                    val email = if (emailIdx >= 0) it.getString(emailIdx) else ""
                    if (!name.isNullOrBlank() && !email.isNullOrBlank()) {
                        list.add(AppContact(name = name, email = email, isSplitUpMember = email.endsWith("@splitup.app") || email.endsWith("@splitup.finance") || email.contains("splitup")))
                    }
                }
            }

            val phoneCursor = context.contentResolver.query(
                android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                null,
                null,
                null
            )
            phoneCursor?.use {
                val nameIdx = it.getColumnIndex(android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val phoneIdx = it.getColumnIndex(android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (it.moveToNext()) {
                    val name = if (nameIdx >= 0) it.getString(nameIdx) else "Contact"
                    val phone = if (phoneIdx >= 0) it.getString(phoneIdx) else ""
                    if (!name.isNullOrBlank() && !phone.isNullOrBlank()) {
                        list.add(AppContact(name = name, email = phone, isSplitUpMember = false))
                    }
                }
            }
        } catch (_: Exception) {}
        return list.distinctBy { it.email.lowercase() }
    }
}

object SampleGroups {
    val initialGroups = listOf(
        Group(
            id = "group_1",
            name = "Apartment 4B Roommates",
            type = "Roommates",
            members = listOf("You", "Alice", "Bob"),
            expenses = listOf(
                GroupExpense(
                    title = "Electric Bill",
                    amount = 120.0,
                    paidBy = "You",
                    date = "Oct 24",
                    splitAmong = listOf("You", "Alice", "Bob"),
                    currency = Currencies.EUR
                ),
                GroupExpense(
                    title = "Internet Monthly",
                    amount = 60.0,
                    paidBy = "Alice",
                    date = "Oct 22",
                    splitAmong = listOf("You", "Alice", "Bob"),
                    currency = Currencies.EUR
                ),
                GroupExpense(
                    title = "Groceries Stock",
                    amount = 90.0,
                    paidBy = "Bob",
                    date = "Oct 20",
                    splitAmong = listOf("You", "Alice", "Bob"),
                    currency = Currencies.EUR
                )
            )
        ),
        Group(
            id = "group_2",
            name = "Weekend Tahoe Trip",
            type = "Trip",
            members = listOf("You", "Charlie", "David", "Eve"),
            expenses = listOf(
                GroupExpense(
                    title = "Cabin Rental",
                    amount = 600.0,
                    paidBy = "You",
                    date = "Oct 15",
                    splitAmong = listOf("You", "Charlie", "David", "Eve"),
                    currency = Currencies.EUR
                ),
                GroupExpense(
                    title = "Gas & Tolls",
                    amount = 80.0,
                    paidBy = "Charlie",
                    date = "Oct 15",
                    splitAmong = listOf("You", "Charlie", "David", "Eve"),
                    currency = Currencies.EUR
                )
            )
        ),
        Group(
            id = "group_3",
            name = "Friday Dinner Club",
            type = "Dinner",
            members = listOf("You", "Alice", "Frank", "Grace"),
            expenses = listOf(
                GroupExpense(
                    title = "Italian Bistro",
                    amount = 160.0,
                    paidBy = "You",
                    date = "Oct 18",
                    splitAmong = listOf("You", "Alice", "Frank", "Grace"),
                    currency = Currencies.EUR
                )
            )
        )
    )
}
