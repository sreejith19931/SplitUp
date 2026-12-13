package com.finance.splitup.data.repository

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every table counts. An investment row was left out of the check, so the
 * screen said "all synced" while the row was still queued.
 */
class UnsyncedRowsTest {

    private fun anyQueued(
        expenses: Boolean = false,
        groups: Boolean = false,
        incomes: Boolean = false,
        investments: Boolean = false,
        recurring: Boolean = false,
        budgets: Boolean = false
    ) = UnsyncedRows.anyQueued(expenses, groups, incomes, investments, recurring, budgets)

    @Test
    fun nothingQueuedMeansSynced() {
        assertFalse(anyQueued())
    }

    @Test
    fun aQueuedInvestmentCounts() {
        assertTrue(anyQueued(investments = true))
    }

    @Test
    fun eachTableCounts() {
        assertTrue(anyQueued(expenses = true))
        assertTrue(anyQueued(groups = true))
        assertTrue(anyQueued(incomes = true))
        assertTrue(anyQueued(recurring = true))
        assertTrue(anyQueued(budgets = true))
    }
}
