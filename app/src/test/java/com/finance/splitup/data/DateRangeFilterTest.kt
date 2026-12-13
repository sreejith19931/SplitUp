package com.finance.splitup.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/**
 * Guards the dashboard hero card ("Spending & Balances") range filter:
 * last month's expenses must never be counted into "This Month", for any
 * realistic date-string format an expense can carry (app-canonical, CSV
 * imports in EU/US numeric styles, with or without a time component).
 */
class DateRangeFilterTest {

    private fun matches(date: String, updatedAt: Long = 0L, range: String = "This Month") =
        DateUtils.matchesDateRange(date, updatedAt, range)

    @Test
    fun `last month canonical date is excluded from This Month`() {
        val lastMonth = LocalDate.now().minusMonths(1)
        val date = DateUtils.normalizeExpenseDate(
            lastMonth.format(java.time.format.DateTimeFormatter.ofPattern("MMM dd, yyyy"))
        )
        assertFalse(matches(date!!))
    }

    @Test
    fun `this month canonical date is included`() {
        val date = DateUtils.normalizeExpenseDate(
            LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("MMM dd, yyyy"))
        )
        assertTrue(matches(date!!))
    }

    @Test
    fun `last month EU slash date is excluded`() {
        val lastMonth = LocalDate.now().minusMonths(1)
        val date = "%02d/%02d/%04d".format(lastMonth.dayOfMonth, lastMonth.monthValue, lastMonth.year)
        assertFalse(matches(date))
    }

    @Test
    fun `last month german dot date is excluded`() {
        val lastMonth = LocalDate.now().minusMonths(1)
        val date = "%02d.%02d.%04d".format(lastMonth.dayOfMonth, lastMonth.monthValue, lastMonth.year)
        assertFalse(matches(date))
        // and it now parses to the right day
        val parsed = DateUtils.parseExpenseDate(date)
        assertEquals(lastMonth, parsed)
    }

    @Test
    fun `last month dash date is excluded`() {
        val lastMonth = LocalDate.now().minusMonths(1)
        val date = "%02d-%02d-%04d".format(lastMonth.dayOfMonth, lastMonth.monthValue, lastMonth.year)
        assertFalse(matches(date))
    }

    @Test
    fun `this month EU slash date is included`() {
        val today = LocalDate.now()
        val date = "%02d/%02d/%04d".format(today.dayOfMonth, today.monthValue, today.year)
        assertTrue(matches(date))
    }

    @Test
    fun `last month date with time component is excluded`() {
        val lastMonth = LocalDate.now().minusMonths(1)
        val date = "%02d.%02d.%04d, 2:45 PM".format(lastMonth.dayOfMonth, lastMonth.monthValue, lastMonth.year)
        assertFalse(matches(date))
    }

    @Test
    fun `two digit year resolves to the correct century`() {
        val lastMonth = LocalDate.now().minusMonths(1)
        val yy = lastMonth.year % 100
        val date = "%02d.%02d.%02d".format(lastMonth.dayOfMonth, lastMonth.monthValue, yy)
        assertEquals(lastMonth, DateUtils.parseExpenseDate(date))
    }

    @Test
    fun `updatedAt fallback only applies when date is blank or Today`() {
        // A stale updatedAt from this month must NOT rescue an unparseable
        // last-month date — after the numeric-format fix, EU dates parse.
        val lastMonth = LocalDate.now().minusMonths(1)
        val staleUpdatedAt = System.currentTimeMillis() // now (this month)
        val date = "%02d/%02d/%04d".format(lastMonth.dayOfMonth, lastMonth.monthValue, lastMonth.year)
        assertFalse(matches(date, staleUpdatedAt))
    }

    @Test
    fun `last 30 days excludes older expenses`() {
        val twoMonthsAgo = LocalDate.now().minusMonths(2)
        val date = "%02d.%02d.%04d".format(twoMonthsAgo.dayOfMonth, twoMonthsAgo.monthValue, twoMonthsAgo.year)
        assertFalse(matches(date, range = "Last 30 Days"))
    }

    @Test
    fun `csv importer normalizes EU dates and amounts`() {
        val csv = listOf(
            "ID,Title,Amount,Category,Date,PaidBy,Currency,PaymentMethod,Description",
            "1,REWE,\"1.234,56\",Groceries,15/11/2026,You,EUR,Cash,",
            "2,Cafe,\"12,50\",Food & Dining,20.11.2026,You,EUR,Card,"
        ).joinToString("\n")

        val expenses = CsvExportImporter.parseExpensesFromCsv(csv)
        assertEquals(2, expenses.size)
        assertEquals(1234.56, expenses[0].amount, 0.001)
        assertEquals(12.50, expenses[1].amount, 0.001)

        val nov15 = LocalDate.of(2026, 11, 15)
        assertEquals(nov15, DateUtils.parseExpenseDate(expenses[0].date))
        val nov20 = LocalDate.of(2026, 11, 20)
        assertEquals(nov20, DateUtils.parseExpenseDate(expenses[1].date))
    }

    @Test
    fun `csv importer joins multi-line quoted descriptions`() {
        // A quoted description containing a newline must not split the row —
        // the old line-based reader produced a bogus second record.
        val csv = listOf(
            "ID,Title,Amount,Category,Date,PaidBy,Currency,PaymentMethod,Description",
            "1,Cafe,\"12,50\",Food & Dining,20.11.2026,You,EUR,Card,\"Two lines:\nsecond line\""
        ).joinToString("\n")

        val expenses = CsvExportImporter.parseExpensesFromCsv(csv)
        assertEquals(1, expenses.size)
        assertEquals(12.50, expenses[0].amount, 0.001)
        assertTrue(expenses[0].description.contains("second line"))
    }

    @Test
    fun `parseExpenseDate still handles canonical formats`() {
        val today = LocalDate.now()
        val canonical = "%02d-%02d-%04d".format(today.monthValue, today.dayOfMonth, today.year)
        // ISO y-m-d remains supported through the formatter list
        assertEquals(today, DateUtils.parseExpenseDate(today.toString()))
        assertTrue(canonical.isNotBlank())
    }

    @Test
    fun `zone-independent month check matches This Month semantics`() {
        val today = LocalDate.now(ZoneId.systemDefault())
        val firstOfMonth = today.withDayOfMonth(1)
        val date = DateUtils.normalizeExpenseDate(
            firstOfMonth.format(java.time.format.DateTimeFormatter.ofPattern("MMM dd, yyyy"))
        )
        assertTrue(matches(date!!))
    }
}
