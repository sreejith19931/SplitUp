package com.finance.splitup.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Edit Group and Edit Expense dialogs pick a member by tap. Two members can
 * have the same display name, so a row must be addressed by its position.
 */
class GroupMemberRowsTest {

    private val name = "Sreejith Rajagopalan"
    private val ownerEmail = "punartham1993@gmail.com"
    private val guestEmail = "sreejithrajagopalan@gmail.com"

    private fun twoNamesakes() = Group(
        name = "QA two phone",
        members = listOf(name, name),
        memberEmails = listOf(ownerEmail, guestEmail),
        createdBy = name,
        ownerEmail = ownerEmail
    )

    @Test
    fun twoRowsWithOneNameStayTwoRows() {
        val rows = GroupMemberRows.of(twoNamesakes(), name, ownerEmail)
        assertEquals(2, rows.size)
        assertEquals(listOf(name, name), GroupMemberRows.joinedNames(rows))
    }

    @Test
    fun eachRowKeepsItsOwnAccount() {
        val rows = GroupMemberRows.of(twoNamesakes(), name, ownerEmail)
        assertEquals(ownerEmail, rows[0].email)
        assertEquals(guestEmail, rows[1].email)
        assertTrue(rows[0].isSelf)
        assertFalse(rows[1].isSelf)
        assertTrue(rows[0].isCreator)
        assertFalse(rows[1].isCreator)
        assertTrue(rows.all { it.isNamesake })
    }

    @Test
    fun removingOneNamesakeKeepsTheOther() {
        val rows = GroupMemberRows.of(twoNamesakes(), name, ownerEmail)
        val left = GroupMemberRows.removeAt(rows, 1)
        assertEquals(1, left.size)
        assertEquals(ownerEmail, left.first().email)
        assertEquals(listOf(name), GroupMemberRows.joinedNames(left))
    }

    @Test
    fun removingTheOwnerKeepsTheNamesake() {
        val rows = GroupMemberRows.of(twoNamesakes(), ownerEmail.let { name }, ownerEmail)
        val left = GroupMemberRows.removeAt(rows, 0)
        assertEquals(guestEmail, left.first().email)
        // The owner email moves with the row it belonged to, not with the name.
        assertFalse(left.first().isSelf)
    }

    @Test
    fun invitedMembersAreRowsTooButNeverJoined() {
        val g = twoNamesakes().copy(pendingMembers = listOf("Akshaya"))
        val rows = GroupMemberRows.of(g, name, ownerEmail)
        assertEquals(3, rows.size)
        assertEquals(1, GroupMemberRows.invited(rows).size)
        assertEquals(listOf(name, name), GroupMemberRows.joinedNames(rows))
    }
}
