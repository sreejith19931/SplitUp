package com.finance.splitup.viewmodel

import com.finance.splitup.data.FakeFinanceRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Regression: signing in mid-session (guest → account, or after sign-out) must
 * redo the account-scoped cloud sync. The old process-wide one-time guard in
 * startDeferredLaunchWork skipped it, so the account's cloud data never came back.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class InAppSignInResyncTest {

    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun guestThenSignedInRunsAccountWorkAgain() {
        val viewModel = FinanceViewModel(repositoryOverride = FakeFinanceRepository())
        // Cold start in guest mode (blank Firebase uid).
        assertTrue(viewModel.claimAccountWork(""))
        assertFalse(viewModel.claimAccountWork(""))
        // Guest signs in: a real account must claim the work again.
        assertTrue(viewModel.claimAccountWork("uid-1"))
        assertFalse(viewModel.claimAccountWork("uid-1"))
    }

    @Test
    fun sameAccountAfterSignOutRunsAgain() {
        val viewModel = FinanceViewModel(repositoryOverride = FakeFinanceRepository())
        assertTrue(viewModel.claimAccountWork("uid-1"))
        // clearLocalDataOnSignOut resets the account scope.
        viewModel.clearLocalDataOnSignOut()
        assertTrue(viewModel.claimAccountWork("uid-1"))
    }

    @Test
    fun switchingAccountsRunsAgain() {
        val viewModel = FinanceViewModel(repositoryOverride = FakeFinanceRepository())
        assertTrue(viewModel.claimAccountWork("uid-1"))
        assertTrue(viewModel.claimAccountWork("uid-2"))
        assertFalse(viewModel.claimAccountWork("uid-2"))
    }
}
