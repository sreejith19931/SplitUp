package com.finance.splitup.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The transfer decision: who can own a group next, when the owner may leave,
 * and what blocks an account deletion.
 */
class OwnershipTransferTest {

    private fun group(
        id: String = "g1",
        name: String = "Trip",
        members: List<String> = listOf("Owner", "Pooja"),
        emails: List<String> = listOf("owner@x.com", "pooja@x.com"),
        pending: List<String> = emptyList(),
        ownerEmail: String = "owner@x.com",
        createdBy: String = "Owner"
    ) = Group(
        id = id,
        name = name,
        type = "Trip",
        members = members,
        pendingMembers = pending,
        memberEmails = emails,
        createdBy = createdBy,
        ownerEmail = ownerEmail
    )

    @Test
    fun ownerWithAnotherAddressableMemberTransfersToThatMember() {
        val decision = OwnershipTransfer.decide(group(), "owner@x.com", null)
        assertTrue(decision is TransferDecision.Transfer)
        val target = (decision as TransferDecision.Transfer).target
        assertEquals("pooja@x.com", target.email)
        assertEquals("Pooja", target.name)
    }

    @Test
    fun ownerWithNoOtherAddressableMemberCannotTransfer() {
        val solo = group(members = listOf("Owner"), emails = listOf("owner@x.com"))
        assertEquals(
            TransferDecision.NoAddressableMember,
            OwnershipTransfer.decide(solo, "owner@x.com", null)
        )
    }

    @Test
    fun aPendingInviteCannotTakeOverTheGroup() {
        val invited = group(
            members = listOf("Owner"),
            emails = listOf("owner@x.com", "friend@x.com"),
            pending = listOf("Friend")
        )
        assertEquals(
            TransferDecision.NoAddressableMember,
            OwnershipTransfer.decide(invited, "owner@x.com", null)
        )
    }

    @Test
    fun aNonOwnerCannotTransferTheGroup() {
        assertEquals(
            TransferDecision.NotOwner,
            OwnershipTransfer.decide(group(), "pooja@x.com", null)
        )
    }

    @Test
    fun aRequestedAddressThatIsNotAMemberIsRefused() {
        val decision = OwnershipTransfer.decide(group(), "owner@x.com", "stranger@x.com")
        assertEquals(TransferDecision.NotAMember("stranger@x.com"), decision)
    }

    @Test
    fun theOwnerCannotTransferToThemselves() {
        val decision = OwnershipTransfer.decide(group(), "owner@x.com", "owner@x.com")
        assertEquals(TransferDecision.NotAMember("owner@x.com"), decision)
    }

    @Test
    fun aRequestedMemberIsPickedByAddressNotByName() {
        val decision = OwnershipTransfer.decide(group(), "owner@x.com", "  POOJA@X.COM ")
        assertTrue(decision is TransferDecision.Transfer)
        val target = (decision as TransferDecision.Transfer).target
        assertEquals("pooja@x.com", target.email)
        assertEquals("Pooja", target.name)
    }

    @Test
    fun aSharedNameIsNotPickedAsTheNextOwner() {
        // Two rows read "Sreejith" with different addresses: the name cannot
        // tell them apart, so neither is offered as the next owner.
        val namesakes = group(
            members = listOf("Owner", "Sreejith", "Sreejith"),
            emails = listOf("owner@x.com", "one@x.com", "two@x.com")
        )
        assertEquals(
            TransferDecision.NoAddressableMember,
            OwnershipTransfer.decide(namesakes, "owner@x.com", null)
        )
    }

    @Test
    fun theOwnerMayLeaveOnlyWhenSomeoneCanTakeOver() {
        val solo = group(members = listOf("Owner"), emails = listOf("owner@x.com"))
        assertFalse(OwnershipTransfer.canLeave(solo, "owner@x.com"))

        assertTrue(OwnershipTransfer.canLeave(group(), "owner@x.com"))

        // A plain member may always leave.
        assertTrue(OwnershipTransfer.canLeave(group(), "pooja@x.com"))
    }

    @Test
    fun ownedGroupsListsOnlyTheGroupsThisAccountOwns() {
        val mine = group(id = "g1", name = "Mine")
        val alsoMine = group(id = "g2", name = "Also mine")
        val theirs = group(id = "g3", name = "Theirs", ownerEmail = "pooja@x.com")

        val owned = OwnershipTransfer.ownedGroups(listOf(mine, alsoMine, theirs), "owner@x.com")
        assertEquals(listOf("g1", "g2"), owned.map { it.id })
    }

    @Test
    fun theDeletionBlockMessageNamesTheGroupAndSaysWhatToDo() {
        val message = OwnershipTransfer.deletionBlockMessage(
            "Saturday Plan",
            "no other member has an email address"
        )
        assertTrue(message, message.contains("Saturday Plan"))
        assertTrue(message, message.contains("was not handled"))
        assertTrue(message, message.contains("no other member has an email address"))
        assertTrue(message, message.contains("Transfer the group or delete it"))
    }
}
