package com.finance.splitup.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * An older client rewrites the whole group document and does not know
 * `ownerEmail`, so the owner arrives blank. The creator must be repaired, and a
 * namesake must never be repaired into the owner.
 */
class OwnerRepairTest {

    private val ownerName = "Sreejith Rajagopalan"
    private val ownerEmail = "punartham1993@gmail.com"
    private val guestName = "sreejith rajagopalan"
    private val guestEmail = "sreejithrajagopalan@gmail.com"

    private fun blankOwnerGroup() = Group(
        name = "QA two phone",
        members = listOf(ownerName, guestName),
        memberEmails = listOf(ownerEmail, guestEmail),
        createdBy = ownerName,
        ownerEmail = ""
    )

    @Test
    fun theCreatorGetsTheOwnerBack() {
        val repaired = GroupOwnership.adoptMissingOwner(blankOwnerGroup(), "uid-owner", ownerEmail, ownerName)
        assertEquals(ownerEmail, repaired.ownerEmail)
        assertTrue(GroupOwnership.isOwner(repaired, "uid-owner", ownerEmail, ownerName))
    }

    @Test
    fun aNamesakeDoesNotAdoptTheGroup() {
        val repaired = GroupOwnership.adoptMissingOwner(blankOwnerGroup(), "uid-guest", guestEmail, guestName)
        assertEquals("", repaired.ownerEmail)
        assertFalse(GroupOwnership.isOwner(repaired, "uid-guest", guestEmail, guestName))
    }

    @Test
    fun aKnownOwnerIsNeverReplaced() {
        val g = blankOwnerGroup().copy(ownerEmail = "other@example.com")
        assertEquals("other@example.com", GroupOwnership.adoptMissingOwner(g, "uid-owner", ownerEmail, ownerName).ownerEmail)
    }

    @Test
    fun aPullKeepsAnOwnerTheOlderCopyDropped() {
        val local = blankOwnerGroup().copy(ownerEmail = ownerEmail)
        val fromCloud = blankOwnerGroup()
        assertEquals(ownerEmail, fromCloud.keepingKnownOwner(local).ownerEmail)
        assertEquals(ownerName, fromCloud.keepingKnownOwner(local).createdBy)
    }

    @Test
    fun aNamesakeGroupStillHasNoOwnerAfterTheRepair() {
        // Two accounts with one display name and no owner email: the legacy
        // name rule must not hand ownership to either of them.
        val g = blankOwnerGroup().copy(createdBy = "someone else")
        assertFalse(GroupOwnership.isOwner(g, "uid-guest", guestEmail, guestName))
    }
}
