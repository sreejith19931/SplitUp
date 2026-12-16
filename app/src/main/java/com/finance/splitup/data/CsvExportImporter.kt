package com.finance.splitup.data

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object CsvExportImporter {

    fun exportExpensesToCsv(context: Context, expenses: List<Expense>): File {
        val fileName = "SplitUp_Personal_Expenses_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.csv"
        val file = File(context.cacheDir, fileName)
        
        val sb = StringBuilder()
        sb.append("ID,Title,Amount,Category,Date,PaidBy,Currency,PaymentMethod,Description\n")

        for (exp in expenses) {
            val id = escapeCsv(exp.id)
            val title = escapeCsv(exp.title)
            val amount = String.format(Locale.US, "%.2f", exp.amount)
            val category = escapeCsv(exp.category)
            val date = escapeCsv(exp.date)
            val paidBy = escapeCsv(exp.paidBy)
            val currency = escapeCsv(exp.currency)
            val method = escapeCsv(exp.paymentMethod)
            val desc = escapeCsv(exp.description)
            sb.append("$id,$title,$amount,$category,$date,$paidBy,$currency,$method,$desc\n")
        }

        FileOutputStream(file).use { out ->
            out.write(sb.toString().toByteArray(Charsets.UTF_8))
        }
        return file
    }

    fun exportInvestmentsToCsv(context: Context, investments: List<com.finance.splitup.data.db.InvestmentEntity>): File {
        val fileName = "SplitUp_Investments_Portfolio_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.csv"
        val file = File(context.cacheDir, fileName)

        val sb = StringBuilder()
        sb.append("ID,AssetTitle,Amount,AssetCategory,BrokerOrPlatform,Currency,Date,Description\n")

        for (inv in investments) {
            val id = escapeCsv(inv.id)
            val title = escapeCsv(inv.title)
            val amount = String.format(Locale.US, "%.2f", inv.amount)
            val category = escapeCsv(inv.category)
            val broker = escapeCsv(inv.brokerOrPlatform)
            val currency = escapeCsv(inv.currency)
            val date = escapeCsv(inv.date)
            val desc = escapeCsv(inv.description)
            sb.append("$id,$title,$amount,$category,$broker,$currency,$date,$desc\n")
        }

        FileOutputStream(file).use { out ->
            out.write(sb.toString().toByteArray(Charsets.UTF_8))
        }
        return file
    }

    /** Makes a group name safe to use as one file-name part on every OS. */
    internal fun sanitizeFileNamePart(name: String): String {
        val cleaned = name.trim().replace(Regex("[^A-Za-z0-9._-]+"), "_")
            .trim('_', '.')
        return cleaned.ifBlank { "Group" }.take(60)
    }

    fun exportGroupToCsv(context: Context, group: Group): File {
        val fileName = "SplitUp_${sanitizeFileNamePart(group.name)}_Expenses_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.csv"
        val file = File(context.cacheDir, fileName)

        val sb = StringBuilder()
        sb.append("ID,Group,Title,Amount,PaidBy,Date,SplitAmong,Currency,Category\n")

        for (exp in group.expenses) {
            val id = escapeCsv(exp.id)
            val groupName = escapeCsv(group.name)
            val title = escapeCsv(exp.title)
            val amount = String.format(Locale.US, "%.2f", exp.amount)
            val paidBy = escapeCsv(exp.paidBy)
            val date = escapeCsv(exp.date)
            val splitAmong = escapeCsv(exp.splitAmong.joinToString("; "))
            val currency = escapeCsv(exp.currency)
            val category = escapeCsv(exp.category)
            sb.append("$id,$groupName,$title,$amount,$paidBy,$date,$splitAmong,$currency,$category\n")
        }

        FileOutputStream(file).use { out ->
            out.write(sb.toString().toByteArray(Charsets.UTF_8))
        }
        return file
    }

    fun parseExpensesFromCsv(csvText: String): List<Expense> {
        val rows = splitCsvRows(csvText)
        if (rows.size <= 1) return emptyList()

        // Map columns by header name when a header is present: the personal
        // export puts Date before PaidBy, the group export puts Group before
        // Title and PaidBy before Date, so fixed positions only work for some
        // files (a group export used to import zero rows).
        val header = parseCsvLine(rows[0]).map { it.trim().lowercase(Locale.US) }
        val columns = header.withIndex().associate { (i, name) -> name to i }
        fun col(name: String, fallback: Int): Int = columns[name] ?: fallback
        val hasNamedHeader = columns.containsKey("title") && columns.containsKey("amount")
        val titleIdx = if (hasNamedHeader) col("title", 1) else 1
        val amountIdx = if (hasNamedHeader) col("amount", 2) else 2
        val categoryIdx = if (hasNamedHeader) col("category", 3) else 3
        val dateIdx = if (hasNamedHeader) col("date", 4) else 4
        val paidByIdx = if (hasNamedHeader) col("paidby", 5) else 5
        val currencyIdx = if (hasNamedHeader) col("currency", 6) else 6
        val methodIdx = if (hasNamedHeader) col("paymentmethod", 7) else 7
        val descIdx = if (hasNamedHeader) col("description", 8) else 8

        val parsedExpenses = mutableListOf<Expense>()
        for (i in 1 until rows.size) {
            val tokens = parseCsvLine(rows[i])
            if (tokens.size >= 3 && amountIdx < tokens.size) {
                fun cell(index: Int): String = tokens.getOrNull(index) ?: ""
                val title = if (cell(titleIdx).isNotBlank()) cell(titleIdx) else cell(0)
                val amountStr = cell(amountIdx)
                // Handles both "1,234.56" (EN) and "1.234,56" (DE) conventions
                val amount = PaymentNotificationListenerService.parseMonetaryAmount(amountStr.trim())
                // A non-blank amount column that fails to parse is a broken row,
                // not a €0.00 transaction — skip it.
                val parsedAmount = amount ?: 0.0
                val skipBrokenAmount = amount == null && amountStr.isNotBlank()
                val rawCategory = if (cell(categoryIdx).isNotBlank()) cell(categoryIdx) else ExpenseCategories.OTHER
                // Negative amounts and explicit Income rows are income, not a
                // €0.00 expense — normalize to the app's income convention.
                val isIncomeRow = rawCategory.equals(ExpenseCategories.INCOME, ignoreCase = true) || parsedAmount < 0
                val category = if (isIncomeRow) ExpenseCategories.INCOME else rawCategory
                val adjustedAmount = if (isIncomeRow) kotlin.math.abs(parsedAmount) else parsedAmount
                // Normalize into the app-canonical date so range filters
                // ("This Month" etc.) classify the expense correctly.
                // An unreadable date keeps its raw text here; the import path
                // then skips the row instead of moving it to today.
                val date = if (cell(dateIdx).isNotBlank()) {
                    DateUtils.normalizeExpenseDate(cell(dateIdx)) ?: cell(dateIdx)
                } else "Today"
                val paidBy = if (cell(paidByIdx).isNotBlank()) cell(paidByIdx) else "You"
                val currency = if (cell(currencyIdx).isNotBlank()) cell(currencyIdx) else Currencies.EUR
                val paymentMethod = if (cell(methodIdx).isNotBlank()) cell(methodIdx) else "Cash"
                val desc = cell(descIdx)

                if (!skipBrokenAmount && (adjustedAmount > 0.0 || title.isNotBlank())) {
                    parsedExpenses.add(
                        Expense(
                            title = title,
                            amount = adjustedAmount,
                            category = category,
                            date = date,
                            paidBy = paidBy,
                            currency = currency,
                            paymentMethod = paymentMethod,
                            description = desc
                        )
                    )
                }
            }
        }
        return parsedExpenses
    }

    /**
     * Gap #20: parses an investments CSV (the header written by
     * [exportInvestmentsToCsv]). Returns an empty list for any other file, so the
     * caller can fall back to the expense parser.
     */
    fun parseInvestmentsFromCsv(csvText: String): List<com.finance.splitup.data.db.InvestmentEntity> {
        val rows = splitCsvRows(csvText)
        if (rows.size <= 1) return emptyList()
        val header = parseCsvLine(rows[0]).map { it.trim().lowercase(Locale.US) }
        val columns = header.withIndex().associate { (i, name) -> name to i }
        if (!columns.containsKey("assettitle")) return emptyList()

        fun col(name: String, fallback: Int): Int = columns[name] ?: fallback
        val titleIdx = col("assettitle", 1)
        val amountIdx = col("amount", 2)
        val categoryIdx = col("assetcategory", 3)
        val brokerIdx = col("brokerorplatform", 4)
        val currencyIdx = col("currency", 5)
        val dateIdx = col("date", 6)
        val descIdx = col("description", 7)

        val parsed = mutableListOf<com.finance.splitup.data.db.InvestmentEntity>()
        for (i in 1 until rows.size) {
            val tokens = parseCsvLine(rows[i])
            if (tokens.size <= amountIdx) continue
            fun cell(index: Int): String = tokens.getOrNull(index) ?: ""
            val title = cell(titleIdx)
            val amount = PaymentNotificationListenerService.parseMonetaryAmount(cell(amountIdx).trim()) ?: continue
            if (title.isBlank() || amount <= 0.0) continue
            parsed.add(
                com.finance.splitup.data.db.InvestmentEntity(
                    title = title,
                    amount = amount,
                    category = cell(categoryIdx).ifBlank { "Stocks & Equities" },
                    brokerOrPlatform = cell(brokerIdx),
                    currency = cell(currencyIdx).ifBlank { Currencies.EUR },
                    date = cell(dateIdx).ifBlank { "Today" },
                    description = cell(descIdx),
                    isDirty = true
                )
            )
        }
        return parsed
    }

    /** Splits raw CSV text into logical rows, joining physical lines that sit
     *  inside a quoted field — quoted descriptions with embedded newlines used
     *  to split into bogus rows. An unterminated trailing quote flushes at EOF. */
    internal fun splitCsvRows(csvText: String): List<String> {
        val rows = mutableListOf<String>()
        val sb = StringBuilder()
        var inQuotes = false
        for (ch in csvText) {
            when {
                ch == '"' -> {
                    inQuotes = !inQuotes
                    sb.append(ch)
                }
                (ch == '\n' || ch == '\r') && !inQuotes -> {
                    if (sb.isNotEmpty()) rows.add(sb.toString())
                    sb.clear()
                }
                else -> sb.append(ch)
            }
        }
        if (sb.isNotBlank()) rows.add(sb.toString())
        return rows
    }

    private fun escapeCsv(value: String): String {
        var safe = value
        // Neutralize spreadsheet formula injection (=, +, -, @, tab/CR at cell start)
        if (safe.isNotEmpty() && safe.first() in setOf('=', '+', '-', '@', '\t', '\r')) {
            safe = "'$safe"
        }
        return if (safe.contains(",") || safe.contains("\"") || safe.contains("\n")) {
            "\"" + safe.replace("\"", "\"\"") + "\""
        } else {
            safe
        }
    }

    private fun parseCsvLine(line: String): List<String> {
        val tokens = mutableListOf<String>()
        val sb = StringBuilder()
        var inQuotes = false
        var i = 0
        val len = line.length

        while (i < len) {
            val ch = line[i]
            if (ch == '"') {
                if (inQuotes && i + 1 < len && line[i + 1] == '"') {
                    sb.append('"')
                    i++
                } else {
                    inQuotes = !inQuotes
                }
            } else if (ch == ',' && !inQuotes) {
                tokens.add(sb.toString().trim())
                sb.clear()
            } else {
                sb.append(ch)
            }
            i++
        }
        tokens.add(sb.toString().trim())
        return tokens
    }
}
