package com.finance.splitup.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CsvExportImporterTest {

    @Test
    fun `investment export is parsed again and an expense file is not`() {
        val investmentCsv = """
            ID,AssetTitle,Amount,AssetCategory,BrokerOrPlatform,Currency,Date,Description
            inv-1,ETF World,250.00,Stocks & Equities,Trade Republic,EUR,2026-12-01,Monthly buy
        """.trimIndent()
        val rows = CsvExportImporter.parseInvestmentsFromCsv(investmentCsv)
        assertEquals(1, rows.size)
        assertEquals("ETF World", rows[0].title)
        assertEquals(250.0, rows[0].amount, 0.001)
        assertEquals("Trade Republic", rows[0].brokerOrPlatform)

        val expenseCsv = """
            ID,Title,Amount,Category,Date,PaidBy,Currency
            e-1,Coffee,3.50,Food & Dining,Today,You,EUR
        """.trimIndent()
        assertTrue(CsvExportImporter.parseInvestmentsFromCsv(expenseCsv).isEmpty())
    }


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

    @Test
    fun `group name with reserved path characters becomes a safe file name`() {
        val safe = CsvExportImporter.sanitizeFileNamePart("Trip / 2026: A\\B*?")
        assertTrue(safe, safe.isNotBlank())
        assertTrue(safe, !safe.contains('/') && !safe.contains('\\') && !safe.contains(':'))
        assertTrue(safe, !safe.contains('*') && !safe.contains('?'))
        assertEquals("Group", CsvExportImporter.sanitizeFileNamePart(""))
    }

    @Test
    fun `group export csv round-trips instead of importing zero rows`() {
        val csv = """
            ID,Group,Title,Amount,PaidBy,Date,SplitAmong,Currency,Category
            id1,QA 10 Dec Group,QA 10 Dec Exported,12.50,You,2026-12-10,"A; B",EUR,Shopping
        """.trimIndent()

        val parsed = CsvExportImporter.parseExpensesFromCsv(csv)

        assertEquals(1, parsed.size)
        val row = parsed[0]
        assertEquals("QA 10 Dec Exported", row.title)
        assertEquals(12.5, row.amount, 0.001)
        assertEquals("Shopping", row.category)
        assertEquals("You", row.paidBy)
        assertEquals("EUR", row.currency)
    }
}
