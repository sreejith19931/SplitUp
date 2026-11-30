package com.finance.splitup.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests for receipt date extraction (ReceiptProcessor.parseReceiptText):
 * German dd.mm.yyyy / dd.mm.yy formats, DATUM keyword lines, ISO dates,
 * US textual dates, and guarding against prices masquerading as dates.
 */
class ReceiptDateParsingTest {

    private fun dateOf(vararg lines: String): String =
        ReceiptProcessor.parseReceiptText(lines.joinToString("\n")).date

    @Test
    fun `german dot date with 4 digit year`() {
        assertEquals("Nov 30, 2026", dateOf("REWE Markt GmbH", "Datum: 30.11.2026", "SUMME 11,90 EUR"))
    }

    @Test
    fun `german dot date with 2 digit year on keyword line`() {
        assertEquals("Nov 30, 2026", dateOf("ALDI SÜD", "Datum 30.11.26", "Gesamt 12,50"))
    }

    @Test
    fun `two digit year resolves to 21st century`() {
        assertEquals("Jan 05, 2025", dateOf("EDEKA", "Datum: 05.01.25", "SUMME 3,99"))
    }

    @Test
    fun `price does not masquerade as a date`() {
        // 1.29 looks like a d.m.yy date but sits on a plain price line
        val result = ReceiptProcessor.parseReceiptText("Kiosk\nMilch 1,29\nBrot 2,19")
        assertEquals("Today", result.date)
    }

    @Test
    fun `iso date is detected`() {
        assertEquals("Nov 30, 2026", dateOf("Lidl", "2026-11-30", "SUMME 9,99"))
    }

    @Test
    fun `us textual date is detected`() {
        assertEquals("Nov 30, 2026", dateOf("Whole Foods Market", "Nov 30, 2026", "TOTAL 14.68"))
    }

    @Test
    fun `day first textual german date is detected`() {
        assertEquals("Nov 30, 2026", dateOf("Bäckerei Müller", "30 November 2026", "Gesamt 4,50"))
    }

    @Test
    fun `keyword line wins over earlier unlabelled date`() {
        assertEquals("Dec 01, 2026", dateOf("REWE", "30.11.2026", "Datum: 01.12.2026", "SUMME 5,00"))
    }

    @Test
    fun `netto brutto mwst are separated`() {
        val result = ReceiptProcessor.parseReceiptText(
            listOf(
                "REWE Markt GmbH",
                "Datum: 30.11.2026",
                "Netto: 10,00",
                "MwSt 19%: 1,90",
                "SUMME 11,90",
                "EUR"
            ).joinToString("\n")
        )
        assertEquals(10.0, result.subtotal, 0.001)   // netto
        assertEquals(1.90, result.taxAmount, 0.001)  // MwSt
        assertEquals(11.90, result.totalAmount, 0.001) // brutto
    }

    @Test
    fun `slash dates stay supported`() {
        assertEquals("Nov 30, 2026", dateOf("Store", "30/11/2026", "TOTAL 5.00"))
    }

    @Test
    fun `no date falls back to Today`() {
        assertEquals("Today", dateOf("Some Shop", "TOTAL 8,00"))
    }

    @Test
    fun `date output always parses with DateUtils`() {
        val normalized = dateOf("REWE", "Datum: 30.11.2026", "SUMME 4,99")
        val parsed = DateUtils.parseExpenseDate(normalized)
        assertEquals(2026, parsed.year)
        assertEquals(11, parsed.monthValue)
        assertEquals(30, parsed.dayOfMonth)
        assertTrue(normalized.isNotBlank())
    }
}
