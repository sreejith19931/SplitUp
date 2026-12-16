package com.finance.splitup.data

import com.finance.splitup.domain.CalculateGroupSettlementsUseCase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfSettlementsTest {

    @Test
    fun pdfUsesCanonicalSettlementLinesForOneDebtorAndTwoCreditors() {
        // A paid 60 for A, B and C: B and C each owe A 20. The old PDF nested
        // loop printed every debtor/creditor pair with minOf on the original
        // balances. The summary helper must use the canonical settlement engine.
        val group = Group(
            id = "g1",
            name = "Trip",
            members = listOf("A", "B", "C"),
            expenses = listOf(
                GroupExpense(
                    id = "e1",
                    title = "Dinner",
                    amount = 60.0,
                    paidBy = "A",
                    splitAmong = listOf("A", "B", "C"),
                    currency = Currencies.USD
                )
            )
        )
        val lines = PdfGenerator.summarySettlements(group, "A", "a@x.com")
        assertEquals(2, lines.size)
        assertTrue(lines.all { it.to == "A" && it.amount == 20.0 })
        assertEquals(setOf("B", "C"), lines.map { it.from }.toSet())

        val expected = CalculateGroupSettlementsUseCase().calculateSettlements(group, Currencies.USD, "A", "a@x.com")
        assertEquals(expected, lines)
    }
}
