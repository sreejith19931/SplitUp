package com.finance.splitup.data

import com.finance.splitup.viewmodel.BackupPayload
import com.finance.splitup.viewmodel.FinanceViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * End-to-end check of the restore path with a fake repository: an old backup
 * file must not overwrite a newer cloud row and must not bring back a deleted
 * group.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BackupRestoreImportTest {

    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModelWith(
        repository: FakeFinanceRepository,
        snapshot: RestoreCloudSnapshot
    ): FinanceViewModel = FinanceViewModel(
        repositoryOverride = repository,
        restoreCloudSnapshot = { _: List<String> -> snapshot }
    )

    @Test
    fun oldBackupDoesNotReplaceANewerCloudExpense() {
        val repository = FakeFinanceRepository()
        val snapshot = RestoreCloudSnapshot(
            updatedAt = mapOf(RestoreKeys.expense("e1") to 5_000L)
        )
        val viewModel = viewModelWith(repository, snapshot)

        val backup = BackupPayload(
            expenses = listOf(
                Expense(id = "e1", title = "Old title from the file", amount = 10.0, updatedAt = 1_000L)
            )
        )
        var ok = false
        var message = ""
        viewModel.importBackupJson(Json.encodeToString(backup)) { success, text ->
            ok = success
            message = text
        }

        assertTrue(message, ok)
        assertFalse("the newer cloud copy must survive", repository.expenses.containsKey("e1"))
        assertTrue(message, message.contains("skipped 1 newer"))
    }

    @Test
    fun backupDoesNotBringBackAGroupDeletedInTheCloud() {
        val repository = FakeFinanceRepository()
        val snapshot = RestoreCloudSnapshot(deleted = setOf(RestoreKeys.group("g1")))
        val viewModel = viewModelWith(repository, snapshot)

        val backup = BackupPayload(
            groups = listOf(Group(id = "g1", name = "Deleted Trip", updatedAt = 1_000L))
        )
        var ok = false
        var message = ""
        viewModel.importBackupJson(Json.encodeToString(backup)) { success, text ->
            ok = success
            message = text
        }

        assertTrue(message, ok)
        assertFalse("a deleted group must not come back", repository.groups.containsKey("g1"))
        assertTrue(message, message.contains("deleted"))
    }

    @Test
    fun anOldRowRestoredWithItsOwnTimestampIsNeverMarkedDirty() {
        val repository = FakeFinanceRepository()
        // The cloud has no copy of e2, so the file is the only source for it.
        val viewModel = viewModelWith(repository, RestoreCloudSnapshot())

        val backup = BackupPayload(
            expenses = listOf(
                Expense(id = "e2", title = "Kept from the file", amount = 12.5, updatedAt = 1_000L)
            )
        )
        var ok = false
        viewModel.importBackupJson(Json.encodeToString(backup)) { success, _ -> ok = success }

        assertTrue(ok)
        val restored = repository.expenses["e2"]
        assertNotNull(restored)
        assertEquals("Kept from the file", restored!!.title)
        // The file timestamp is kept, so the cloud can still win on the pull.
        assertEquals(1_000L, restored.updatedAt)
        // A clean insert never pushes the restored row over the cloud.
        assertTrue(repository.cleanExpenseIds.contains("e2"))
        assertTrue(repository.dirtyExpenseIds.isEmpty())
    }

    @Test
    fun aGroupFromTheFileDropsAnExpenseDeletedInTheCloud() {
        val repository = FakeFinanceRepository()
        val snapshot = RestoreCloudSnapshot(
            groupDeletedExpenseIds = mapOf("g2" to setOf("gone"))
        )
        val viewModel = viewModelWith(repository, snapshot)

        val backup = BackupPayload(
            groups = listOf(
                Group(
                    id = "g2",
                    name = "Trip",
                    updatedAt = 1_000L,
                    expenses = listOf(
                        GroupExpense(id = "gone", title = "Deleted", amount = 5.0, updatedAt = 900L),
                        GroupExpense(id = "kept", title = "Dinner", amount = 20.0, updatedAt = 900L)
                    )
                )
            )
        )
        viewModel.importBackupJson(Json.encodeToString(backup)) { _, _ -> }

        val restoredGroup = repository.groups["g2"]
        assertNotNull(restoredGroup)
        assertEquals(listOf("kept"), restoredGroup!!.expenses.map { it.id })
    }
}
