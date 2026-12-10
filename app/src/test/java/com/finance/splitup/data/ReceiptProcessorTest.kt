package com.finance.splitup.data

import com.finance.splitup.ui.screens.parseAmount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReceiptProcessorTest {

    @Test
    fun testSubtotalVsTotalDiscrimination() {
        val ocrText = """
            Trader Joe's
            05/12/2024
            Organic Eggs 4.99
            Almond Milk 3.50
            SUBTOTAL 8.49
            TAX 0.85
            TOTAL 9.34
        """.trimIndent()

        val extracted = ReceiptProcessor.parseReceiptText(ocrText)

        assertEquals("Trader Joe's", extracted.merchantName)
        assertEquals(9.34, extracted.totalAmount, 0.01)
        assertTrue(extracted.lineItems.any { it.name.contains("Organic Eggs", ignoreCase = true) })
        assertTrue(extracted.lineItems.any { it.name.contains("Almond Milk", ignoreCase = true) })
        // Subtotal and Total lines should not be listed as purchase items
        assertTrue(extracted.lineItems.none { it.name.contains("SUBTOTAL", ignoreCase = true) })
        assertTrue(extracted.lineItems.none { it.name.contains("TOTAL", ignoreCase = true) })
    }

    @Test
    fun testCurrencyDetectionUSD() {
        val ocrText = """
            Starbucks Coffee
            Caffe Latte $5.50
            TOTAL $5.50 USD
        """.trimIndent()

        val extracted = ReceiptProcessor.parseReceiptText(ocrText)

        assertEquals(Currencies.USD, extracted.currency)
        assertEquals(5.50, extracted.totalAmount, 0.01)
    }

    @Test
    fun testCurrencyDetectionEUR() {
        val ocrText = """
            Boulangerie Paris
            Croissant 2.50 €
            Espresso 2.00 €
            TOTAL 4.50 €
        """.trimIndent()

        val extracted = ReceiptProcessor.parseReceiptText(ocrText)

        assertEquals(Currencies.EUR, extracted.currency)
        assertEquals(4.50, extracted.totalAmount, 0.01)
    }

    @Test
    fun testSingleItemBillWithCodePaymentAndTaxBreakdown() {
        val ocrText = """
            Electronics Store
            01/11/2024
            Wireless Mouse 29.99 €
            Code 987654321 29.99 €
            TOTAL 29.99 €
            CARD / VISA 29.99 €
            NET 25.20 €
            VAT 19% 4.79 €
        """.trimIndent()

        val extracted = ReceiptProcessor.parseReceiptText(ocrText)

        assertEquals("Electronics Store", extracted.merchantName)
        assertEquals(29.99, extracted.totalAmount, 0.01)
        assertEquals(1, extracted.lineItems.size)
        assertEquals("Wireless Mouse", extracted.lineItems.first().name)
        assertEquals(29.99, extracted.lineItems.first().price, 0.01)
    }

    @Test
    fun testItemCostReconciliationAgainstTotal() {
        val ocrText = """
            Supermarket
            Apples 3.00
            Bread 2.00
            SUBTOTAL 5.00
            TAX 0.50
            TOTAL 5.50
        """.trimIndent()

        val extracted = ReceiptProcessor.parseReceiptText(ocrText)

        assertEquals(5.50, extracted.totalAmount, 0.01)
        val sumOfItems = extracted.lineItems.sumOf { it.price }
        assertEquals(5.00, sumOfItems, 0.01)
    }

    @Test
    fun testEuropeanCommaPriceParsing() {
        val ocrText = """
            SIMMEL
            Pringles H.Cheese 1,89
            Herz.Gouda mittel 2,15
            SUMME € 25,12
        """.trimIndent()

        val extracted = ReceiptProcessor.parseReceiptText(ocrText)

        assertEquals("SIMMEL", extracted.merchantName)
        assertEquals(25.12, extracted.totalAmount, 0.01)
        assertTrue(extracted.lineItems.any { it.name.contains("Pringles", ignoreCase = true) && kotlin.math.abs(it.price - 1.89) < 0.01 })
        assertTrue(extracted.lineItems.any { it.name.contains("Gouda", ignoreCase = true) && kotlin.math.abs(it.price - 2.15) < 0.01 })
    }

    @Test
    fun testCommaAndDotParseAmount() {
        assertEquals(25.12, "25,12".parseAmount(), 0.01)
        assertEquals(25.12, "25.12".parseAmount(), 0.01)
        assertEquals(1.89, "€ 1,89".parseAmount(), 0.01)
        assertEquals(2.0, "2,".parseAmount(), 0.01)
    }

    @Test
    fun testMerchantHeaderExtractionWithAddressAndDecorativeChars() {
        val ocrText = """
            *** WHOLE FOODS MARKET ***
            123 MAIN STREET
            TEL: (555) 019-2834
            STORE #10294
            05/12/2024 14:45
            Organic Avocados 4.99
            TOTAL 4.99
        """.trimIndent()

        val extracted = ReceiptProcessor.parseReceiptText(ocrText)
        assertEquals("WHOLE FOODS MARKET", extracted.merchantName)
        assertEquals(1, extracted.lineItems.size)
        assertEquals("Organic Avocados", extracted.lineItems.first().name)
    }

    @Test
    fun testItemCleaningWithQuantitiesWeightsAndTrailingTax() {
        val ocrText = """
            WELCOME TO TARGET
            Store #402
            0.50 lb @ 4.00 /lb Organic Avocados 2.00 T
            2 x Almond Milk 1L @ 3.49 6.98 T
            SKU# 98234 Artisan Sourdough Bread 5.25
            SUBTOTAL 14.23
            TAX 1.20
            TOTAL 15.43
        """.trimIndent()

        val extracted = ReceiptProcessor.parseReceiptText(ocrText)
        assertEquals("TARGET", extracted.merchantName)
        assertEquals(3, extracted.lineItems.size)
        assertEquals("Organic Avocados", extracted.lineItems[0].name)
        assertEquals(2.00, extracted.lineItems[0].price, 0.01)
        assertEquals("Almond Milk 1L", extracted.lineItems[1].name)
        assertEquals(6.98, extracted.lineItems[1].price, 0.01)
        assertEquals("Artisan Sourdough Bread", extracted.lineItems[2].name)
        assertEquals(5.25, extracted.lineItems[2].price, 0.01)
    }

    @Test
    fun testSimmelGermanReceiptParsing() {
        val ocrText = """
            Peter Simmel Handels GmbH
            Parkackerstr. 1
            82008 Unterhaching
            Tel. 089 / 449991380
            www.simmel.de

            Pringles H.Cheese 1,89 AW
            App Preis / Rabatt -0,20
            Herz.Gouda mittel. 2,15 AW
            Tomaten 1,32 AW
            0,330 kg x 3,99 €/kg
            Ananas Gesch 4,95 A
            G&G Milchbrötch. 1,69 A
            EGEN Clementinen 1,99 AW
            Käs.Güntensberg 8,10 A
            Herz.High Pr.Wraps 1,49 A
            G&G Vollkorntoast 0,89 A
            G&G Fettarme Milch 0,85 A

            Posten: 10
            SUMME € 25,12
            Mastercard € 25,12
        """.trimIndent()

        val extracted = ReceiptProcessor.parseReceiptText(ocrText)
        assertEquals("Peter Simmel Handels GmbH", extracted.merchantName)
        assertEquals(25.12, extracted.totalAmount, 0.01)
        assertEquals(11, extracted.lineItems.size)
        assertTrue(extracted.lineItems.any { it.name.contains("Pringles", ignoreCase = true) && kotlin.math.abs(it.price - 1.89) < 0.01 })
        assertTrue(extracted.lineItems.any { (it.name.contains("Rabatt", ignoreCase = true) || it.name.contains("App Preis", ignoreCase = true)) && kotlin.math.abs(it.price - (-0.20)) < 0.01 })
        assertTrue(extracted.lineItems.any { it.name.contains("Gouda", ignoreCase = true) && kotlin.math.abs(it.price - 2.15) < 0.01 })
        assertTrue(extracted.lineItems.any { it.name.contains("Tomaten", ignoreCase = true) && kotlin.math.abs(it.price - 1.32) < 0.01 })
        assertTrue(extracted.lineItems.any { it.name.contains("Ananas", ignoreCase = true) && kotlin.math.abs(it.price - 4.95) < 0.01 })
        assertTrue(extracted.lineItems.any { it.name.contains("Milch", ignoreCase = true) && kotlin.math.abs(it.price - 0.85) < 0.01 })
    }

    @Test
    fun testDiscountAndCouponDetection() {
        val ocrText = """
            Supermarket Extra
            Organic Milk 3.50
            COUPON -1.00
            App Preis / Rabatt -0,20
            SPECIAL OFFER -1.50
            TOTAL 0.80
        """.trimIndent()

        val extracted = ReceiptProcessor.parseReceiptText(ocrText)
        assertEquals("Supermarket Extra", extracted.merchantName)
        assertEquals(4, extracted.lineItems.size)
        assertTrue(extracted.lineItems.any { it.name.contains("Organic Milk", ignoreCase = true) && kotlin.math.abs(it.price - 3.50) < 0.01 })
        assertTrue(extracted.lineItems.any { it.name.contains("COUPON", ignoreCase = true) && kotlin.math.abs(it.price - (-1.00)) < 0.01 })
        assertTrue(extracted.lineItems.any { it.name.contains("Rabatt", ignoreCase = true) && kotlin.math.abs(it.price - (-0.20)) < 0.01 })
        assertTrue(extracted.lineItems.any { it.name.contains("OFFER", ignoreCase = true) && kotlin.math.abs(it.price - (-1.50)) < 0.01 })
    }

    @Test
    fun testGermanReceiptDatePaymentAndTaxLinesAreNotItems() {
        // QA defect #25: on this receipt the date line (18.11.2026) read as a
        // price, the card line read as an item, the 7 % tax row read as an item
        // and a price-only row got a one-letter name. All four must be skipped.
        val ocrText = """
            ALNA GECI STORE
            Passionsstraße 32
            Datum und Uhrzeit 18.11.2026, 17:53
            Bediener: George Godwin
            Kasse: 1 / 1
            UlrichS Feinkost 1,59 4 0,21 B 6,36
            LaSta Stohr 0,99 1 0,21 B 0,78
            Parfe Sluco Biscuits 795g 4,99 1 0,15 B 4,84
            Dma Fr 3,99 1 0,12 B 3,87
            SUMME 21,85
            Gegeben: Bar/AMEX 21,85
            Rückgeld: 0,00
            Mehrwertsteuer 7,00 % B 1,43
            Nettobetrag 20,42
        """.trimIndent()

        val extracted = ReceiptProcessor.parseReceiptText(ocrText)

        assertTrue(extracted.lineItems.none { it.name.contains("Datum", ignoreCase = true) })
        assertTrue(extracted.lineItems.none { it.name.contains("Uhrzeit", ignoreCase = true) })
        assertTrue(extracted.lineItems.none { it.name.contains("AMEX", ignoreCase = true) })
        assertTrue(extracted.lineItems.none { it.name.contains("Card", ignoreCase = true) })
        assertTrue(extracted.lineItems.none { it.name.contains("Mehrwert", ignoreCase = true) })
        assertTrue(extracted.lineItems.none { it.name.contains("%", ignoreCase = true) })
        assertTrue(extracted.lineItems.all { item -> item.name.count { it.isLetter() } >= 2 })
        assertTrue(extracted.lineItems.size <= 6)
    }

    @Test
    fun `receipt currency covers the offered list, not only four`() {
        assertEquals(Currencies.CHF, detectCurrency("Total 25.00 CHF\nMigros"))
        assertEquals(Currencies.CAD, detectCurrency("TOTAL 12.00 CA$\nToronto"))
        assertEquals(Currencies.AUD, detectCurrency("Total A$ 9.50"))
        assertEquals(Currencies.SGD, detectCurrency("Total S$ 8.00"))
        assertEquals(Currencies.AED, detectCurrency("Total 45.00 AED"))
        assertEquals(Currencies.CNY, detectCurrency("Total 88.00 CNY"))
        assertEquals(Currencies.JPY, detectCurrency("Total 1200 JPY"))
        assertEquals(Currencies.INR, detectCurrency("Total ₹450"))
        assertEquals(Currencies.GBP, detectCurrency("Total £12.40"))
        assertEquals(Currencies.USD, detectCurrency("Total $12.40"))
        assertEquals(Currencies.EUR, detectCurrency("Total 12,40 €"))
        assertEquals(Currencies.EUR, detectCurrency("Total 12.40"))
    }
}
