package com.finance.splitup.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tests for CloudSyncManager.mergeFetchedGroupExpenses — the LWW merge
 *  between the expense subcollection and the group doc's mirrored list. */
class GroupExpenseMergeTest {

    private fun exp(id: String, title: String, updatedAt: Long = 0L) =
        GroupExpense(id = id, title = title, amount = 10.0, paidBy = "A", date = "Today", updatedAt = updatedAt)

    @Test
    fun `subcollection is authoritative for same-version rows`() {
        val sub = listOf(exp("1", "Sub", 5L), exp("2", "Sub2", 5L))
        val doc = listOf(exp("1", "Doc", 5L))
        val merged = CloudSyncManager.mergeFetchedGroupExpenses(sub, doc, emptyList())
        assertEquals("Sub", merged.first { it.id == "1" }.title)
        assertEquals(2, merged.size)
    }

    @Test
    fun `newer doc-mirror row wins when subcollection write failed`() {
        val sub = listOf(exp("1", "Stale sub", 5L))
        val doc = listOf(exp("1", "Fresh doc", 9L))
        val merged = CloudSyncManager.mergeFetchedGroupExpenses(sub, doc, emptyList())
        assertEquals("Fresh doc", merged.single().title)
    }

    @Test
    fun `doc-only row is preserved`() {
        val sub = listOf(exp("1", "Sub", 5L))
        val doc = listOf(exp("1", "Sub", 5L), exp("2", "DocOnly", 7L))
        val merged = CloudSyncManager.mergeFetchedGroupExpenses(sub, doc, emptyList())
        assertEquals(2, merged.size)
        assertTrue(merged.any { it.id == "2" && it.title == "DocOnly" })
    }

    @Test
    fun `tombstoned rows never resurrect from either side`() {
        val sub = listOf(exp("1", "Sub", 5L), exp("3", "Deleted", 5L))
        val doc = listOf(exp("1", "Sub", 5L), exp("3", "DeletedDoc", 9L))
        val merged = CloudSyncManager.mergeFetchedGroupExpenses(sub, doc, listOf("3"))
        assertFalse(merged.any { it.id == "3" })
        assertEquals(1, merged.size)
    }

    @Test
    fun `legacy rows updatedAt zero keep subcollection version`() {
        val sub = listOf(exp("1", "Sub", 0L))
        val doc = listOf(exp("1", "Doc", 0L))
        val merged = CloudSyncManager.mergeFetchedGroupExpenses(sub, doc, emptyList())
        assertEquals("Sub", merged.single().title)
    }
}
