package com.finance.splitup.data

import com.finance.splitup.viewmodel.FinanceViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The backup file with a password: it holds no readable data, it needs the
 * password to come back, and a plain file still restores.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BackupPasswordTest {

    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** A view model whose one expense is in place before it reads the rows. */
    private suspend fun sourceViewModel(): FinanceViewModel {
        val repository = FakeFinanceRepository()
        repository.insertExpense(
            Expense(id = "e1", title = "Rent share", amount = 640.0, updatedAt = 1_000L)
        )
        return FinanceViewModel(repositoryOverride = repository)
    }

    @Test
    fun aProtectedFileHoldsNoNameOrAmount() = runTest {
        val file = sourceViewModel().exportBackupJson("correct horse")

        assertTrue(BackupCrypto.isEncrypted(file))
        assertFalse(file.contains("Rent share"))
        assertFalse(file.contains("640"))
    }

    @Test
    fun aProtectedFileRestoresWithItsPassword() = runTest {
        val file = sourceViewModel().exportBackupJson("correct horse")
        val target = FakeFinanceRepository()
        val viewModel = FinanceViewModel(repositoryOverride = target)

        var ok = false
        var message = ""
        viewModel.importBackupJson(file, "correct horse") { success, text ->
            ok = success
            message = text
        }

        assertTrue(message, ok)
        assertTrue(message, target.expenses.containsKey("e1"))
    }

    @Test
    fun aProtectedFileWithoutAPasswordSaysWhatIsMissing() = runTest {
        val file = sourceViewModel().exportBackupJson("correct horse")
        val viewModel = FinanceViewModel(repositoryOverride = FakeFinanceRepository())

        var ok = true
        var message = ""
        viewModel.importBackupJson(file) { success, text ->
            ok = success
            message = text
        }

        assertFalse(ok)
        assertTrue(message, message.contains("password"))
        assertFalse("it must not be called a broken file", message.contains("not a SplitUp backup"))
    }

    @Test
    fun aProtectedFileWithAWrongPasswordIsRefused() = runTest {
        val file = sourceViewModel().exportBackupJson("correct horse")
        val target = FakeFinanceRepository()
        val viewModel = FinanceViewModel(repositoryOverride = target)

        var ok = true
        var message = ""
        viewModel.importBackupJson(file, "wrong horse") { success, text ->
            ok = success
            message = text
        }

        assertFalse(ok)
        assertTrue(message, message.contains("not correct"))
        assertTrue(target.expenses.isEmpty())
    }

    @Test
    fun aPlainFileStillRestoresWithNoPassword() = runTest {
        val file = sourceViewModel().exportBackupJson()
        val target = FakeFinanceRepository()
        val viewModel = FinanceViewModel(repositoryOverride = target)

        var ok = false
        var message = ""
        viewModel.importBackupJson(file) { success, text ->
            ok = success
            message = text
        }

        assertTrue(message, ok)
        assertTrue(target.expenses.containsKey("e1"))
    }
}
