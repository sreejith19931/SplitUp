package com.finance.splitup.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Audit A2: "Record a failed push with 'not yet uploaded' and retry on the
 * single income, investment, budget, recurring and group pushes, as you did
 * for expenses."
 */
class PushFailureKeysTest {

    private val allKeys = listOf(
        PushFailures.expenseKey("x1"),
        PushFailures.incomeKey("x1"),
        PushFailures.investmentKey("x1"),
        PushFailures.budgetKey("Food"),
        PushFailures.recurringKey("x1"),
        PushFailures.groupKey("x1"),
        PushFailures.PERSONAL_DATA
    )

    @Test
    fun everySinglePushHasItsOwnKey() {
        assertEquals(allKeys.size, allKeys.toSet().size)
    }

    @Test
    fun eachFailureIsShownWithWhatFailed() {
        var log = PushFailureLog.empty()
        for (key in allKeys) log = log.record(key, "Row $key")
        assertEquals(allKeys.size, log.count())
        assertEquals("Row income:x1", log.labelOf("income:x1"))
        assertEquals("Row budget:Food", log.labelOf("budget:Food"))
    }

    @Test
    fun aSuccessfulSinglePushClearsOnlyItsKey() {
        var log = PushFailureLog.empty()
        for (key in allKeys) log = log.record(key, "Row $key")

        log = log.clear(PushFailures.incomeKey("x1"))

        assertNull(log.labelOf("income:x1"))
        assertEquals(allKeys.size - 1, log.count())
        assertTrue(log.keys().contains(PushFailures.groupKey("x1")))
        assertTrue(log.keys().contains(PushFailures.PERSONAL_DATA))
    }

    @Test
    fun aSuccessfulBatchClearsEveryKeyItUploaded() {
        var log = PushFailureLog.empty()
        for (key in allKeys) log = log.record(key, "Row $key")

        log = log.clear(
            listOf(
                PushFailures.expenseKey("x1"),
                PushFailures.groupKey("x1"),
                PushFailures.PERSONAL_DATA
            )
        )

        assertEquals(allKeys.size - 3, log.count())
        assertNull(log.labelOf(PushFailures.expenseKey("x1")))
        assertNull(log.labelOf(PushFailures.groupKey("x1")))
        assertNull(log.labelOf(PushFailures.PERSONAL_DATA))
        assertTrue(log.keys().contains(PushFailures.incomeKey("x1")))
        assertTrue(log.keys().contains(PushFailures.budgetKey("Food")))
    }

    @Test
    fun twoRowsOfTheSameKindDoNotOverwriteEachOther() {
        val log = PushFailureLog.empty()
            .record(PushFailures.incomeKey("a"), "Salary")
            .record(PushFailures.incomeKey("b"), "Refund")
        assertEquals(2, log.count())
        assertEquals("Salary", log.labelOf("income:a"))
        assertEquals("Refund", log.labelOf("income:b"))
        assertNotEquals(PushFailures.incomeKey("a"), PushFailures.incomeKey("b"))
    }
}
