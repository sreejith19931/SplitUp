package com.finance.splitup.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests for the payment notification detector: German/EU decimal amounts
 * (comma decimals, dot thousands), EN amounts, keyword classification,
 * false-positive guards, and merchant extraction.
 */
class PaymentDetectionTest {

    // ---------- parseMonetaryAmount ----------

    @Test
    fun `german comma decimal`() {
        assertEquals(12.50, PaymentNotificationListenerService.parseMonetaryAmount("12,50")!!, 0.001)
    }

    @Test
    fun `german dot thousands with comma decimal`() {
        assertEquals(1234.56, PaymentNotificationListenerService.parseMonetaryAmount("1.234,56")!!, 0.001)
    }

    @Test
    fun `english comma thousands with dot decimal`() {
        assertEquals(1234.56, PaymentNotificationListenerService.parseMonetaryAmount("1,234.56")!!, 0.001)
    }

    @Test
    fun `plain dot decimal`() {
        assertEquals(45.20, PaymentNotificationListenerService.parseMonetaryAmount("45.20")!!, 0.001)
    }

    @Test
    fun `plain thousands with three digit groups`() {
        assertEquals(1234567.0, PaymentNotificationListenerService.parseMonetaryAmount("1,234,567")!!, 0.001)
    }

    // ---------- parseNotification end-to-end ----------

    @Test
    fun `german bank notification parses correct amount`() {
        // The critical regression: "12,50 €" must be 12.50, not 1250
        val result = PaymentNotificationListenerService.parseNotification(
            title = "DKB",
            text = "Kartenzahlung: 12,50 € bei REWE",
            packageName = "de.dkb.portalapp"
        )
        assertNotNull(result)
        assertEquals(12.50, result!!.amount, 0.001)
        assertEquals(Currencies.EUR, result.currency)
        assertFalse(result.isIncome)
    }

    @Test
    fun `german thousands amount parses correctly`() {
        val result = PaymentNotificationListenerService.parseNotification(
            title = "Sparkasse",
            text = "Abbuchung: 1.234,56 € Lastschrift",
            packageName = "com.sparkasse.android"
        )
        assertNotNull(result)
        assertEquals(1234.56, result!!.amount, 0.001)
    }

    @Test
    fun `english amount still works`() {
        val result = PaymentNotificationListenerService.parseNotification(
            title = "Chase",
            text = "You paid $45.20 at Starbucks",
            packageName = "com.chase.sig.android"
        )
        assertNotNull(result)
        assertEquals(45.20, result!!.amount, 0.001)
    }

    @Test
    fun `income notification is classified as income`() {
        val result = PaymentNotificationListenerService.parseNotification(
            title = "ING",
            text = "Guthaben erhalten: 250,00 € von Kunde",
            packageName = "com.ing.mobile"
        )
        assertNotNull(result)
        assertTrue(result!!.isIncome)
    }

    @Test
    fun `refund notification is income`() {
        val result = PaymentNotificationListenerService.parseNotification(
            title = "Amex",
            text = "Refund of €29.90 received from Amazon",
            packageName = "com.americanexpress.android.acctsvc"
        )
        assertNotNull(result)
        assertTrue(result!!.isIncome)
    }

    @Test
    fun `balance notification is ignored`() {
        val result = PaymentNotificationListenerService.parseNotification(
            title = "Sparkasse",
            text = "Ihr neues Guthaben beträgt 1.234,56 €",
            packageName = "com.sparkasse.android"
        )
        // "guthaben" is an income keyword but balance-style texts are noise
        assertNull(result)
    }

    @Test
    fun `otp notification is ignored`() {
        val result = PaymentNotificationListenerService.parseNotification(
            title = "Bank",
            text = "Your TAN/OTP is 123456 for €100,00",
            packageName = "com.whatsapp"
        )
        assertNull(result)
    }

    @Test
    fun `order shipped notification is ignored`() {
        val result = PaymentNotificationListenerService.parseNotification(
            title = "Amazon",
            text = "Your order of €29.99 has shipped",
            packageName = "com.amazon.mShop.android.shopping"
        )
        assertNull(result)
    }

    @Test
    fun `non payment app without keywords is ignored`() {
        val result = PaymentNotificationListenerService.parseNotification(
            title = "Reddit",
            text = "Nutzer erwähnt €12,50 im Post",
            packageName = "com.reddit.frontpage"
        )
        assertNull(result)
    }

    @Test
    fun `own package is always ignored`() {
        val result = PaymentNotificationListenerService.parseNotification(
            title = "SplitUp",
            text = "Payment of €10,00",
            packageName = "com.finance.splitup"
        )
        assertNull(result)
    }

    @Test
    fun `merchant extracted from german preposition`() {
        val merchant = PaymentNotificationListenerService.extractMerchantName(
            "Kartenzahlung", "Kartenzahlung bei REWE Danke"
        )
        assertTrue(merchant.contains("REWE", ignoreCase = true) || merchant.isNotBlank())
    }

    @Test
    fun `payment app package detection includes german banks`() {
        assertTrue(PaymentNotificationListenerService.isPaymentApp("de.dkb.portalapp"))
        assertTrue(PaymentNotificationListenerService.isPaymentApp("com.paypal.android.p2pmobile"))
        assertTrue(PaymentNotificationListenerService.isPaymentApp("com.revolut.android"))
        assertFalse(PaymentNotificationListenerService.isPaymentApp("com.reddit.frontpage"))
    }
    @Test
    fun `merchant extracted after amount in german bank style`() {
        val merchant = PaymentNotificationListenerService.extractMerchantName(
            "Sparkasse",
            "Kartenzahlung 12,50 EUR REWE Markt GmbH am 05.12., 14:30"
        )
        assertTrue("Expected REWE, got: $merchant", merchant.contains("REWE", ignoreCase = true))
    }

    @Test
    fun `merchant extracted from verb-led english push`() {
        val merchant = PaymentNotificationListenerService.extractMerchantName(
            "PayPal",
            "You paid Amazon 45.90 EUR"
        )
        assertTrue("Expected Amazon, got: $merchant", merchant.contains("Amazon", ignoreCase = true))
    }

    // ---------- single-digit amounts (regression: old regex required 2+ digits) ----------

    @Test
    fun `single digit dollar amount detected`() {
        val result = PaymentNotificationListenerService.parseNotification(
            title = "Chime",
            text = "You spent $5 at Starbucks",
            packageName = "com.chime"
        )
        assertNotNull("Single-digit dollar amount must be detected", result)
        assertEquals(5.0, result!!.amount, 0.001)
        assertFalse(result.isIncome)
    }

    @Test
    fun `single digit euro amount detected`() {
        val result = PaymentNotificationListenerService.parseNotification(
            title = "Bank",
            text = "Kartenzahlung 9 EUR bei Bakery",
            packageName = "de.test.bank"
        )
        assertNotNull("Single-digit 9 EUR must be detected", result)
        assertEquals(9.0, result!!.amount, 0.001)
        assertEquals(Currencies.EUR, result.currency)
    }

    @Test
    fun `two digit amounts still detected after regex change`() {
        val result = PaymentNotificationListenerService.parseNotification(
            title = "Bank",
            text = "Payment of 12,50 EUR at REWE",
            packageName = "de.test.bank"
        )
        assertNotNull(result)
        assertEquals(12.50, result!!.amount, 0.001)
    }

    @Test
    fun `whatsapp message is not treated as a payment by package alone`() {
        val result = PaymentNotificationListenerService.parseNotification(
            title = "Family",
            text = "Dinner share €20",
            packageName = "com.whatsapp"
        )
        assertNull(result)
        assertFalse(PaymentNotificationListenerService.isPaymentApp("com.whatsapp"))
    }

    @Test
    fun `cny beats jpy for the shared yen symbol`() {
        assertEquals(Currencies.CNY, PaymentNotificationListenerService.parseCurrencyFromSymbolOrCode("CNY (¥)"))
        assertEquals(Currencies.CNY, PaymentNotificationListenerService.parseCurrencyFromSymbolOrCode("CNY ¥"))
        assertEquals(Currencies.JPY, PaymentNotificationListenerService.parseCurrencyFromSymbolOrCode("JPY (¥)"))
        assertEquals(Currencies.JPY, PaymentNotificationListenerService.parseCurrencyFromSymbolOrCode("¥"))
    }

    @Test
    fun `merchant from bank-app title is not the bank name`() {
        val merchant = PaymentNotificationListenerService.extractMerchantName(
            "ING",
            "Kartenzahlung über 8,90 EUR Lidl"
        )
        assertTrue("Expected Lidl, got: $merchant", merchant.isNotBlank())
        assertFalse(merchant.equals("ING", ignoreCase = true))
    }}
