package com.finance.splitup.viewmodel

import com.finance.splitup.data.Expense
import com.finance.splitup.data.ExpenseCategories
import com.finance.splitup.data.FakeFinanceRepository
import com.finance.splitup.data.Group
import com.finance.splitup.data.GroupExpense
import com.finance.splitup.data.GroupMember
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** ViewModel tests for core fixes R12, R21, R24-R27. */
@OptIn(ExperimentalCoroutinesApi::class)
class CoreViewModelFixesTest {

    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // R12
    @Test
    fun editingPersonalExpenseStampsNewUpdatedAt() {
        val repository = FakeFinanceRepository()
        val viewModel = FinanceViewModel(repositoryOverride = repository)
        val old = Expense(id = "e1", title = "Old", amount = 10.0, updatedAt = 100L)
        viewModel.updateExpense(old.copy(title = "New"))
        val stored = repository.expenses["e1"]
        assertNotNull(stored)
        assertTrue("updatedAt must be newer than 100", stored!!.updatedAt > 100L)
        assertEquals("New", stored.title)
    }

    // R21
    @Test
    fun remoteSignOutEventNotifiesAuthViewModel() {
        val before = AuthViewModel.remoteSignOutEvents.value
        AuthViewModel.notifyRemoteSignOut()
        assertEquals(before + 1, AuthViewModel.remoteSignOutEvents.value)
    }

    // R24
    @Test
    fun removingOneNamesakeByEmailKeepsTheOther() {
        val viewModel = FinanceViewModel()
        val group = Group(
            id = "g1",
            name = "Namesake Group",
            members = listOf("You", "Sam", "Sam"),
            memberEmails = listOf("you@x.com", "sam1@x.com", "sam2@x.com"),
            memberUids = listOf("uid-me", "uid-1", "uid-2"),
            memberAccounts = listOf(
                GroupMember("uid-me", "You", "you@x.com"),
                GroupMember("uid-1", "Sam", "sam1@x.com"),
                GroupMember("uid-2", "Sam", "sam2@x.com")
            ),
            createdBy = "You",
            ownerEmail = ""
        )
        viewModel._groupsFallback.value = listOf(group)

        viewModel.removeGroupMember("g1", "Sam", "sam1@x.com")

        val updated = viewModel.groups.value.first { it.id == "g1" }
        assertEquals(1, updated.members.count { it == "Sam" })
        assertFalse(updated.memberEmails.contains("sam1@x.com"))
        assertTrue(updated.memberEmails.contains("sam2@x.com"))
        assertEquals(listOf("uid-me", "uid-2"), updated.memberUids)
        assertEquals(listOf("uid-2"), updated.memberAccounts.filter { it.name == "Sam" }.map { it.uid })
        assertTrue(updated.removedMemberKeys.contains("sam1@x.com"))
    }

    // R25
    @Test
    fun editUndoRestoresOldRowWithFreshTimestamp() {
        val viewModel = FinanceViewModel()
        viewModel.addGroup("Undo Edit", "Trip", listOf("Alice"))
        val group = viewModel.groups.value.first { it.name == "Undo Edit" }
        viewModel.addGroupExpense(group.id, "Lunch", 20.0, "You", listOf("You", "Alice"), "Today")
        val expense = viewModel.groups.value.first { it.id == group.id }.expenses.first()
        viewModel.updateGroupExpense(group.id, expense.copy(title = "Lunch edited", amount = 25.0))

        val log = viewModel.allActivityLogs.value.first { it.actionType == "EXPENSE_UPDATED" && it.groupId == group.id }
        assertTrue("undo payload must hold the old row", log.payloadJson.isNotBlank())
        assertEquals(viewModel.currentUserName, log.actorName)
        val edited = viewModel.groups.value.first { it.id == group.id }.expenses.first()
        assertEquals("Lunch edited", edited.title)

        viewModel.undoActivityLog(log)

        val restoredGroup = viewModel.groups.value.first { it.id == group.id }
        val restored = restoredGroup.expenses.first { it.id == expense.id }
        assertEquals("Lunch", restored.title)
        assertTrue("undo must stamp a fresher timestamp", restored.updatedAt >= edited.updatedAt)
        assertTrue(restoredGroup.updatedAt >= restored.updatedAt)
    }

    // R27
    @Test
    fun unreadableDateDoesNotSetBudgetWarningOrSave() {
        val viewModel = FinanceViewModel()
        viewModel.updateBudget(ExpenseCategories.FOOD, 100.0)
        val before = viewModel.expenses.value.size
        viewModel.addExpense(
            title = "Huge",
            amount = 900.0,
            category = ExpenseCategories.FOOD,
            date = "not-a-date",
            description = "",
            paidBy = "You"
        )
        assertNull(viewModel.budgetWarningMessage)
        assertEquals(before, viewModel.expenses.value.size)
    }

    // R3
    @Test
    fun changingDefaultCurrencyConvertsBudgetLimits() {
        val viewModel = FinanceViewModel()
        val oldCurrency = viewModel.defaultCurrency
        viewModel.updateBudget(ExpenseCategories.FOOD, 400.0)
        viewModel.updateDefaultCurrencyAndConvert(com.finance.splitup.data.Currencies.INR)
        val expected = com.finance.splitup.domain.MoneyMath.round2(
            com.finance.splitup.data.Currencies.convert(400.0, oldCurrency, com.finance.splitup.data.Currencies.INR)
        )
        assertEquals(expected, viewModel.getBudgetForCategory(ExpenseCategories.FOOD), 0.001)
    }

    @Test
    fun groupExpenseInForeignCurrencyUsesConvertedAmountForPersonalBudget() {
        val oldUsd = com.finance.splitup.data.Currencies.liveUsdRate
        try {
            com.finance.splitup.data.Currencies.liveUsdRate = 1.08
            val viewModel = FinanceViewModel()
            viewModel.updateBudget(ExpenseCategories.FOOD, 100.0)
            viewModel.addGroup("Budget Group", "Trip", listOf("Alice"))
            val group = viewModel.groups.value.first { it.name == "Budget Group" }
            // 200 USD is about 185 EUR: above the 100 EUR budget even though 200 > 100 alone would mask a raw comparison.
            viewModel.addGroupExpense(
                groupId = group.id,
                title = "Dinner",
                amount = 200.0,
                paidBy = "You",
                splitAmong = listOf("You", "Alice"),
                date = "Today",
                currency = com.finance.splitup.data.Currencies.USD,
                category = ExpenseCategories.FOOD
            )
            val warning = viewModel.budgetWarningMessage
            assertNotNull(warning)
            assertTrue("budget limit must use the default currency symbol", warning!!.contains("€"))
        } finally {
            com.finance.splitup.data.Currencies.liveUsdRate = oldUsd
        }
    }

    @Test
    fun markingSubscriptionPaidRejectsInvalidAmountAndDate() {
        val viewModel = FinanceViewModel()
        val before = viewModel.expenses.value.size
        val badAmount = com.finance.splitup.data.db.RecurringExpenseEntity(
            title = "Bad", amount = 0.0, category = ExpenseCategories.BILLS,
            frequency = "Monthly", nextDueDate = "Today"
        )
        viewModel.markSubscriptionPaid(badAmount)
        assertEquals(before, viewModel.expenses.value.size)

        val badDate = badAmount.copy(amount = 10.0, nextDueDate = "not-a-date")
        viewModel.markSubscriptionPaid(badDate)
        assertEquals(before, viewModel.expenses.value.size)
    }
}
