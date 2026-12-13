package com.finance.splitup.domain

import com.finance.splitup.data.ExpenseCategories
import com.finance.splitup.data.Group
import com.finance.splitup.data.GroupExpense
import org.junit.Assert.assertEquals
import org.junit.Test

/** Pins the group-spent aggregation rules: settlement expenses (by category
 *  AND by the legacy title heuristic) are excluded from total group spent,
 *  income rows subtract, and mixed currencies convert to the group's base. */
class GroupSpentMetricsTest {

    private fun exp(
        id: String,
        title: String,
        amount: Double,
        category: String = ExpenseCategories.FOOD,
        currency: String = "EUR",
        paidBy: String = "A"
    ) = GroupExpense(
        id = id, title = title, amount = amount, paidBy = paidBy,
        date = "Today", splitAmong = listOf("A", "B"), currency = currency,
        category = category
    )

    private fun group(vararg expenses: GroupExpense) = Group(
        name = "G", members = listOf("A", "B"), expenses = expenses.toList()
    )

    @Test
    fun `plain expenses sum directly`() {
        val g = group(exp("1", "Dinner", 20.0), exp("2", "Taxi", 10.0))
        assertEquals(30.0, CalculateGroupMetricsUseCase().calculateTotalGroupSpent(g), 0.001)
    }

    @Test
    fun `settlement expenses by category are excluded`() {
        val g = group(
            exp("1", "Dinner", 20.0),
            exp("2", "Payment: B to A", 10.0, category = ExpenseCategories.SETTLEMENT)
        )
        assertEquals(20.0, CalculateGroupMetricsUseCase().calculateTotalGroupSpent(g), 0.001)
    }

    @Test
    fun `legacy settlement rows by title are excluded too`() {
        val g = group(
            exp("1", "Dinner", 20.0),
            exp("2", "Settlement transfer", 10.0)
        )
        assertEquals(20.0, CalculateGroupMetricsUseCase().calculateTotalGroupSpent(g), 0.001)
    }

    @Test
    fun `income rows subtract from total spent`() {
        val g = group(
            exp("1", "Dinner", 20.0),
            exp("2", "Group kitty top-up", 5.0, category = ExpenseCategories.INCOME)
        )
        assertEquals(15.0, CalculateGroupMetricsUseCase().calculateTotalGroupSpent(g), 0.001)
    }

    @Test
    fun `mixed currencies convert to the group base currency`() {
        val g = group(
            exp("1", "Dinner", 20.0, currency = "EUR"),
            exp("2", "Taxi", 10.0, currency = "USD")
        )
        val result = CalculateGroupMetricsUseCase().calculateTotalGroupSpent(g)
        // Group base is the first expense's currency (EUR); the USD row must be
        // converted, not raw-added: result must differ from a naive 30.0.
        // The total is at cent level, so the expected value is rounded too.
        val expected = com.finance.splitup.domain.MoneyMath.round2(
            20.0 + com.finance.splitup.data.Currencies.convert(10.0, "USD", "EUR")
        )
        assertEquals(expected, result, 0.001)
    }
}
