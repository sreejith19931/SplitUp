package com.finance.splitup.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InvestmentBrokersTest {
    @Test
    fun `german brokers are present`() {
        val all = InvestmentBrokers.all
        assertTrue(all.containsAll(listOf("Trade Republic", "Scalable Capital", "DEGIRO", "comdirect", "DKB")))
    }

    @Test
    fun `indian brokers are present`() {
        val all = InvestmentBrokers.all
        assertTrue(all.containsAll(listOf("Zerodha", "Groww", "Upstox", "Angel One", "ICICI Direct")))
    }

    @Test
    fun `blank query returns broad suggestions including indian`() {
        val suggestions = InvestmentBrokers.suggestions("")
        assertTrue(suggestions.any { it.contains("Trade Republic") || it.contains("Zerodha") })
    }

    @Test
    fun `query filters case-insensitively`() {
        assertEquals(listOf("Groww"), InvestmentBrokers.suggestions("grow"))
        assertTrue(InvestmentBrokers.suggestions("zer").contains("Zerodha"))
    }
}
