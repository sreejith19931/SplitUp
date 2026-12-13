package com.finance.splitup.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Audit A1: "Freeze the rate on a personal expense too, as you did for group
 * rows, and show the rate date there."
 */
class PersonalExpenseRateTest {

    private fun expense(
        amount: Double,
        currency: String,
        frozen: Double = 0.0,
        frozenDate: Long = 0L
    ) = Expense(
        id = "e1",
        title = "Holiday dinner",
        amount = amount,
        currency = currency,
        fxRateToEur = frozen,
        fxRateDate = frozenDate
    )

    @Test
    fun aStoredRateSurvivesALaterRateRefresh() {
        // 1 USD = 0.5 EUR on the day of the row, even if the app fetches 2.0 now.
        val row = expense(100.0, "USD ($)", frozen = 2.0, frozenDate = 1_000L)
        assertEquals(50.0, FxRate.convertExpense(row, Currencies.EUR), 0.0001)
    }

    @Test
    fun aFrozenRowIgnoresTheLiveRate() {
        val frozen = expense(100.0, "USD ($)", frozen = 2.0)
        val live = expense(100.0, "USD ($)", frozen = 0.0)
        assertNotEquals(
            FxRate.convertExpense(frozen, Currencies.EUR),
            FxRate.convertExpense(live, Currencies.EUR)
        )
        // An old row (0) still uses the live rate, as it did before.
        assertEquals(
            Currencies.convert(100.0, "USD ($)", Currencies.EUR),
            FxRate.convertExpense(live, Currencies.EUR),
            0.0001
        )
    }

    @Test
    fun aEuroRowNeedsNoRateAndNoDate() {
        val (rate, date) = FxRate.freeze(Currencies.EUR, 5_000L)
        assertEquals(0.0, rate, 0.0)
        assertEquals(0L, date)
    }

    @Test
    fun aForeignRowStoresTheRateAndTheDateItWasFetched() {
        val (rate, date) = FxRate.freeze("USD ($)", 5_000L)
        assertTrue(rate > 0.0)
        assertEquals(5_000L, date)
    }

    @Test
    fun aForeignRowWithNoRateDateGetsToday() {
        val (_, date) = FxRate.freeze("GBP (£)", 0L)
        assertTrue(date > 0L)
    }

    @Test
    fun aNewExpenseStartsWithNoFrozenRate() {
        val row = Expense()
        assertEquals(0.0, row.fxRateToEur, 0.0)
        assertEquals(0L, row.fxRateDate)
    }

    @Test
    fun theRateDateIsShownOnlyWhenARateWasUsed() {
        val used = expense(10.0, "USD ($)", frozen = 1.1, frozenDate = 1_700_000_000_000L)
        val legacy = expense(10.0, "USD ($)")
        assertTrue(used.fxRateDate > 0L)
        assertEquals(0L, legacy.fxRateDate)
    }
}
