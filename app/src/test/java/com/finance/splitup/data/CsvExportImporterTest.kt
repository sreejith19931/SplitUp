package com.finance.splitup.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvExportImporterTest {

    @Test
    fun `negative amounts and Income rows import as income`() {
        val csv = """
            ID,Title,Amount,Category,Date,PaidBy,Currency,PaymentMethod,Description
            id1,Salary,-2500,Income,01.12.2026,Sreejith,EUR,Bank,
            id2,Refund,-19.95,Other,02.12.2026,You,EUR,Card,
            id3,Regular expense,-NOT-A-NUMBER,Other,03.12.2026,You,EUR,Cash,
            id4,Normal,12.5,Food & Dining,04.12.2026,You,EUR,Cash,
        """.trimIndent()

        val parsed = CsvExportImporter.parseExpensesFromCsv(csv)

        val salary = parsed.first { it.title == "Salary" }
        assertEquals(ExpenseCategories.INCOME, salary.category)
        assertEquals(2500.0, salary.amount, 0.001)

        val refund = parsed.first { it.title == "Refund" }
        assertEquals(ExpenseCategories.INCOME, refund.category)
        assertEquals(19.95, refund.amount, 0.001)

        // Non-blank unparseable amount is a broken row, not a €0.00 expense.
        assertTrue(parsed.none { it.title == "-NOT-A-NUMBER" })

        val normal = parsed.first { it.title == "Normal" }
        assertEquals(12.5, normal.amount, 0.001)
        assertEquals(ExpenseCategories.FOOD, normal.category)
    }
}
