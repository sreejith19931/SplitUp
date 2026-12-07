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

    fun exportGroupToCsv(context: Context, group: Group): File {
        val fileName = "SplitUp_${group.name.replace("\\s+".toRegex(), "_")}_Expenses_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.csv"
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

        val parsedExpenses = mutableListOf<Expense>()
        for (i in 1 until rows.size) {
            val tokens = parseCsvLine(rows[i])
            if (tokens.size >= 3) {
                val title = if (tokens[1].isNotBlank()) tokens[1] else tokens[0]
                val amountStr = tokens[2]
                // Handles both "1,234.56" (EN) and "1.234,56" (DE) conventions
                val amount = PaymentNotificationListenerService.parseMonetaryAmount(amountStr.trim())
                // A non-blank amount column that fails to parse is a broken row,
                // not a €0.00 transaction — skip it.
                val parsedAmount = amount ?: 0.0
                val skipBrokenAmount = amount == null && tokens[2].isNotBlank()
                val rawCategory = if (tokens.size > 3 && tokens[3].isNotBlank()) tokens[3] else ExpenseCategories.OTHER
                // Negative amounts and explicit Income rows are income, not a
                // €0.00 expense — normalize to the app's income convention.
                val isIncomeRow = rawCategory.equals(ExpenseCategories.INCOME, ignoreCase = true) || parsedAmount < 0
                val category = if (isIncomeRow) ExpenseCategories.INCOME else rawCategory
                val adjustedAmount = if (isIncomeRow) kotlin.math.abs(parsedAmount) else parsedAmount
                // Normalize into the app-canonical date so range filters
                // ("This Month" etc.) classify the expense correctly.
                val date = if (tokens.size > 4 && tokens[4].isNotBlank()) {
                    DateUtils.normalizeExpenseDate(tokens[4])
                } else "Today"
                val paidBy = if (tokens.size > 5 && tokens[5].isNotBlank()) tokens[5] else "You"
                val currency = if (tokens.size > 6 && tokens[6].isNotBlank()) tokens[6] else Currencies.EUR
                val paymentMethod = if (tokens.size > 7 && tokens[7].isNotBlank()) tokens[7] else "Cash"
                val desc = if (tokens.size > 8) tokens[8] else ""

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
