package com.finance.splitup.domain

import com.finance.splitup.data.Currencies
import com.finance.splitup.data.ExpenseCategories
import com.finance.splitup.data.FxRate
import com.finance.splitup.data.Group
import kotlin.math.abs

class CalculateGroupMetricsUseCase {

    private val settlementsUseCase = CalculateGroupSettlementsUseCase()

    fun calculateTotalGroupSpent(group: Group, targetCurrency: String = Currencies.EUR): Double {
        val groupCurrency = group.expenses.firstOrNull()?.currency ?: targetCurrency
        val total = group.expenses
            .filter { it.category != ExpenseCategories.SETTLEMENT && !it.title.contains("Settlement", ignoreCase = true) }
            .sumOf {
                val amt = FxRate.convert(it.amount, it.currency, groupCurrency, it.fxRateToEur)
                if (it.category == ExpenseCategories.INCOME || it.amount < 0) -abs(amt) else abs(amt)
            }
        // The headline must equal the sum of the rows the user can add up.
        return MoneyMath.round2(total)
    }

    fun calculateUserNetBalance(
        group: Group,
        currentUserName: String = "You",
        targetCurrency: String = Currencies.EUR,
        currentUserEmail: String = ""
    ): Double {
        val balances = settlementsUseCase.calculateNetBalances(group, targetCurrency, currentUserName, currentUserEmail)
        // Same single resolution as the balance calculator: name first, then the
        // name-paired email. Never an index into memberEmails.
        val canonicalSelf = settlementsUseCase.canonicalSelfName(group, currentUserName, currentUserEmail)
        return balances[canonicalSelf] ?: balances["You"] ?: 0.0
    }
}
