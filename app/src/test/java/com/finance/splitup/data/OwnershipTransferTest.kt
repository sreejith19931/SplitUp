package com.finance.splitup.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The transfer decision picks the next owner by ACCOUNT ID, never by name.
 */
class OwnershipTransferTest {

    private val owner = GroupMember("uid-owner", "Owner", "owner@x.com")
    private val pooja = GroupMember("uid-pooja", "Pooja", "pooja@x.com")

    private fun group(
        members: List<String> = listOf("Owner", "Pooja"),
        accounts: List<GroupMember> = listOf(owner, pooja),
        uids: List<String> = accounts.map { it.uid },
        ownerEmail: String = "owner@x.com",
        createdBy: String = "Owner"
    ) = Group(
        id = "g1",
        name = "Trip",
        type = "Trip",
        members = members,
        memberEmails = accounts.map { it.email },
        memberUids = uids,
        memberAccounts = accounts,
        createdBy = createdBy,
        ownerEmail = ownerEmail
    )

    @Test
    fun theNextOwnerIsPickedByAccountId() {
        val decision = OwnershipTransfer.decide(group(), "owner@x.com", "uid-owner")
        assertTrue(decision is TransferDecision.Transfer)
        val target = (decision as TransferDecision.Transfer).target
        assertEquals("uid-pooja", target.uid)
        assertEquals("pooja@x.com", target.email)
    }

    @Test
    fun twoMembersWithTheSameNameCanBeToldApart() {
        // The two phones of one person: same display name, two accounts. The
        // name cannot decide, the account id can.
        val a = GroupMember("uid-a", "Sreejith Rajagopalan", "sreejithrajagopalan@gmail.com")
        val b = GroupMember("uid-b", "Sreejith Rajagopalan", "punartham1993@gmail.com")
        val sameName = group(
            members = listOf("Sreejith Rajagopalan", "Sreejith Rajagopalan"),
            accounts = listOf(a, b),
            ownerEmail = "sreejithrajagopalan@gmail.com"
        )

        val decision = OwnershipTransfer.decide(
            sameName, "sreejithrajagopalan@gmail.com", "uid-a"
        )
        assertTrue(decision is TransferDecision.Transfer)
        assertEquals("uid-b", (decision as TransferDecision.Transfer).target.uid)
    }

    @Test
    fun anOldGroupWithoutAccountIdsIsRefusedClearly() {
        // Two names, two ids, no way to tell which id belongs to which name. The
        // decision must refuse, not guess.
        val old = group(
            members = listOf("Sreejith Rajagopalan", "Sreejith Rajagopalan"),
            accounts = emptyList(),
            uids = listOf("uid-a", "uid-b"),
            ownerEmail = "sreejithrajagopalan@gmail.com"
        )

        val decision = OwnershipTransfer.decide(
            old, "sreejithrajagopalan@gmail.com", "uid-a"
        )
        assertTrue(decision is TransferDecision.UnmappedMembers)
        val names = (decision as TransferDecision.UnmappedMembers).names
        assertEquals(2, names.size)
    }

    @Test
    fun anOldGroupWithOneMemberAndOneIdIsMapped() {
        val old = group(
            members = listOf("Owner"),
            accounts = emptyList(),
            uids = listOf("uid-owner")
        )
        assertEquals("uid-owner", GroupMembers.of(old).single().uid)
    }

    @Test
    fun ownerWithNoOtherMemberCannotTransfer() {
        val solo = group(members = listOf("Owner"), accounts = listOf(owner), uids = listOf("uid-owner"))
        assertEquals(
            TransferDecision.NoAddressableMember,
            OwnershipTransfer.decide(solo, "owner@x.com", "uid-owner")
        )
    }

    @Test
    fun aNonOwnerCannotTransfer() {
        assertEquals(
            TransferDecision.NotOwner,
            OwnershipTransfer.decide(group(), "pooja@x.com", "uid-pooja")
        )
    }

    @Test
    fun aRequestedAccountThatIsNotAMemberIsRefused() {
        assertEquals(
            TransferDecision.NotAMember("uid-stranger"),
            OwnershipTransfer.decide(group(), "owner@x.com", "uid-owner", "uid-stranger")
        )
    }

    @Test
    fun theOwnerMayLeaveOnlyWhenSomeoneCanTakeOver() {
        val solo = group(members = listOf("Owner"), accounts = listOf(owner), uids = listOf("uid-owner"))
        assertFalse(OwnershipTransfer.canLeave(solo, "owner@x.com", "uid-owner"))
        assertTrue(OwnershipTransfer.canLeave(group(), "owner@x.com", "uid-owner"))
        assertTrue(OwnershipTransfer.canLeave(group(), "pooja@x.com", "uid-pooja"))
    }

    @Test
    fun ownedGroupsAreFoundByEmail() {
        val other = group(ownerEmail = "pooja@x.com", createdBy = "Pooja")
        assertEquals(1, OwnershipTransfer.ownedGroups(listOf(group(), other), "owner@x.com").size)
    }

    @Test
    fun aBlockedDeletionNamesTheGroupAndTheWayOut() {
        val message = OwnershipTransfer.deletionBlockMessage("Trip", "no other member has an email address")
        assertTrue(message.contains("Trip"))
        assertTrue(message.contains("Transfer the group or delete it"))
    }
}
