package com.finance.splitup.data

/**
 * Who may own a group after the current owner hands it over.
 *
 * A group has one owner, and only the owner may delete it, approve a change or
 * remove a member. When the owner leaves or deletes the account, the group must
 * get a new owner first, or every change waits for someone who will never
 * answer. This object holds the decision only: no network, no Android.
 */
data class TransferTarget(val email: String, val name: String)

sealed class TransferDecision {
    data class Transfer(val target: TransferTarget) : TransferDecision()

    /** No other joined member has an address, so nobody can take over. */
    object NoAddressableMember : TransferDecision()

    /** The caller is not the owner of this group. */
    object NotOwner : TransferDecision()

    /** The requested address does not belong to a joined member. */
    data class NotAMember(val email: String) : TransferDecision()
}

object OwnershipTransfer {

    /**
     * Picks the next owner.
     *
     * With no [requestedEmail], the first joined member in list order that has
     * a usable address becomes the target. A pending invite cannot own a group,
     * and a shared display name is skipped: two namesakes cannot be told apart
     * by name, and a wrong pairing would hand the group to the wrong account.
     */
    fun decide(group: Group, currentEmail: String, requestedEmail: String?): TransferDecision {
        val me = currentEmail.trim().lowercase()
        if (me.isBlank() || !GroupOwnership.isOwner(group, null, me, null)) {
            return TransferDecision.NotOwner
        }

        val paired = GroupMemberEmails.byMember(group)
        val wanted = requestedEmail?.trim()?.lowercase().orEmpty()

        if (wanted.isNotBlank()) {
            if (wanted == me) return TransferDecision.NotAMember(wanted)
            val name = group.members.firstOrNull { member ->
                !GroupMemberEmails.sharedName(group, member) &&
                    paired[member]?.trim()?.lowercase() == wanted
            } ?: return TransferDecision.NotAMember(wanted)
            return TransferDecision.Transfer(TransferTarget(wanted, name))
        }

        val name = group.members.firstOrNull { member ->
            val email = paired[member]?.trim()?.lowercase().orEmpty()
            email.isNotBlank() && email.contains('@') && email != me &&
                !GroupMemberEmails.sharedName(group, member)
        } ?: return TransferDecision.NoAddressableMember

        return TransferDecision.Transfer(
            TransferTarget(paired.getValue(name).trim().lowercase(), name)
        )
    }

    /**
     * True when this account may leave the group without deleting it.
     *
     * A plain member may always leave. The owner may leave only when another
     * joined member can take over; otherwise the group would be left with an
     * owner who is gone.
     */
    fun canLeave(group: Group, currentEmail: String): Boolean {
        val me = currentEmail.trim().lowercase()
        if (!GroupOwnership.isOwner(group, null, me, null)) return true
        return decide(group, me, null) is TransferDecision.Transfer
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
