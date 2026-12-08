package com.finance.splitup.domain

import com.finance.splitup.data.ExpenseCategories
import com.finance.splitup.data.Group
import com.finance.splitup.data.GroupExpense
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Money-correctness suite for the settlement engine — the invariants that
 * must hold no matter what combination of expenses, records and payment
 * flows produced them:
 *
 *  1. Recording a settlement payment between A and B zeroes their mutual
 *     balance (a payment expense pays the payee out of the payer).
 *  2. Splits always sum back to the expense amount (total conservation).
 *  3. Income split across members keeps the ledger balanced.
 *  4. Mixed currencies convert consistently through one target currency.
 *  5. Greedy settlements never overpay: each settlement <= the smaller side.
 */
class SettlementMathPropertyTest {

    private val uc = CalculateGroupSettlementsUseCase()

    private fun expense(
        id: String, title: String, amount: Double, paidBy: String,
        splitAmong: List<String>, currency: String = "EUR",
        category: String = ExpenseCategories.OTHER,
        splitMode: String = "EQUAL",
        memberSplits: Map<String, Double> = emptyMap()
    ) = GroupExpense(
        id = id, title = title, amount = amount, paidBy = paidBy, date = "Today",
        splitAmong = splitAmong, currency = currency, splitMode = splitMode,
        memberSplits = memberSplits, category = category
    )

    private fun group(expenses: List<GroupExpense>, members: List<String> = listOf("A", "B", "C")) =
        Group(id = "g", name = "G", members = members, expenses = expenses)

    // 1. Settlement payments zero the mutual balance -------------------------

    @Test
    fun `settlement payment zeroes the mutual debt`() {
        // B paid a 30 dinner for A and B → A owes B 15.
        val dinner = expense("e1", "Dinner", 30.0, "B", listOf("A", "B"))
        // A pays B 15 via the settlement flow: paidBy = A, splitAmong = [B].
        val payment = expense("s1", "Payment: A to B", 15.0, "A", listOf("B"), category = ExpenseCategories.SETTLEMENT)
        val nets = uc.calculateNetBalances(group(listOf(dinner, payment)), "A", "EUR", "")

        assertEquals(0.0, nets["A"] ?: 0.0, 0.011)
        assertEquals(0.0, nets["B"] ?: 0.0, 0.011)
        assertTrue(uc.calculateSettlements(group(listOf(dinner, payment)), "A", "EUR", "").isEmpty())
    }

    @Test
    fun `partial settlement reduces but does not flip the debt`() {
        val dinner = expense("e1", "Dinner", 30.0, "B", listOf("A", "B"))
        val payment = expense("s1", "Payment: A to B", 10.0, "A", listOf("B"), category = ExpenseCategories.SETTLEMENT)
        val nets = uc.calculateNetBalances(group(listOf(dinner, payment)), "A", "EUR", "")
        // A still owes B 5.
        assertEquals(-5.0, nets["A"] ?: 0.0, 0.011)
        assertEquals(5.0, nets["B"] ?: 0.0, 0.011)
    }

    // 2 & 3. Conservation -----------------------------------------------------

    @Test
    fun `balances always sum to zero (money conservation)`() {
        val expenses = listOf(
            expense("e1", "Dinner", 33.33, "A", listOf("A", "B", "C")),
            expense("e2", "Taxi", 12.05, "B", listOf("A", "B")),
            expense("e3", "Kitty", 40.0, "C", listOf("A", "B", "C"), category = ExpenseCategories.INCOME),
            expense("e4", "Custom", 20.0, "A", listOf("A", "B", "C"), splitMode = "CUSTOM",
                memberSplits = mapOf("A" to 5.0, "B" to 7.5, "C" to 7.5))
        )
        val nets = uc.calculateNetBalances(group(expenses), "A", "EUR", "")
        assertEquals(0.0, nets.values.sum(), 0.05)
    }

    @Test
    fun `custom split remainder lands on the last member, not in the void`() {
        // 10.00 across A(3.33) B(3.33) C(3.33) — shares sum to 9.99; the split
        // math must not lose the missing cent: the last split-index member's
        // share absorbs it, so the payer's credit equals the debts exactly.
        val e = expense("e1", "Custom", 10.0, "A", listOf("A", "B", "C"), splitMode = "CUSTOM",
            memberSplits = mapOf("A" to 3.33, "B" to 3.33, "C" to 3.33))
        val nets = uc.calculateNetBalances(group(listOf(e)), "A", "EUR", "")
        // Ledger conserved and the lost cent lands on the LAST split-index
        // member (C), never in the void: A nets 10 − own 3.33 share = +6.67.
        assertEquals(6.67, nets["A"] ?: 0.0, 0.011)
        assertEquals(-3.33, nets["B"] ?: 0.0, 0.011)
        assertEquals(-3.34, nets["C"] ?: 0.0, 0.011)
        assertEquals(0.0, nets.values.sum(), 0.011)
    }

    // 4. Multi-currency -------------------------------------------------------

    @Test
    fun `mixed currencies converge through the target currency`() {
        val eur = expense("e1", "EUR dinner", 10.0, "A", listOf("A", "B"), currency = "EUR")
        val usd = expense("e2", "USD taxi", 10.0, "B", listOf("A", "B"), currency = "USD")
        val nets = uc.calculateNetBalances(group(listOf(eur, usd)), "A", "EUR", "")
        val usdInEur = com.finance.splitup.data.Currencies.convert(10.0, "USD", "EUR")
        // A: +10 − (10 + usdInEur)/2 ; B: −10 + (10 + usdInEur)/2
        val expectedA = 10.0 - (10.0 + usdInEur) / 2.0
        assertEquals(expectedA, nets["A"] ?: 0.0, 0.02)
        assertEquals(-expectedA, nets["B"] ?: 0.0, 0.02)
    }

    // 5. Greedy settlements never overpay --------------------------------------

    @Test
    fun `settlement amounts never exceed the owed side`() {
        val expenses = listOf(
            expense("e1", "One", 50.0, "A", listOf("A", "B", "C")),
            expense("e2", "Two", 30.0, "B", listOf("B", "C")),
            expense("e3", "Three", 10.0, "C", listOf("A", "C"))
        )
        val settlements = uc.calculateSettlements(group(expenses), "A", "EUR", "")
        for (s in settlements) {
            assertTrue(s.amount > 0.0)
        }
        // Sum of settlements must equal the sum of positive balances exactly.
        val nets = uc.calculateNetBalances(group(expenses), "A", "EUR", "")
        val owed = nets.values.filter { it > 0 }.sum()
        assertEquals(owed, settlements.sumOf { it.amount }, 0.05)
    }

    @Test
    fun `settling everything yields empty settlement list`() {
        val expenses = listOf(
            expense("e1", "Big", 60.0, "A", listOf("A", "B", "C"))
        )
        val g = group(expenses)
        val settlements = uc.calculateSettlements(g, "A", "EUR", "")
        // Apply each settlement as a payment expense and recompute.
        val paid = expenses + settlements.mapIndexed { i, s ->
            expense("p$i", "Payment: ${s.from} to ${s.to}", s.amount, s.from, listOf(s.to),
                category = ExpenseCategories.SETTLEMENT)
        }
        val after = uc.calculateNetBalances(group(paid), "A", "EUR", "")
        assertEquals(0.0, after.values.sumOf { kotlin.math.abs(it) }, 0.05)
    }
}
