package com.finance.splitup.data

import com.finance.splitup.domain.CalculateGroupMetricsUseCase
import com.finance.splitup.domain.CalculateGroupSettlementsUseCase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rate of an expense is frozen when the row is made. A later rate refresh
 * must not move a past balance.
 */
class FxRateTest {

    private val originalUsd = Currencies.liveUsdRate

    @After
    fun restoreRates() {
        Currencies.liveUsdRate = originalUsd
    }

    private fun group(vararg expenses: GroupExpense) = Group(
        id = "g1",
        name = "Trip",
        members = listOf("A", "B"),
        memberEmails = listOf("a@x.com", "b@x.com"),
        createdBy = "A",
        ownerEmail = "a@x.com",
        expenses = expenses.toList()
    )

    private fun usdExpense(
        id: String,
        amount: Double,
        frozenRate: Double,
        rateDate: Long = 1_700_000_000_000L
    ) = GroupExpense(
        id = id,
        title = "Dinner $id",
        amount = amount,
        paidBy = "A",
        currency = Currencies.USD,
        splitAmong = listOf("A", "B"),
        fxRateToEur = frozenRate,
        fxRateDate = rateDate
    )

    @Test
    fun aFrozenRateSurvivesARateRefresh() {
        Currencies.liveUsdRate = 1.5
        val rate = FxRate.freeze(Currencies.USD, 1_700_000_000_000L).first
        Currencies.liveUsdRate = 2.0

        // 15 USD at the frozen 1.5 is 10 EUR, not the 7.50 of today's rate.
        assertEquals(10.0, FxRate.convert(15.0, Currencies.USD, Currencies.EUR, rate), 0.0001)
    }

    @Test
    fun anOldRowWithoutARateUsesTheLiveRate() {
        Currencies.liveUsdRate = 2.0

        assertEquals(7.5, FxRate.convert(15.0, Currencies.USD, Currencies.EUR, 0.0), 0.0001)
    }

    @Test
    fun aRowInTheTargetCurrencyNeedsNoConversion() {
        assertEquals(15.0, FxRate.convert(15.0, Currencies.EUR, Currencies.EUR, 5.0), 0.0001)
    }

    @Test
    fun aEuroRowFreezesNothing() {
        val frozen = FxRate.freeze(Currencies.EUR, 1_700_000_000_000L)

        assertEquals(0.0, frozen.first, 0.0)
        assertEquals(0L, frozen.second)
    }

    @Test
    fun theFrozenRateCarriesTheDateOfThatRate() {
        val frozen = FxRate.freeze(Currencies.USD, 1_700_000_000_000L)

        assertTrue(frozen.first > 0.0)
        assertEquals(1_700_000_000_000L, frozen.second)
    }

    @Test
    fun aPastBalanceDoesNotMoveWhenTheRateChanges() {
        Currencies.liveUsdRate = 1.5
        val rate = FxRate.freeze(Currencies.USD, 1_700_000_000_000L).first
        val g = group(usdExpense("e1", 15.0, rate))
        val useCase = CalculateGroupSettlementsUseCase()

        val before = useCase.calculateNetBalances(g, Currencies.EUR, "A", "a@x.com")
        Currencies.liveUsdRate = 2.5
        val after = useCase.calculateNetBalances(g, Currencies.EUR, "A", "a@x.com")

        assertEquals(before, after)
        // B owes half of the frozen 10 EUR, not half of the 6 EUR of today.
        assertEquals(-5.0, after["B"] ?: 0.0, 0.001)
    }

    @Test
    fun theRateDateIsShownOnlyWhenARowWasConverted() {
        val frozen = FxRate.freeze(Currencies.USD, 1_700_000_000_000L)
        val converted = group(usdExpense("e1", 10.0, frozen.first, frozen.second))
        val euroOnly = group(
            GroupExpense(id = "e2", amount = 10.0, paidBy = "A", currency = Currencies.EUR)
        )

        assertEquals(frozen.second, FxRate.frozenDateFor(converted, Currencies.EUR))
        assertEquals(0L, FxRate.frozenDateFor(euroOnly, Currencies.EUR))
        val noonLocal = java.time.LocalDate.of(2023, 11, 14)
            .atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals("14 Nov 2023", FxRate.label(noonLocal))
    }

    // ---------- Item 3: the total equals the rows ----------

    @Test
    fun theGroupTotalIsRoundedToCents() {
        val g = group(
            usdExpense("e1", 10.01, 1.08),
            usdExpense("e2", 10.02, 1.08),
            usdExpense("e3", 10.03, 1.08)
        )

        val total = CalculateGroupMetricsUseCase().calculateTotalGroupSpent(g, Currencies.USD)

        // The rows add up to the total at cent level.
        assertEquals(30.06, total, 0.0)
        assertEquals(30.06, com.finance.splitup.domain.MoneyMath.round2(total), 0.0)
    }

    @Test
    fun cnyIsConvertedAsCnyAndNotAsJpy() {
        // CNY (¥) and JPY (¥) share a symbol. 100 CNY is about 12.82 EUR at
        // 7.80 CNY per EUR, never 100/162 EUR (the JPY rate). Pin the live
        // rates so a network refresh in another test cannot change the values.
        val oldCny = Currencies.liveCnyRate
        val oldJpy = Currencies.liveJpyRate
        try {
            Currencies.liveCnyRate = 7.80
            Currencies.liveJpyRate = 162.0
            assertEquals("🇨🇳", Currencies.getFlag(Currencies.CNY))
            assertEquals("🇯🇵", Currencies.getFlag(Currencies.JPY))
            assertEquals(100.0 / 7.80, Currencies.convertToEUR(100.0, Currencies.CNY), 0.001)
            assertTrue(Currencies.convertToEUR(100.0, Currencies.CNY) > 10.0)
            assertEquals(100.0, Currencies.convert(100.0, Currencies.CNY, Currencies.CNY), 0.0001)
            // Converting to CNY uses the CNY rate too.
            val cny = Currencies.convert(1.0, Currencies.EUR, Currencies.CNY)
            assertEquals(7.80, cny, 0.001)
        } finally {
            Currencies.liveCnyRate = oldCny
            Currencies.liveJpyRate = oldJpy
        }
    }

    @Test
    fun theGroupTotalUsesTheFrozenRate() {
        Currencies.liveUsdRate = 2.0
        // The group's own currency comes from its first row, so the euro row is
        // first and the dollar row is the one that needs a conversion.
        val g = group(
            GroupExpense(id = "e0", amount = 0.0, paidBy = "A", currency = Currencies.EUR),
            usdExpense("e1", 20.0, 2.0)
        )
        val metrics = CalculateGroupMetricsUseCase()

        // 20 USD at the frozen rate of 2.0 is 10 EUR.
        assertEquals(10.0, metrics.calculateTotalGroupSpent(g, Currencies.EUR), 0.0)
        Currencies.liveUsdRate = 4.0
        assertEquals(10.0, metrics.calculateTotalGroupSpent(g, Currencies.EUR), 0.0)
    }
}
