package com.finance.splitup.ui.screens

import com.finance.splitup.data.Currencies
import com.finance.splitup.data.Expense
import com.finance.splitup.data.ExpenseCategories
import com.finance.splitup.data.FxRate
import com.finance.splitup.data.db.InvestmentEntity
import com.finance.splitup.data.db.RecurringExpenseEntity
import com.finance.splitup.domain.MoneyMath
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

/** One result for the receipt "total matches" check, shared by the card and the Proceed button. */
data class ReceiptTotalStatus(
    val expectedTotal: Double,
    val diff: Double,
    val isMatched: Boolean
)

/**
 * Items are the source of truth when OCR read them; otherwise the stated NETTO
 * is used. A blank or zero total never counts as a match (it used to let a
 * 0.00 receipt proceed). Money is compared in integer cents.
 */
fun receiptTotalStatus(
    total: Double,
    netto: Double,
    tax: Double,
    tip: Double,
    itemsSum: Double
): ReceiptTotalStatus {
    val totalMinor = MoneyMath.toMinorUnits(total)
    val baseMinor = if (itemsSum > 0.0) MoneyMath.toMinorUnits(itemsSum) else MoneyMath.toMinorUnits(netto)
    val expectedMinor = baseMinor + MoneyMath.toMinorUnits(tax) + MoneyMath.toMinorUnits(tip)
    val diffMinor = kotlin.math.abs(totalMinor - expectedMinor)
    return ReceiptTotalStatus(
        expectedTotal = MoneyMath.fromMinorUnits(expectedMinor),
        diff = MoneyMath.fromMinorUnits(diffMinor),
        isMatched = totalMinor > 0L && expectedMinor > 0L && diffMinor <= 1L
    )
}

/** Stable dismissed-alert keys shared by Dashboard and Notifications. */
fun groupBalanceAlertKey(groupId: String, balance: Double): String =
    "group_bal_${groupId}_${MoneyMath.toMinorUnits(balance)}"

fun recurringAlertKey(id: String, nextDueDate: String): String =
    "recurring_${id}_${nextDueDate.trim()}"

fun budgetAlertKey(category: String, limit: Double, spent: Double): String =
    "budget_${category}_${MoneyMath.toMinorUnits(limit)}_${MoneyMath.toMinorUnits(spent)}"

/** Converts personal expenses with their frozen rate and sums them in integer cents. */
fun sumConvertedExpenses(expenses: List<Expense>, targetCurrency: String): Double =
    MoneyMath.fromMinorUnits(
        expenses.sumOf { MoneyMath.toMinorUnits(FxRate.convertExpense(it, targetCurrency)) }
    )

/** Converts simple (amount, currency) rows into minor units before summing. */
fun sumConvertedAmounts(amounts: List<Pair<Double, String>>, targetCurrency: String): Double =
    MoneyMath.fromMinorUnits(
        amounts.sumOf { (amount, currency) ->
            MoneyMath.toMinorUnits(Currencies.convert(amount, currency, targetCurrency))
        }
    )

/** A sale removes value from the portfolio; a buy or dividend adds it. */
fun investmentSignedAmount(investment: InvestmentEntity): Double =
    if (investment.transactionType.equals("SELL", ignoreCase = true)) -investment.amount else investment.amount

fun sumInvestments(investments: List<InvestmentEntity>, targetCurrency: String): Double =
    MoneyMath.fromMinorUnits(
        investments.sumOf { inv ->
            MoneyMath.toMinorUnits(Currencies.convert(investmentSignedAmount(inv), inv.currency, targetCurrency))
        }
    )

/** Monthly commitment with FX conversion and BigDecimal scaling. */
fun monthlyCommitment(items: List<RecurringExpenseEntity>, targetCurrency: String): Double {
    var totalMinor = 0L
    for (item in items) {
        if (item.isIncome || item.category == ExpenseCategories.INCOME) continue
        val convertedMinor = MoneyMath.toMinorUnits(
            Currencies.convert(item.amount, item.currency, targetCurrency)
        )
        val monthlyMinor = when (item.frequency.lowercase(Locale.ROOT)) {
            "yearly", "annually" ->
                BigDecimal.valueOf(convertedMinor).divide(BigDecimal(12), 0, RoundingMode.HALF_UP).toLong()
            "weekly" ->
                BigDecimal.valueOf(convertedMinor).multiply(BigDecimal("4.33"))
                    .setScale(0, RoundingMode.HALF_UP).toLong()
            else -> convertedMinor
        }
        totalMinor += monthlyMinor
    }
    return MoneyMath.fromMinorUnits(totalMinor)
}

/** Null when the typed budget limit is blank, zero, negative or not a finite number. */
fun parseBudgetLimit(input: String): Double? {
    val value = input.parseAmount()
    return if (value.isFinite() && value > 0.0) value else null
}

/** Downsample factor for a bitmap with the given decoded dimensions. */
fun calculateInSampleSizeFor(width: Int, height: Int, reqWidth: Int, reqHeight: Int): Int {
    var inSampleSize = 1
    if (width > 0 && height > 0 && (height > reqHeight || width > reqWidth)) {
        val halfHeight = height / 2
        val halfWidth = width / 2
        while (halfHeight / inSampleSize >= reqHeight && halfWidth / inSampleSize >= reqWidth) {
            inSampleSize *= 2
        }
    }
    return inSampleSize
}
