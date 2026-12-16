package com.finance.splitup.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The restore decision. An old backup file must never win against a newer
 * cloud copy, and must never bring back a deleted row.
 */
class BackupRestorePolicyTest {

    @Test
    fun olderBackupRowLosesToNewerCloudRow() {
        val snapshot = RestoreCloudSnapshot(
            updatedAt = mapOf(RestoreKeys.expense("e1") to 200L)
        )
        assertEquals(
            RestoreDecision.SKIP_NEWER_CLOUD,
            BackupRestorePolicy.decide(RestoreKeys.expense("e1"), 100L, null, snapshot)
        )
    }

    @Test
    fun newerBackupRowIsRestored() {
        val snapshot = RestoreCloudSnapshot(
            updatedAt = mapOf(RestoreKeys.expense("e1") to 100L)
        )
        assertEquals(
            RestoreDecision.RESTORE,
            BackupRestorePolicy.decide(RestoreKeys.expense("e1"), 200L, null, snapshot)
        )
    }

    @Test
    fun aDeletedRowIsNeverRestored() {
        val snapshot = RestoreCloudSnapshot(deleted = setOf(RestoreKeys.group("g1")))
        assertEquals(
            RestoreDecision.SKIP_DELETED,
            BackupRestorePolicy.decide(RestoreKeys.group("g1"), Long.MAX_VALUE, null, snapshot)
        )
    }

    @Test
    fun newerLocalCopyIsKept() {
        assertEquals(
            RestoreDecision.SKIP_NEWER_LOCAL,
            BackupRestorePolicy.decide(RestoreKeys.income("i1"), 100L, 300L, null)
        )
    }

    @Test
    fun anUnreadableCloudFallsBackToTheLocalCheck() {
        // No snapshot: the row is restored only when the phone has nothing newer.
        assertEquals(
            RestoreDecision.RESTORE,
            BackupRestorePolicy.decide(RestoreKeys.investment("v1"), 100L, 100L, null)
        )
        assertEquals(
            RestoreDecision.SKIP_NEWER_LOCAL,
            BackupRestorePolicy.decide(RestoreKeys.investment("v1"), 100L, 101L, null)
        )
    }

    @Test
    fun aGroupKeepsNoExpenseTheCloudDeletedOrHoldsNewer() {
        val old = GroupExpense(id = "x1", title = "Old", amount = 10.0, updatedAt = 100L)
        val gone = GroupExpense(id = "x2", title = "Deleted", amount = 5.0, updatedAt = 100L)
        val newerLocally = GroupExpense(id = "x3", title = "Local", amount = 7.0, updatedAt = 100L)
        val newerInCloud = GroupExpense(id = "x4", title = "Cloud", amount = 8.0, updatedAt = 100L)

        val snapshot = RestoreCloudSnapshot(
            updatedAt = mapOf(RestoreKeys.groupExpense("g1", "x4") to 400L),
            groupDeletedExpenseIds = mapOf("g1" to setOf("x2"))
        )

        val kept = BackupRestorePolicy.groupExpensesToRestore(
            groupId = "g1",
            backupExpenses = listOf(old, gone, newerLocally, newerInCloud),
            localExpenses = listOf(newerLocally.copy(updatedAt = 250L)),
            snapshot = snapshot
        )

        assertEquals(listOf("x1"), kept.map { it.id })
        assertFalse(kept.any { it.id == "x2" })
        assertTrue(kept.none { it.id == "x3" })
    }

    @Test
    fun restoreKeepsLocalOnlyAndNewerLocalGroupExpenses() {
        val backupOld = GroupExpense(id = "a", title = "Backup old", amount = 10.0, updatedAt = 100L)
        val backupNew = GroupExpense(id = "b", title = "Backup new", amount = 20.0, updatedAt = 500L)
        val localNewer = GroupExpense(id = "a", title = "Local newer", amount = 12.0, updatedAt = 300L)
        val localOnly = GroupExpense(id = "c", title = "Local only", amount = 30.0, updatedAt = 50L)
        val deletedInCloud = GroupExpense(id = "d", title = "Deleted", amount = 5.0, updatedAt = 50L)

        val snapshot = RestoreCloudSnapshot(
            groupDeletedExpenseIds = mapOf("g1" to setOf("d"))
        )
        val merged = BackupRestorePolicy.mergeGroupExpenses(
            groupId = "g1",
            backupExpenses = listOf(backupOld, backupNew, deletedInCloud),
            localExpenses = listOf(localNewer, localOnly, deletedInCloud),
            snapshot = snapshot
        )
        val byId = merged.associateBy { it.id }
        assertEquals(setOf("a", "b", "c"), byId.keys)
        // Newer local copy wins over the older backup row.
        assertEquals("Local newer", byId["a"]!!.title)
        // Newer backup row is restored.
        assertEquals("Backup new", byId["b"]!!.title)
        // Local-only row survives the restore.
        assertEquals("Local only", byId["c"]!!.title)
        assertFalse(byId.containsKey("d"))
    }
}
