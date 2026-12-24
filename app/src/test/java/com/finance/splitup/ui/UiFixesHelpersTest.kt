package com.finance.splitup.ui

import com.finance.splitup.data.Currencies
import com.finance.splitup.data.Expense
import com.finance.splitup.data.ExpenseCategories
import com.finance.splitup.data.db.InvestmentEntity
import com.finance.splitup.data.db.RecurringExpenseEntity
import com.finance.splitup.ui.screens.budgetAlertKey
import com.finance.splitup.ui.screens.calculateInSampleSizeFor
import com.finance.splitup.ui.screens.filterDecimalInput
import com.finance.splitup.ui.screens.groupBalanceAlertKey
import com.finance.splitup.ui.screens.monthlyCommitment
import com.finance.splitup.ui.screens.parseBudgetLimit
import com.finance.splitup.ui.screens.receiptTotalStatus
import com.finance.splitup.ui.screens.recurringAlertKey
import com.finance.splitup.ui.screens.sumConvertedExpenses
import com.finance.splitup.ui.screens.sumInvestments
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UiFixesHelpersTest {

    @Test
    fun blankReceiptTotalNeverMatches() {
        val status = receiptTotalStatus(0.0, 0.0, 0.0, 0.0, 0.0)
        assertFalse(status.isMatched)
        assertEquals(0.0, status.diff, 0.0)
    }

    @Test
    fun receiptUsesItemsOverNettoAndChecksMatch() {
        val status = receiptTotalStatus(
            total = 12.80,
            netto = 10.00,
            tax = 1.80,
            tip = 1.00,
            itemsSum = 10.00
        )
        assertEquals(12.80, status.expectedTotal, 0.0001)
        assertEquals(0.0, status.diff, 0.0001)
        assertTrue(status.isMatched)
    }

    @Test
    fun receiptMatchesWithinOneCent() {
        val status = receiptTotalStatus(10.01, 10.00, 0.0, 0.0, 10.00)
        assertTrue(status.isMatched)
        val over = receiptTotalStatus(10.02, 10.00, 0.0, 0.0, 10.00)
        assertFalse(over.isMatched)
        assertEquals(0.02, over.diff, 0.0001)
    }

    @Test
    fun dismissedAlertKeysAreStableAcrossScreens() {
        assertEquals("group_bal_g1_1234", groupBalanceAlertKey("g1", 12.34))
        assertEquals("recurring_r1_Dec 16, 2026", recurringAlertKey("r1", "Dec 16, 2026"))
        assertEquals("budget_Food_50000_1234", budgetAlertKey("Food", 500.0, 12.34))
    }

    @Test
    fun personalExpensesUseFrozenRateAndCents() {
        val oldRow = Expense(
            title = "Dinner",
            amount = 100.0,
            category = ExpenseCategories.FOOD,
            currency = Currencies.USD,
            fxRateToEur = 2.0
        )
        val euroRow = Expense(
            title = "Coffee",
            amount = 10.0,
            category = ExpenseCategories.FOOD,
            currency = Currencies.EUR
        )
        assertEquals(60.0, sumConvertedExpenses(listOf(oldRow, euroRow), Currencies.EUR), 0.0001)
    }

    @Test
    fun investmentSaleCountsNegative() {
        val buy = InvestmentEntity(title = "Broker", amount = 1000.0, currency = Currencies.EUR, transactionType = "BUY")
        val sell = InvestmentEntity(title = "Broker", amount = 500.0, currency = Currencies.EUR, transactionType = "SELL")
        assertEquals(500.0, sumInvestments(listOf(buy, sell), Currencies.EUR), 0.0001)
    }

    @Test
    fun monthlyCommitmentNormalizesFrequencyAndConvertsCurrency() {
        val items = listOf(
            RecurringExpenseEntity(title = "A", amount = 10.0, category = ExpenseCategories.BILLS, frequency = "Monthly", currency = Currencies.EUR),
            RecurringExpenseEntity(title = "B", amount = 120.0, category = ExpenseCategories.BILLS, frequency = "Yearly", currency = Currencies.EUR),
            RecurringExpenseEntity(title = "C", amount = 10.0, category = ExpenseCategories.BILLS, frequency = "Weekly", currency = Currencies.EUR),
            RecurringExpenseEntity(title = "Income", amount = 1000.0, category = ExpenseCategories.INCOME, frequency = "Monthly", currency = Currencies.EUR, isIncome = true)
        )
        assertEquals(63.30, monthlyCommitment(items, Currencies.EUR), 0.0001)
    }

    @Test
    fun budgetLimitRejectsBlankZeroNegativeAndInfinity() {
        assertNull(parseBudgetLimit(""))
        assertNull(parseBudgetLimit("0"))
        assertNull(parseBudgetLimit("-5"))
        assertNull(parseBudgetLimit("abc"))
        assertNull(parseBudgetLimit("1e309"))
        assertEquals(12.50, parseBudgetLimit("12,50")!!, 0.0001)
        assertEquals(100.0, parseBudgetLimit("100")!!, 0.0001)
    }

    @Test
    fun budgetInputKeepsDecimalSeparatorAndCapsDecimals() {
        // 12,50 and 12.50 must stay decimal amounts, not become 1250.
        assertEquals("12,50", filterDecimalInput("12,50"))
        assertEquals("12.50", filterDecimalInput("12.50"))
        assertEquals("12,50", filterDecimalInput("12,50€"))
        assertEquals("12,5", filterDecimalInput("12,5"))
        // Only the first separator survives and no more than two decimals.
        assertEquals("12,34", filterDecimalInput("12,345"))
        assertEquals("12.34", filterDecimalInput("12.34.56"))
        assertEquals("123456", filterDecimalInput("abc123def456"))
        // Length cap prevents absurdly long budgets.
        assertEquals(12, filterDecimalInput("1234567890123456").length)
    }

    @Test
    fun gallerySamplingUsesRealBounds() {
        assertEquals(1, calculateInSampleSizeFor(800, 600, 1024, 1024))
        assertEquals(2, calculateInSampleSizeFor(4000, 3000, 1024, 1024))
        assertEquals(4, calculateInSampleSizeFor(8000, 6000, 1024, 1024))
    }
}
