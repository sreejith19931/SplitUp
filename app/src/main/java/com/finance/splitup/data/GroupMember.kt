package com.finance.splitup.data

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

/**
 * One joined member, keyed by the account id.
 *
 * A display name is not an identity: the same person can be in a group twice
 * (two accounts, one name). The account id decides who is who; the name and the
 * email are only data beside it.
 */
@Immutable
@Serializable
data class GroupMember(
    val uid: String = "",
    val name: String = "",
    val email: String = ""
)

/**
 * The member list of a group, with the account ids.
 *
 * New groups store [Group.memberAccounts] from the first save. Older groups only
 * have the parallel lists `members` / `memberEmails` / `memberUids`, and those
 * cannot be trusted to line up: a uid list can hold a stale entry, so pairing a
 * name to an id would be a guess. This object maps what the data proves and
 * leaves the rest empty, so the caller can say so instead of picking wrong.
 */
object GroupMembers {

    /**
     * The members of [group] with their account ids.
     *
     * The stored list wins. A member the stored list does not know is added with
     * an empty id, because a name alone cannot prove an account.
     */
    fun of(group: Group): List<GroupMember> {
        val removed = group.removedMemberKeys
            .map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        fun isRemoved(account: GroupMember): Boolean {
            if (removed.isEmpty()) return false
            return account.uid.trim().lowercase() in removed ||
                account.email.trim().lowercase() in removed ||
                account.name.trim().lowercase() in removed
        }
        val stored = group.memberAccounts.filterNot(::isRemoved)
        if (stored.isNotEmpty()) {
            val known = stored.map { key(it.name) }.toMutableSet()
            val extra = group.members
                .filter { key(it) !in known }
                .map { GroupMember(uid = "", name = it, email = GroupMemberEmails.of(group, it)) }
            return stored + extra
        }

        // Old group: one member and exactly one stored id is proof. Anything
        // else stays unmapped, so the transfer dialog can refuse clearly.
        val onlyId = group.memberUids.filter { it.isNotBlank() }.distinct()
        val proven = if (group.members.size == 1 && onlyId.size == 1) onlyId.first() else ""
        return group.members.map { name ->
            GroupMember(
                uid = proven,
                name = name,
                email = GroupMemberEmails.of(group, name)
            )
        }
    }

    /** The next owner: the first other member that has an account id and an email. */
    fun nextOwner(members: List<GroupMember>, myUid: String): GroupMember? =
        members.firstOrNull { member ->
            member.uid.isNotBlank() && member.uid != myUid && member.email.contains('@')
        }

    /** True when this member can take the group over. */
    fun canOwn(member: GroupMember, myUid: String): Boolean =
        member.uid.isNotBlank() && member.uid != myUid && member.email.contains('@')

    /** Members this app cannot tie to an account. */
    fun unmapped(members: List<GroupMember>): List<GroupMember> =
        members.filter { it.uid.isBlank() }

    /**
     * The group with its account list filled in. The result is written on the
     * next save; loading never forces a write.
     */
    fun withAccounts(group: Group): Group {
        val accounts = of(group)
        return if (accounts == group.memberAccounts) group else group.copy(memberAccounts = accounts)
    }

    /** One entry for an account, with its data. */
    fun entry(uid: String, name: String, email: String): GroupMember =
        GroupMember(uid = uid.trim(), name = name.trim(), email = email.trim().lowercase())

    /** Adds/replaces the signed-in account row after accepting an invite (R19). */
    fun withSelfAccount(group: Group, uid: String, name: String, email: String): Group {
        val me = email.trim().lowercase()
        val account = entry(uid, name, me)
        val rest = of(group).filterNot { existing ->
            (uid.isNotBlank() && existing.uid.trim() == uid.trim()) ||
                (me.isNotBlank() && existing.email.trim().equals(me, ignoreCase = true))
        }
        return group.copy(memberAccounts = rest + account)
    }

    private fun key(name: String): String = name.trim().lowercase()
}
