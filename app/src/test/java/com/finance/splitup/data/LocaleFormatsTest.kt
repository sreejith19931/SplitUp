package com.finance.splitup.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.util.Locale

/**
 * Audit: "Dates and numbers follow the device language. A German phone shows
 * 13. Dez. 2026 and 1.234,56."
 */
class LocaleFormatsTest {

    private val day = LocalDate.of(2026, 12, 13)

    @Test
    fun germanPhoneShowsGermanOrderAndComma() {
        assertEquals("13.12.2026", LocaleFormats.mediumDate(day, Locale.GERMANY))
        assertEquals("1.234,56", LocaleFormats.amount(1234.56, locale = Locale.GERMANY))
        assertEquals("3,5", LocaleFormats.amount(3.5, 1, Locale.GERMANY))
    }

    @Test
    fun englishPhoneShowsEnglishOrderAndDot() {
        assertEquals("Dec 13, 2026", LocaleFormats.mediumDate(day, Locale.US))
        assertEquals("1,234.56", LocaleFormats.amount(1234.56, locale = Locale.US))
    }

    @Test
    fun theSharedHelpersUseTheDeviceLanguage() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertEquals("1.234,56", LocaleFormats.fixed2(1234.56))
            assertEquals("1.235", LocaleFormats.fixed0(1234.56))
            Locale.setDefault(Locale.US)
            assertEquals("1,234.56", LocaleFormats.fixed2(1234.56))
            assertEquals("1,235", LocaleFormats.fixed0(1234.56))
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun amountKeepsTheRequestedDecimals() {
        assertEquals("1.235", LocaleFormats.amount(1234.56, decimalPlaces = 0, locale = Locale.GERMANY))
        assertEquals("7,50", LocaleFormats.amount(7.5, locale = Locale.GERMANY))
    }

    @Test
    fun aLanguageWithoutItsOwnPatternStillGivesADate() {
        val text = LocaleFormats.mediumDate(day, Locale.forLanguageTag("sv-SE"))
        assertTrue(text.contains("2026"))
        assertTrue(text.contains("13"))
    }
}
