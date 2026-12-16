package com.finance.splitup.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DataFixesTest {

    @Test
    fun clearCrashFileRemovesTheOldCrashReport() {
        val dir = File(System.getProperty("java.io.tmpdir"), "splitup-crash-test-${System.nanoTime()}")
        dir.mkdirs()
        try {
            val crash = File(dir, AppLog.CRASH_FILE)
            crash.writeText("old crash")
            assertTrue(crash.isFile)
            assertTrue(AppLog.clearCrashFileIn(dir))
            assertFalse(crash.exists())
            // Clearing when there is nothing is not an error.
            assertTrue(AppLog.clearCrashFileIn(dir))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun receiptTaxRoundingUsesMoneyMath() {
        val ocr = """
            Shop
            Coffee 4.00
            TAX 1.005
            TOTAL 5.01
        """.trimIndent()
        val receipt = ReceiptProcessor.parseReceiptText(ocr)
        assertEquals(
            com.finance.splitup.domain.MoneyMath.round2(receipt.taxAmount),
            receipt.taxAmount,
            1e-9
        )
    }
}
