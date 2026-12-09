package com.finance.splitup.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Safety tests for the two guards that stop the app from deleting groups and
 * shared expenses by accident:
 *
 *  - [CloudSyncManager.hasNoOtherMembers] decides if a group may be treated as
 *    personal (and therefore removed). A blank member array must never count as
 *    "no other members".
 *  - [CloudSyncManager.mergeGroupForPushCore] builds the document that a push
 *    writes. A stale or empty local copy must never remove cloud data.
 */
class GroupSafetyTest {

    private fun exp(id: String, title: String = "E", updatedAt: Long = 0L) =
        GroupExpense(id = id, title = title, amount = 10.0, paidBy = "A", date = "Today", updatedAt = updatedAt)

    private fun group(
        id: String = "g1",
        members: List<String> = emptyList(),
        pending: List<String> = emptyList(),
        uids: List<String> = emptyList(),
        emails: List<String> = emptyList(),
        expenses: List<GroupExpense> = emptyList(),
        tombstones: List<String> = emptyList()
    ) = Group(
        id = id,
        name = "Saturday Plan",
        members = members,
        pendingMembers = pending,
        memberUids = uids,
        memberEmails = emails,
        expenses = expenses,
        createdBy = "Sreejith",
        deletedExpenseIds = tombstones
    )

    // ---------- hasNoOtherMembers ----------

    @Test
    fun `blank member arrays with only self counts as personal group`() {
        val g = group(members = listOf("Sreejith"), uids = emptyList(), emails = emptyList())
        assertTrue(CloudSyncManager.hasNoOtherMembers(g, "uid-self", "self@x.com", listOf("Sreejith")))
    }

    @Test
    fun `blank arrays but another member name keeps the group alive`() {
        val g = group(members = listOf("Sreejith", "Akshay"), uids = emptyList(), emails = emptyList())
        assertFalse(CloudSyncManager.hasNoOtherMembers(g, "uid-self", "self@x.com", listOf("Sreejith")))
    }

    @Test
    fun `another uid keeps the group alive`() {
        val g = group(members = listOf("Sreejith"), uids = listOf("uid-self", "uid-other"))
        assertFalse(CloudSyncManager.hasNoOtherMembers(g, "uid-self", "self@x.com", listOf("Sreejith")))
    }

    @Test
    fun `another email keeps the group alive when uid list is blank`() {
        val g = group(members = listOf("Sreejith"), uids = emptyList(), emails = listOf("other@x.com"))
        assertFalse(CloudSyncManager.hasNoOtherMembers(g, "uid-self", "self@x.com", listOf("Sreejith")))
    }

    @Test
    fun `blank email entries do not count as other members`() {
        val g = group(members = listOf("Sreejith"), emails = listOf("", "  ", "self@x.com"))
        assertTrue(CloudSyncManager.hasNoOtherMembers(g, "uid-self", "self@x.com", listOf("Sreejith")))
    }

    @Test
    fun `own name, email and You are ignored in any letter case`() {
        val g = group(members = listOf("You", "SREEJITH"), emails = listOf("SELF@X.COM"))
        assertTrue(CloudSyncManager.hasNoOtherMembers(g, "uid-self", "self@x.com", listOf("Sreejith")))
    }

    @Test
    fun `email local part is treated as self when no name matches`() {
        val g = group(members = listOf("sreejith"))
        assertTrue(CloudSyncManager.hasNoOtherMembers(g, "uid-self", "sreejith@x.com", emptyList()))
    }

    @Test
    fun `unknown email still sees other members`() {
        val g = group(members = listOf("Sreejith", "Punar"), uids = emptyList(), emails = emptyList())
        assertFalse(CloudSyncManager.hasNoOtherMembers(g, "uid-self", null, emptyList()))
    }

    // ---------- mergeGroupForPushCore ----------

    @Test
    fun `empty local expense list never erases cloud expenses`() {
        val local = group(expenses = emptyList())
        val cloud = group(expenses = listOf(exp("e1"), exp("e2")))
        val merged = CloudSyncManager.mergeGroupForPushCore(local, cloud)
        assertEquals(setOf("e1", "e2"), merged.expenses.map { it.id }.toSet())
    }

    @Test
    fun `stale local expense copy does not remove the newer cloud copy`() {
        val local = group(expenses = listOf(exp("e1", "Old", updatedAt = 1L)))
        val cloud = group(expenses = listOf(exp("e1", "New", updatedAt = 9L)))
        val merged = CloudSyncManager.mergeGroupForPushCore(local, cloud)
        assertEquals("New", merged.expenses.single().title)
    }

    @Test
    fun `newer local expense wins over older cloud copy`() {
        val local = group(expenses = listOf(exp("e1", "New", updatedAt = 9L)))
        val cloud = group(expenses = listOf(exp("e1", "Old", updatedAt = 1L)))
        val merged = CloudSyncManager.mergeGroupForPushCore(local, cloud)
        assertEquals("New", merged.expenses.single().title)
    }

    @Test
    fun `blank local emails adopt the cloud emails`() {
        val local = group(members = listOf("Sreejith"), emails = emptyList())
        val cloud = group(emails = listOf("a@x.com", "b@x.com"))
        val merged = CloudSyncManager.mergeGroupForPushCore(local, cloud)
        assertEquals(listOf("a@x.com", "b@x.com"), merged.memberEmails)
    }

    @Test
    fun `blank local uids adopt the cloud uids`() {
        val local = group(members = listOf("Sreejith"), uids = emptyList())
        val cloud = group(uids = listOf("uid-self", "uid-other"))
        val merged = CloudSyncManager.mergeGroupForPushCore(local, cloud)
        assertEquals(listOf("uid-self", "uid-other"), merged.memberUids)
    }

    @Test
    fun `blank local member list adopts the cloud member list`() {
        val local = group(members = emptyList(), pending = emptyList())
        val cloud = group(members = listOf("Sreejith", "Akshay"), pending = listOf("Gopan"))
        val merged = CloudSyncManager.mergeGroupForPushCore(local, cloud)
        assertEquals(listOf("Sreejith", "Akshay"), merged.members)
        assertEquals(listOf("Gopan"), merged.pendingMembers)
    }

    @Test
    fun `deliberate member removal is not undone by the cloud copy`() {
        val local = group(members = listOf("Sreejith"), emails = listOf("sreejith@x.com"), uids = listOf("uid-self"))
        val cloud = group(
            members = listOf("Sreejith", "Akshay"),
            emails = listOf("sreejith@x.com", "akshay@x.com"),
            uids = listOf("uid-self", "uid-akshay")
        )
        val merged = CloudSyncManager.mergeGroupForPushCore(local, cloud)
        assertEquals(listOf("Sreejith"), merged.members)
        assertEquals(listOf("sreejith@x.com"), merged.memberEmails)
        assertEquals(listOf("uid-self"), merged.memberUids)
    }

    @Test
    fun `expense tombstones from both sides are kept and never resurrect`() {
        val local = group(expenses = listOf(exp("e1"), exp("e2")), tombstones = listOf("e2"))
        val cloud = group(expenses = listOf(exp("e1"), exp("e2")), tombstones = listOf("e3"))
        val merged = CloudSyncManager.mergeGroupForPushCore(local, cloud)
        assertEquals(setOf("e2", "e3"), merged.deletedExpenseIds.toSet())
        assertEquals(listOf("e1"), merged.expenses.map { it.id })
    }

    @Test
    fun `tombstone list stays bounded`() {
        val local = group(tombstones = (1..250).map { "t$it" })
        val merged = CloudSyncManager.mergeGroupForPushCore(local, null)
        assertEquals(200, merged.deletedExpenseIds.size)
        assertTrue(merged.deletedExpenseIds.contains("t250"))
    }

    @Test
    fun `missing cloud copy keeps the local group unchanged`() {
        val local = group(
            members = listOf("Sreejith"),
            uids = listOf("uid-self"),
            emails = listOf("self@x.com"),
            expenses = listOf(exp("e1")),
            tombstones = listOf("e2")
        )
        val merged = CloudSyncManager.mergeGroupForPushCore(local, null)
        assertEquals(local.members, merged.members)
        assertEquals(local.memberUids, merged.memberUids)
        assertEquals(local.memberEmails, merged.memberEmails)
        assertEquals(listOf("e1"), merged.expenses.map { it.id })
        assertEquals(listOf("e2"), merged.deletedExpenseIds)
    }

    @Test
    fun `emails are normalised to lower case and de-duplicated`() {
        val local = group(emails = listOf(" A@X.com", "a@x.com ", "b@x.com"))
        val merged = CloudSyncManager.mergeGroupForPushCore(local, null)
        assertEquals(listOf("a@x.com", "b@x.com"), merged.memberEmails)
    }

    // ---------- shouldRepushMissingCloudGroup ----------

    @Test
    fun `group missing from cloud is re-pushed`() {
        val g = group(members = listOf("Sreejith"))
        assertTrue(CloudSyncManager.shouldRepushMissingCloudGroup(g, emptySet()))
    }

    @Test
    fun `user tombstone is never resurrected by a re-push`() {
        val g = group(members = listOf("Sreejith"))
        assertFalse(CloudSyncManager.shouldRepushMissingCloudGroup(g, setOf("g1")))
    }

    @Test
    fun `unnamed group is left to the normal push`() {
        val g = group().copy(name = "")
        assertFalse(CloudSyncManager.shouldRepushMissingCloudGroup(g, emptySet()))
    }
}
