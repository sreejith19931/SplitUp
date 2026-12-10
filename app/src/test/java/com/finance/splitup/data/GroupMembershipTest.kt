package com.finance.splitup.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Two accounts can have the same display name. A known email must decide who
 * is who, or the invite for the second account is dropped without a message.
 */
class GroupMembershipTest {

    private val ownerName = "Sreejith Rajagopalan"
    private val ownerEmail = "punartham1993@gmail.com"
    private val guestName = "sreejith rajagopalan"
    private val guestEmail = "sreejithrajagopalan@gmail.com"

    private fun group() = Group(
        name = "QA two phone",
        members = listOf(ownerName),
        memberEmails = listOf(ownerEmail),
        ownerEmail = ownerEmail
    )

    @Test
    fun sameDisplayNameIsNotTheSamePerson() {
        // The name matches, the account does not.
        assertFalse(GroupMembership.isSelf(guestName, guestEmail, ownerName, ownerEmail))
        assertTrue(GroupMembership.isSelf(ownerName, ownerEmail, ownerName, ownerEmail))
    }

    @Test
    fun inviteForTheSameNameIsNotTreatedAsAnExistingMember() {
        assertFalse(GroupMembership.isAlreadyIn(group(), guestName, guestEmail))
        assertTrue(GroupMembership.isAlreadyIn(group(), guestName, ownerEmail))
    }

    @Test
    fun entryWithoutAnAddressFallsBackToTheName() {
        assertTrue(GroupMembership.isSelf(guestName, "", guestName.uppercase(), ownerEmail))
        assertFalse(GroupMembership.isSelf("Akshaya", "", ownerName, ownerEmail))
        assertTrue(GroupMembership.isAlreadyIn(group(), ownerName, ""))
    }

    @Test
    fun aPendingInviteCountsAsAlreadyIn() {
        val g = group().copy(pendingMembers = listOf(guestName), memberEmails = listOf(ownerEmail, guestEmail))
        assertTrue(GroupMembership.isAlreadyIn(g, guestName, guestEmail))
    }

    // --- two accounts with the same name, both in one group ---

    private fun sharedGroup() = Group(
        name = "QA two phone",
        members = listOf(ownerName, guestName),
        pendingMembers = listOf(guestName),
        memberEmails = listOf(ownerEmail, guestEmail),
        createdBy = ownerName,
        ownerEmail = ownerEmail
    )

    @Test
    fun aJoinedMemberIsNotCountedAsInvitedAgain() {
        val g = sharedGroup()
        assertEquals(emptyList<String>(), g.invitedMembers)
        assertEquals(listOf(ownerName, guestName), g.allMembers)
    }

    @Test
    fun onlyTheOwnersRowIsYouForTheOwner() {
        val g = sharedGroup()
        assertTrue(GroupIdentity.isMe(g, ownerName, ownerName, ownerEmail, 0))
        assertFalse(GroupIdentity.isMe(g, guestName, ownerName, ownerEmail, 1))
    }

    @Test
    fun onlyTheOwnRowIsYouForTheNamesake() {
        val g = sharedGroup()
        assertFalse(GroupIdentity.isMe(g, ownerName, guestName, guestEmail, 0))
        assertTrue(GroupIdentity.isMe(g, guestName, guestName, guestEmail, 1))
    }

    @Test
    fun aGroupWithNoCreatorRowStillGivesEachRowOneAccount() {
        // Which row is which cannot be known without a creator row, but the two
        // rows must never share one address.
        val g = sharedGroup().copy(createdBy = "")
        val first = GroupIdentity.emailOf(g, ownerName, 0)
        val second = GroupIdentity.emailOf(g, guestName, 1)
        assertTrue(first.isNotBlank())
        assertTrue(second.isNotBlank())
        assertFalse(first == second)
    }

    @Test
    fun aNamesakeNeverReadsAsTheCreator() {
        val g = sharedGroup()
        assertEquals(
            "You",
            GroupOwnership.creatorLabel(g, ownerEmail, ownerName, null)
        )
        assertEquals(
            ownerName,
            GroupOwnership.creatorLabel(g, guestEmail, guestName, null)
        )
    }

    @Test
    fun eachNamesakeRowGetsItsOwnAddress() {
        val g = sharedGroup()
        assertEquals(ownerEmail, GroupIdentity.emailOf(g, ownerName, 0))
        assertEquals(guestEmail, GroupIdentity.emailOf(g, guestName, 1))
        // Reversed email order must not swap them.
        val reversed = g.copy(memberEmails = listOf(guestEmail, ownerEmail))
        assertEquals(ownerEmail, GroupIdentity.emailOf(reversed, ownerName, 0))
        assertEquals(guestEmail, GroupIdentity.emailOf(reversed, guestName, 1))
    }

    @Test
    fun twoIdenticalRowsStillGetTwoAddresses() {
        val g = sharedGroup().copy(members = listOf(ownerName, ownerName))
        assertEquals(ownerEmail, GroupIdentity.emailOf(g, ownerName, 0))
        assertEquals(guestEmail, GroupIdentity.emailOf(g, ownerName, 1))
        assertTrue(GroupIdentity.isMe(g, ownerName, ownerName, ownerEmail, 0))
        assertFalse(GroupIdentity.isMe(g, ownerName, ownerName, ownerEmail, 1))
    }

    @Test
    fun theOtherAccountIsNotSelfSoItCanBeRemoved() {
        val g = sharedGroup()
        assertFalse(GroupMembership.isSelf(guestName, guestEmail, ownerName, ownerEmail))
        assertFalse(GroupMembership.isSelf(guestName, guestEmail, ownerName, ownerEmail))
    }

    @Test
    fun aUniqueNameStillPairsByEmail() {
        val g = Group(
            name = "Trip",
            members = listOf(ownerName, "Akshay Narayan Sivasubramanian"),
            memberEmails = listOf(ownerEmail, "akshay@example.com"),
            ownerEmail = ownerEmail
        )
        assertTrue(GroupIdentity.isMe(g, "Akshay Narayan Sivasubramanian", "Akshay", "akshay@example.com"))
        assertFalse(GroupIdentity.isMe(g, "Akshay Narayan Sivasubramanian", ownerName, ownerEmail))
    }
}
