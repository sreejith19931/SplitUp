package com.finance.splitup.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A failed push must be visible and must be cleared only by a push that works.
 */
class PushFailuresTest {

    @Test
    fun anEmptyLogHasNothingToShow() {
        val log = PushFailureLog.empty()

        assertTrue(log.isEmpty())
        assertEquals(0, log.count())
        assertEquals("", log.encoded())
    }

    @Test
    fun aFailedExpenseIsRecordedWithItsTitle() {
        val log = PushFailureLog.empty().record(PushFailures.expenseKey("e1"), "Rent share")

        assertEquals(1, log.count())
        assertEquals("Rent share", log.labelOf("expense:e1"))
        assertTrue(log.keys().contains("expense:e1"))
    }

    @Test
    fun aSecondFailureOnTheSameRowReplacesTheLabel() {
        val log = PushFailureLog.empty()
            .record(PushFailures.expenseKey("e1"), "Old title")
            .record(PushFailures.expenseKey("e1"), "New title")

        assertEquals(1, log.count())
        assertEquals("New title", log.labelOf("expense:e1"))
    }

    @Test
    fun aSuccessfulPushClearsOnlyItsOwnRow() {
        val log = PushFailureLog.empty()
            .record(PushFailures.expenseKey("e1"), "Rent")
            .record(PushFailures.PERSONAL_DATA, "Personal data")
            .clear(PushFailures.expenseKey("e1"))

        assertEquals(1, log.count())
        assertNull(log.labelOf("expense:e1"))
        assertEquals("Personal data", log.labelOf(PushFailures.PERSONAL_DATA))
    }

    @Test
    fun theLogSurvivesARestart() {
        val log = PushFailureLog.empty()
            .record(PushFailures.expenseKey("e1"), "Rent")
            .record(PushFailures.expenseKey("e2"), "Lunch")

        val readBack = PushFailureLog.parse(log.encoded())

        assertEquals(log.all(), readBack.all())
        assertEquals(2, readBack.count())
    }

    @Test
    fun aBrokenStoredLineIsSkipped() {
        val log = PushFailureLog.parse("garbage without a separator\nexpense:e1|Rent\n")

        assertEquals(1, log.count())
        assertEquals("Rent", log.labelOf("expense:e1"))
        assertFalse(log.isEmpty())
    }

    @Test
    fun anEmptyKeyIsNotRecorded() {
        assertEquals(0, PushFailureLog.empty().record("", "Nothing").count())
    }

    @Test
    fun clearAllLeavesNothingToRetry() {
        val log = PushFailureLog.empty()
            .record(PushFailures.expenseKey("e1"), "Rent")
            .clearAll()

        assertTrue(log.isEmpty())
    }
}
