package com.finance.splitup.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * An unreadable date must fail, not become today. A silent fallback moved an
 * expense into the wrong month.
 */
class DateInputFailureTest {

    @Test
    fun anUnreadableDateIsRefused() {
        assertNull(DateUtils.normalizeExpenseDate("sometime after lunch"))
        assertNull(DateUtils.normalizeExpenseDate("not a date"))
        assertNull(DateUtils.normalizeExpenseDate("32.13.2026"))
    }

    @Test
    fun aReadableDateStillWorks() {
        assertNotNull(DateUtils.normalizeExpenseDate("Today"))
        assertNotNull(DateUtils.normalizeExpenseDate("Yesterday"))
        assertNotNull(DateUtils.normalizeExpenseDate("14 Nov 2026"))
        assertNotNull(DateUtils.normalizeExpenseDate("14.11.2026"))
    }

    @Test
    fun theMessageNamesTheTextAndSaysNothingWasSaved() {
        val message = DateUtils.unreadableDateMessage("someday")

        assertTrue(message, message.contains("\"someday\""))
        assertTrue(message, message.contains("Nothing was saved"))
        assertTrue(message, message.contains("14 Nov 2026"))
    }

    @Test
    fun aBlankInputGetsAReadablePlaceholder() {
        val message = DateUtils.unreadableDateMessage("   ")

        assertTrue(message, message.contains("(empty)"))
    }

    @Test
    fun anUnreadableDateIsNotReplacedByToday() {
        val normalized = DateUtils.normalizeExpenseDate("someday")
        val todayText = java.time.LocalDate.now()
            .format(java.time.format.DateTimeFormatter.ofPattern("MMM dd, yyyy", java.util.Locale.US))

        assertEquals(null, normalized)
        assertTrue(normalized?.contains(todayText) != true)
    }
}
