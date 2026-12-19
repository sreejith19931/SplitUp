package com.finance.splitup.domain

import com.finance.splitup.data.Expense
import com.finance.splitup.data.ExpenseCategories
import com.finance.splitup.data.Group
import com.finance.splitup.data.GroupExpense
import com.finance.splitup.data.db.IncomeEntity
import com.finance.splitup.data.db.InvestmentEntity
import com.finance.splitup.data.db.RecurringExpenseEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit tests for the dashboard aggregation math (extracted from the VM's
 *  combine block): spent/income/cash-flow, category percentages, group
 *  owed/owes bucketing, budget-exceeded counting and subscription counting. */
class DashboardAggregatorTest {

    private val aggregator = DashboardAggregator()

    private fun personal(
        id: String, title: String, amount: Double,
        category: String = ExpenseCategories.FOOD,
        date: String = "Today", currency: String = "EUR"
    ) = Expense(
        id = id, title = title, amount = amount, category = category,
        date = date, paidBy = "You", currency = currency
    )

    @Test
    fun `spent income and cash flow add up`() {
        val data = aggregator.aggregate(
            allExpenses = listOf(
                personal("1", "Groceries", 40.0),
                personal("2", "Cinema", 20.0, category = ExpenseCategories.ENTERTAINMENT),
                personal("3", "Salary", 200.0, category = ExpenseCategories.INCOME)
            ),
            groups = emptyList(),
            budgets = emptyMap(),
            incomes = listOf(IncomeEntity(amount = 100.0, title = "Side job")),
            recurring = emptyList(),
            investments = emptyList(),
            range = "This Month", selfName = "You", selfEmail = "", targetCurrency = "EUR"
        )
        assertEquals(60.0, data.totalSpent, 0.011)
        assertEquals(300.0, data.totalIncome, 0.011)
        assertEquals(240.0, data.netCashFlow, 0.011)
    }

    @Test
    fun `unset category budget does not count as exceeded`() {
        val data = aggregator.aggregate(
            allExpenses = listOf(
                personal("1", "Groceries", 20.0, category = ExpenseCategories.GROCERIES)
            ),
            groups = emptyList(),
            budgets = mapOf(ExpenseCategories.GROCERIES to 0.0),
            incomes = emptyList(), recurring = emptyList(), investments = emptyList(),
            range = "This Month", selfName = "You", selfEmail = "", targetCurrency = "EUR"
        )
        assertEquals(0, data.exceededBudgetsCount)
    }

    @Test
    fun `category breakdown percentages and ordering`() {
        val data = aggregator.aggregate(
            allExpenses = listOf(
                personal("1", "Groceries", 75.0),
                personal("2", "Taxi", 25.0, category = ExpenseCategories.TRANSPORT)
            ),
            groups = emptyList(), budgets = emptyMap(), incomes = emptyList(),
            recurring = emptyList(), investments = emptyList(),
            range = "This Month", selfName = "You", selfEmail = "", targetCurrency = "EUR"
        )
        assertEquals(2, data.categoryBreakdown.size)
        assertEquals(75.0, data.categoryBreakdown[0].amount, 0.011)
        assertEquals(75.0, data.categoryBreakdown[0].percentage, 0.011)
        assertEquals(25.0, data.categoryBreakdown[1].percentage, 0.011)
        assertTrue(data.categoryBreakdown[0].percentage >= data.categoryBreakdown[1].percentage)
    }

    @Test
    fun `group balances bucket into owed vs owes per group`() {
        // A is owed 15 in each of two groups (pays 30 for A+B, twice).
        fun g(id: String) = Group(
            id = id, name = id, members = listOf("A", "B"),
            expenses = listOf(
                GroupExpense(id = "$id-e1", title = "X", amount = 30.0, paidBy = "A",
                    date = "Today", splitAmong = listOf("A", "B"), currency = "EUR")
            )
        )
        val data = aggregator.aggregate(
            allExpenses = emptyList(),
            groups = listOf(g("g1"), g("g2")),
            budgets = emptyMap(), incomes = emptyList(), recurring = emptyList(),
            investments = emptyList(), range = "This Month",
            selfName = "A", selfEmail = "", targetCurrency = "EUR"
        )
        assertEquals(30.0, data.netGroupOwed, 0.03)
        assertEquals(0.0, data.netGroupOwes, 0.03)
        assertEquals(30.0, data.totalGroupBalance, 0.03)
    }

    @Test
    fun `budget exceeded only counts positive limits actually reached`() {
        val data = aggregator.aggregate(
            allExpenses = listOf(
                personal("1", "Groceries", 50.0),
                personal("2", "Taxi", 10.0, category = ExpenseCategories.TRANSPORT)
            ),
            groups = emptyList(),
            budgets = mapOf(
                "Food & Dining" to 40.0,   // spent 50 >= 40 → exceeded
                "Transport" to 20.0,       // spent 10 < 20 → not exceeded
                " nocategory" to 5.0       // nothing spent → not exceeded
            ),
            incomes = emptyList(), recurring = emptyList(), investments = emptyList(),
            range = "This Month", selfName = "You", selfEmail = "", targetCurrency = "EUR"
        )
        assertEquals(1, data.exceededBudgetsCount)
    }

    @Test
    fun `subscriptions count excludes income rows`() {
        val data = aggregator.aggregate(
            allExpenses = emptyList(), groups = emptyList(), budgets = emptyMap(),
            incomes = emptyList(),
            recurring = listOf(
                RecurringExpenseEntity(title = "Spotify", category = "Entertainment"),
                RecurringExpenseEntity(title = "Salary", category = ExpenseCategories.INCOME),
                RecurringExpenseEntity(title = "Rent", category = "Housing", isIncome = false)
            ),
            investments = emptyList(),
            range = "This Month", selfName = "You", selfEmail = "", targetCurrency = "EUR"
        )
        assertEquals(2, data.activeSubscriptionsCount)
    }

    @Test
    fun `dashboard uses the frozen personal exchange rate`() {
        val originalUsd = com.finance.splitup.data.Currencies.liveUsdRate
        try {
            com.finance.splitup.data.Currencies.liveUsdRate = 1.5
            val frozen = com.finance.splitup.data.FxRate.freeze(com.finance.splitup.data.Currencies.USD, 1_700_000_000_000L)
            com.finance.splitup.data.Currencies.liveUsdRate = 3.0
            val expense = Expense(
                id = "usd", title = "Hotel", amount = 15.0,
                category = ExpenseCategories.TRAVEL, date = "Today", paidBy = "You",
                currency = com.finance.splitup.data.Currencies.USD,
                fxRateToEur = frozen.first, fxRateDate = frozen.second
            )
            val data = aggregator.aggregate(
                allExpenses = listOf(expense), groups = emptyList(), budgets = emptyMap(),
                incomes = emptyList(), recurring = emptyList(), investments = emptyList(),
                range = "This Month", selfName = "You", selfEmail = "", targetCurrency = com.finance.splitup.data.Currencies.EUR
            )
            // 15 USD at the frozen 1.5 is 10 EUR, not 5 EUR at today's 3.0.
            assertEquals(10.0, data.totalSpent, 0.001)
        } finally {
            com.finance.splitup.data.Currencies.liveUsdRate = originalUsd
        }
    }

    @Test
    fun `sell investments subtract from the invested total`() {
        val data = aggregator.aggregate(
            allExpenses = emptyList(), groups = emptyList(), budgets = emptyMap(),
            incomes = emptyList(), recurring = emptyList(),
            investments = listOf(
                InvestmentEntity(title = "Buy", amount = 1000.0, transactionType = "BUY", date = "Today"),
                InvestmentEntity(title = "Sell", amount = 400.0, transactionType = "SELL", date = "Today")
            ),
            range = "This Month", selfName = "You", selfEmail = "", targetCurrency = "EUR"
        )
        assertEquals(600.0, data.totalInvestments, 0.001)
    }

    private fun aggregateSimple(
        expenses: List<Expense> = emptyList(),
        incomes: List<IncomeEntity> = emptyList()
) = aggregator.aggregate(
        allExpenses = expenses, groups = emptyList(), budgets = emptyMap(),
        incomes = incomes, recurring = emptyList(), investments = emptyList(),
        range = "This Month", selfName = "You", selfEmail = "", targetCurrency = "EUR"
    )

    @Test
    fun `financial health hides when there are no entries`() {
        val data = aggregateSimple()
        assertFalse(data.hasRealTransactions)
    }

    @Test
    fun `financial health shows with only an income entry`() {
        val data = aggregateSimple(
            incomes = listOf(IncomeEntity(title = "Salary", amount = 100.0, date = "Today"))
        )
        assertTrue(data.hasRealTransactions)
    }

    @Test
    fun `financial health shows with only an expense entry`() {
        val data = aggregateSimple(
            expenses = listOf(personal("1", "Groceries", 40.0, category = ExpenseCategories.GROCERIES))
        )
        assertTrue(data.hasRealTransactions)
    }

    @Test
    fun `financial health hides with only zero amount entries`() {
        val data = aggregateSimple(
            expenses = listOf(
                personal("1", "Zero expense", 0.0, category = ExpenseCategories.FOOD),
                personal("2", "Zero income", 0.0, category = ExpenseCategories.INCOME)
            ),
            incomes = listOf(IncomeEntity(title = "Zero income", amount = 0.0, date = "Today"))
        )
        assertFalse(data.hasRealTransactions)
    }

    @Test
    fun `range filters apply to expenses incomes and investments`() {
        val data = aggregator.aggregate(
            allExpenses = listOf(
                personal("1", "Now", 10.0, date = "Today"),
                personal("2", "Old", 500.0, date = "Jan 01, 2000")
            ),
            groups = emptyList(), budgets = emptyMap(),
            incomes = listOf(
                IncomeEntity(title = "New", amount = 80.0, date = "Today"),
                IncomeEntity(title = "Old", amount = 900.0, date = "Jan 01, 2000")
            ),
            recurring = emptyList(),
            investments = listOf(
                InvestmentEntity(title = "New inv", amount = 70.0, date = "Today"),
                InvestmentEntity(title = "Old inv", amount = 800.0, date = "Jan 01, 2000")
            ),
            range = "This Month", selfName = "You", selfEmail = "", targetCurrency = "EUR"
        )
        assertEquals(10.0, data.totalSpent, 0.011)
        assertEquals(80.0, data.totalIncome, 0.011)
        assertEquals(70.0, data.totalInvestments, 0.011)
        assertEquals(1, data.filteredExpenses.size)
        assertTrue(data.selectedDateRange == "This Month")
    }
}
