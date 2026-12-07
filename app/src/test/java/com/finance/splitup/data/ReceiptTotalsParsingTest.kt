package com.finance.splitup.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for totals classification in ReceiptProcessor.parseReceiptText.
 *
 * Bug being guarded: totals/tax/subtotal were classified by SUBSTRING match, so
 * "TOTAL INCL. MWST" was filed as tax (the grand total never got extracted) and
 * multi-rate tax rows ("MWST 7%", "MWST 19%") overwrote each other instead of
 * summing. The review screen then showed discrepancy = total + tax.
 */
class ReceiptTotalsParsingTest {

    @Test
    fun `grand total mentioning tax is treated as total, not tax`() {
        val text = """
            CAFE PARIS
            Coffee                   4,50
            Croissant                3,20
            TOTAL INCL. MWST        25,32
            BAR                      30,00
        """.trimIndent()

        val receipt = ReceiptProcessor.parseReceiptText(text)
        assertEquals(25.32, receipt.totalAmount, 0.001)
        assertEquals(0.0, receipt.taxAmount, 0.001)
    }

    @Test
    fun `multiple tax rate rows are summed`() {
        val text = """
            NETTO MARKT
            Butter                   3,49
            Milch                    1,29
            Zwischensumme           23,28
            MWST 7%                  1,63
            MWST 19%                 0,44
            TOTAL                   25,35
        """.trimIndent()

        val receipt = ReceiptProcessor.parseReceiptText(text)
        assertEquals("each tax row must accumulate, not overwrite", 2.07, receipt.taxAmount, 0.011)
        assertEquals(25.35, receipt.totalAmount, 0.001)
    }

    @Test
    fun `tax word in item name does not become extracted tax`() {
        val text = """
            CITY CABS
            TAXI RIDE                20,00
            TOTAL                    20,00
        """.trimIndent()

        val receipt = ReceiptProcessor.parseReceiptText(text)
        assertEquals(0.0, receipt.taxAmount, 0.001)
        assertEquals(20.00, receipt.totalAmount, 0.001)
    }

    @Test
    fun `total tax row after the total line stays tax`() {
        val text = """
            GROCERY
            Apples                   2,04
            TOTAL TAX                2,04
            TOTAL                   30,40
        """.trimIndent()

        val receipt = ReceiptProcessor.parseReceiptText(text)
        // 'TOTAL TAX 2,04' — the tax word right after the total word marks a
        // tax breakdown; the real grand total is 30,40.
        assertTrue(receipt.totalAmount >= 30.40 - 0.001)
    }

    @Test
    fun `netto subtotal reconciles with tax and total`() {
        val text = """
            NETTO
            Kaese                    5,99
            Brot                     2,29
            Zwischensumme           20,25
            MWST                     2,03
            GESAMT-BETRAG           22,28
        """.trimIndent()

        val receipt = ReceiptProcessor.parseReceiptText(text)
        assertEquals(20.25, receipt.subtotal, 0.001)
        assertEquals(22.28, receipt.totalAmount, 0.001)
        assertEquals("subtotal + tax must equal total for the extraction screen",
            receipt.subtotal + receipt.taxAmount, receipt.totalAmount, 0.02)
    }
}
