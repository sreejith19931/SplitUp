package com.finance.splitup.data

/**
 * Personal-row deletion tombstones (R11/R14).
 *
 * A deleted personal row is queued in encrypted prefs until the cloud delete
 * succeeds. The cloud copy also gets a tombstone document, so a later backup
 * restore can tell "deleted" from "never uploaded".
 */
object PersonalDeletePolicy {
    const val PENDING_KEY = "pending_personal_deletes"
    const val CLOUD_COLLECTION = "deleted_personal"

    fun keyFor(type: String, id: String): String = "$type/${id.trim()}"

    /** Firestore document id cannot contain '/'. */
    fun docId(key: String): String = key.replace("/", "__")

    fun parse(key: String): Pair<String, String>? {
        val at = key.indexOf('/')
        if (at <= 0 || at >= key.length - 1) return null
        val type = key.substring(0, at)
        val id = key.substring(at + 1)
        if (type !in setOf("expense", "income", "investment", "recurring")) return null
        return type to id
    }

    /** Keys that must be skipped when pulling cloud rows into Room. */
    fun skipSet(localPending: Set<String>, cloudTombstones: Set<String>): Set<String> =
        (localPending + cloudTombstones).map { it.trim() }.filter { it.isNotEmpty() }.toSet()

    fun nextPending(current: Set<String>, key: String): Set<String> =
        (current + key.trim()).filter { it.isNotBlank() }.toSet()
}

/** Removes the signed-in account from a shared group by account id or email (R15). */
object GroupSelfRemoval {
    fun withoutSelf(group: Group, uid: String, email: String?): Group {
        val me = email?.trim()?.lowercase().orEmpty()
        val removedAccountNames = group.memberAccounts
            .filter { account ->
                (uid.isNotBlank() && account.uid.trim() == uid.trim()) ||
                    (me.isNotBlank() && account.email.trim().equals(me, ignoreCase = true))
            }
            .map { it.name.trim() }
            .filter { it.isNotEmpty() }
        fun isSelfRow(name: String, index: Int): Boolean {
            if (name.equals("You", ignoreCase = true)) return true
            if (name.trim() in removedAccountNames) return true
            val paired = GroupIdentity.emailOf(group, name, index)
            return me.isNotBlank() && paired.equals(me, ignoreCase = true)
        }
        val keptMembers = group.members.filterIndexed { index, name -> !isSelfRow(name, index) }
        val keptPending = group.pendingMembers.filterNot { name ->
            name.equals("You", ignoreCase = true) ||
                (me.isNotBlank() && name.trim().equals(me, ignoreCase = true)) ||
                name.trim() in removedAccountNames
        }
        val keptAccounts = group.memberAccounts.filterNot { account ->
            (uid.isNotBlank() && account.uid.trim() == uid.trim()) ||
                (me.isNotBlank() && account.email.trim().equals(me, ignoreCase = true))
        }
        val keptEmails = if (me.isBlank()) group.memberEmails
        else group.memberEmails.filterNot { it.trim().equals(me, ignoreCase = true) }
        return group.copy(
            members = keptMembers,
            pendingMembers = keptPending,
            memberEmails = keptEmails,
            memberUids = if (uid.isBlank()) group.memberUids else group.memberUids.filterNot { it == uid },
            memberAccounts = keptAccounts
        )
    }
}

/** R17: the owner-email filter for pending approvals. */
object ApprovalOwnerFilter {
    fun matches(ownerEmail: String?, requestedOwner: String): Boolean {
        val wanted = requestedOwner.trim().lowercase()
        if (wanted.isEmpty()) return true
        return ownerEmail?.trim()?.lowercase() == wanted
    }
}

/** R16: last-writer-wins check for budget pull. */
object BudgetPullPolicy {
    fun shouldApply(localUpdatedAt: Long, remoteUpdatedAt: Long): Boolean =
        localUpdatedAt <= 0L || remoteUpdatedAt <= 0L || remoteUpdatedAt >= localUpdatedAt
}
