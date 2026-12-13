package com.finance.splitup.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

/**
 * Audit A3: "Display parsing of an old stored date: show the raw value with a
 * note instead of falling back to today." Plus B1: the stored value is one
 * fixed form, the screen shows the device form.
 */
class StoredDateDisplayTest {

    private lateinit var previous: Locale

    @Before
    fun saveLocale() {
        previous = Locale.getDefault()
    }

    @After
    fun restoreLocale() {
        Locale.setDefault(previous)
    }

    @Test
    fun aStoredFixedDateIsShownInTheDeviceForm() {
        Locale.setDefault(Locale.GERMANY)
        assertEquals(
            "13. Dez. 2026",
            DateUtils.formatDisplayDate("Dec 13, 2026", todayOverride = LocalDate.of(2026, 1, 1))
        )
        Locale.setDefault(Locale.US)
        assertEquals(
            "Dec 13, 2026",
            DateUtils.formatDisplayDate("Dec 13, 2026", todayOverride = LocalDate.of(2026, 1, 1))
        )
    }

    @Test
    fun anUnreadableStoredValueKeepsItsTextAndSaysSo() {
        val shown = DateUtils.formatDisplayDate("sometime in May", todayOverride = LocalDate.of(2026, 1, 1))
        assertTrue("the raw value stays visible: $shown", shown.contains("sometime in May"))
        assertTrue("the note explains it: $shown", shown.contains(DateUtils.UNREADABLE_DATE_NOTE))
    }

    @Test
    fun theRateDateFollowsTheDeviceLanguageToo() {
        val noon = java.time.ZonedDateTime.of(2026, 12, 13, 12, 0, 0, 0, java.time.ZoneId.systemDefault())
            .toInstant().toEpochMilli()
        Locale.setDefault(Locale.GERMANY)
        assertEquals("13. Dez. 2026", FxRate.displayLabel(noon))
        Locale.setDefault(Locale.US)
        assertEquals("Dec 13, 2026", FxRate.displayLabel(noon))
        // A report keeps the one fixed form.
        assertEquals("13 Dec 2026", FxRate.label(noon))
    }

    @Test
    fun anUnreadableValueIsNeverShownAsToday() {
        val today = LocalDate.of(2026, 12, 13)
        val shown = DateUtils.formatDisplayDate("not a date", todayOverride = today)
        assertTrue(shown != "Today")
        assertTrue(!shown.startsWith("Today"))
    }

    @Test
    fun anEmptyValueWithNoTimestampAlsoKeepsTheNote() {
        val shown = DateUtils.formatDisplayDate("  ", updatedAt = 0L, todayOverride = LocalDate.of(2026, 12, 13))
        assertTrue(shown.contains(DateUtils.UNREADABLE_DATE_NOTE))
    }

    @Test
    fun theParserStillGivesAFallbackDateForFilters() {
        // Filters need a date; only the screen shows the raw value with a note.
        assertEquals(LocalDate.now(), DateUtils.parseExpenseDate("not a date"))
    }
}
