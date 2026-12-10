package com.finance.splitup.data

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
}
