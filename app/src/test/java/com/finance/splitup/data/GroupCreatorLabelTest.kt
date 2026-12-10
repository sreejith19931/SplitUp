package com.finance.splitup.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Gap: the group header must never print a raw Firebase user id. */
class GroupCreatorLabelTest {

    private val uid = "BTyMRaT1kXQMmLS2Qjvzh0dGMxh1"

    @Test
    fun myAccountShowsYouEvenWhenTheOwnerEmailIsStored() {
        val group = Group(
            name = "Saturday Plan",
            createdBy = "Sreejith Rajagopalan",
            ownerEmail = "punartham1993@gmail.com"
        )
        assertEquals("You", GroupOwnership.creatorLabel(group, "punartham1993@gmail.com", "Sreejith Rajagopalan"))
    }

    @Test
    fun aStoredDisplayNameIsShown() {
        val group = Group(name = "Trip", createdBy = "Akshay S", ownerEmail = "")
        assertEquals("Akshay S", GroupOwnership.creatorLabel(group, "me@example.com", "Sreejith"))
    }

    @Test
    fun otherAccountSeesTheNameNotTheId() {
        // The owner email belongs to Akshay's member row.
        val group = Group(
            name = "Trip",
            members = listOf("Sreejith", "Akshay S"),
            memberEmails = listOf("me@example.com", "akshay@example.com"),
            createdBy = uid,
            ownerEmail = "akshay@example.com"
        )
        assertEquals("Akshay S", GroupOwnership.creatorLabel(group, "me@example.com", "Sreejith"))
    }

    @Test
    fun aRawIdWithNoOwnerEmailGivesNoLabel() {
        val group = Group(name = "Legacy", createdBy = uid, ownerEmail = "")
        assertNull(GroupOwnership.creatorLabel(group, "me@example.com", "Sreejith"))
    }

    @Test
    fun aRawIdWithOnlyAnOwnerEmailFallsBackToTheEmailName() {
        val group = Group(name = "Legacy", createdBy = uid, ownerEmail = "akshay@example.com")
        assertEquals("akshay", GroupOwnership.creatorLabel(group, "me@example.com", "Sreejith"))
    }

    @Test
    fun myOwnIdStoredAsCreatorShowsYou() {
        // The old delete path stamped the signed-in uid into createdBy.
        val group = Group(name = "Saturday Plan", createdBy = uid, ownerEmail = "")
        assertEquals("You", GroupOwnership.creatorLabel(group, "punartham1993@gmail.com", "Sreejith", uid))
    }

    @Test
    fun anotherAccountsIdIsStillNotShown() {
        val group = Group(name = "Legacy", createdBy = uid, ownerEmail = "")
        assertNull(GroupOwnership.creatorLabel(group, "me@example.com", "Sreejith", "SomeOtherUid000000000000"))
    }

    @Test
    fun idShapeDetection() {
        assertTrue(looksLikeUserId(uid))
        assertTrue(looksLikeUserId("abcdefghijklmnopqrstuvwx"))
        assertFalse(looksLikeUserId("Sreejith Rajagopalan"))
        assertFalse(looksLikeUserId("shortname"))
        assertFalse(looksLikeUserId("akshay@example.com"))
    }
}
