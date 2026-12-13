package com.finance.splitup.data

/**
 * Who may own a group after the current owner hands it over.
 *
 * A group has one owner, and only the owner may delete it, approve a change or
 * remove a member. When the owner leaves or deletes the account, the group must
 * get a new owner first, or every change waits for someone who will never
 * answer. This object holds the decision only: no network, no Android.
 *
 * The next owner is picked by ACCOUNT ID. A display name is not an identity:
 * two accounts can share one name, and pairing by name handed the group to the
 * wrong one (two-phone test, 12 Dec). Older groups that carry no account ids are
 * refused with a clear reason instead of a guess.
 */
data class TransferTarget(val uid: String, val email: String, val name: String)

sealed class TransferDecision {
    data class Transfer(val target: TransferTarget) : TransferDecision()

    /** No joined member has an account id and an address, so nobody can take over. */
    object NoAddressableMember : TransferDecision()

    /** The group is older than account ids: its members cannot be told apart. */
    data class UnmappedMembers(val names: List<String>) : TransferDecision()

    /** The caller is not the owner of this group. */
    object NotOwner : TransferDecision()

    /** The requested account is not a joined member of this group. */
    data class NotAMember(val uid: String) : TransferDecision()
}

object OwnershipTransfer {

    /**
     * Picks the next owner.
     *
     * With no [requestedUid], the first joined member in list order that has an
     * account id and a usable address becomes the target. With [requestedUid],
     * that exact account must be a joined member.
     */
    fun decide(
        group: Group,
        currentEmail: String,
        currentUid: String,
        requestedUid: String? = null
    ): TransferDecision {
        val me = currentEmail.trim().lowercase()
        if (me.isBlank() || !GroupOwnership.isOwner(group, null, me, null)) {
            return TransferDecision.NotOwner
        }

        val members = GroupMembers.of(group)
        // The caller is never a candidate: not by account id, and not by the
        // owner address (the caller may have no id in this process, e.g. a
        // signed-out retry).
        val others = members.filter { !it.email.trim().equals(me, ignoreCase = true) }

        if (!requestedUid.isNullOrBlank()) {
            val target = others.firstOrNull { member ->
                member.uid == requestedUid && GroupMembers.canOwn(member, currentUid)
            } ?: return TransferDecision.NotAMember(requestedUid)
            return TransferDecision.Transfer(
                TransferTarget(target.uid, target.email.trim().lowercase(), target.name)
            )
        }

        GroupMembers.nextOwner(others, currentUid)?.let { target ->
            return TransferDecision.Transfer(
                TransferTarget(target.uid, target.email.trim().lowercase(), target.name)
            )
        }

        val stuck = GroupMembers.unmapped(others).map { it.name.ifBlank { it.email } }
        return if (stuck.isNotEmpty()) TransferDecision.UnmappedMembers(stuck)
        else TransferDecision.NoAddressableMember
    }

    /**
     * The owner this phone believed the group had when it started the transfer.
     *
     * Two devices can transfer one group at the same time. The database
     * transaction reads the owner it holds and applies the change only when it
     * is the owner this device expected: the late copy then loses instead of
     * overwriting the other transfer.
     */
    fun isExpectedOwner(currentOwnerEmail: String?, expectedOwnerEmail: String): Boolean {
        val expected = expectedOwnerEmail.trim().lowercase()
        val current = currentOwnerEmail?.trim()?.lowercase().orEmpty()
        // A group with no owner yet (an old group) accepts the first transfer.
        if (current.isEmpty()) return true
        return expected.isNotEmpty() && current == expected
    }

    /**
     * True when this account may leave the group without deleting it.
     *
     * A plain member may always leave. The owner may leave only when another
     * joined member can take over; otherwise the group would be left with an
     * owner who is gone.
     */
    fun canLeave(group: Group, currentEmail: String, currentUid: String): Boolean {
        val me = currentEmail.trim().lowercase()
        if (!GroupOwnership.isOwner(group, null, me, null)) return true
        return decide(group, me, currentUid, null) is TransferDecision.Transfer
    }

    /** The groups this account owns, in the order given. */
    fun ownedGroups(groups: List<Group>, email: String): List<Group> {
        val me = email.trim().lowercase()
        if (me.isBlank()) return emptyList()
        return groups.filter { GroupOwnership.isOwner(it, null, me, null) }
    }

    /**
     * Plain words for a group that blocked an account deletion. It names the
     * group, says what is wrong, and gives the two ways forward.
     */
    fun deletionBlockMessage(groupName: String, reason: String): String {
        val name = groupName.trim().ifBlank { "A group" }
        val why = reason.trim().ifBlank { "the group could not be handled" }
        return "$name was not handled: $why. Transfer the group or delete it, then try again."
    }
}
