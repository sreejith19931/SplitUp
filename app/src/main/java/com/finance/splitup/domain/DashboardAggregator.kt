package com.finance.splitup.domain

import com.finance.splitup.data.Currencies
import com.finance.splitup.data.DateUtils
import com.finance.splitup.data.Expense
import com.finance.splitup.data.ExpenseCategories
import com.finance.splitup.data.Group
import com.finance.splitup.data.db.IncomeEntity
import com.finance.splitup.data.db.InvestmentEntity
import com.finance.splitup.data.db.RecurringExpenseEntity
import com.finance.splitup.ui.state.CategorySpend
import com.finance.splitup.ui.state.DashboardUiData

/**
 * Pure aggregation of everything the dashboard shows, extracted from
 * FinanceViewModel's 7-flow combine so the money math is unit-testable.
 * Takes plain snapshots in, produces [DashboardUiData] out; no Android or
 * Firebase dependencies.
 */
class DashboardAggregator(
    private val metricsUseCase: CalculateGroupMetricsUseCase = CalculateGroupMetricsUseCase()
) {

    fun aggregate(
        allExpenses: List<Expense>,
        groups: List<Group>,
        budgets: Map<String, Double>,
        incomes: List<IncomeEntity>,
        recurring: List<RecurringExpenseEntity>,
        investments: List<InvestmentEntity>,
        range: String,
        selfName: String,
        selfEmail: String,
        targetCurrency: String
    ): DashboardUiData {
        val filteredExp = allExpenses.filter { DateUtils.matchesDateRange(it.date, it.updatedAt, range) }
        val filteredInc = incomes.filter { DateUtils.matchesDateRange(it.date, it.updatedAt, range) }
        val filteredInv = investments.filter { DateUtils.matchesDateRange(it.date, it.updatedAt, range) }

        val spent = filteredExp
            .filter { it.category != ExpenseCategories.INCOME }
            .sumOf { Currencies.convert(it.amount, it.currency, targetCurrency) }

        val expenseIncomes = filteredExp
            .filter { it.category == ExpenseCategories.INCOME }
            .sumOf { Currencies.convert(it.amount, it.currency, targetCurrency) }

        val registeredIncomes = filteredInc
            .sumOf { Currencies.convert(it.amount, it.currency, targetCurrency) }

        val registeredInvestments = filteredInv
            .sumOf { Currencies.convert(it.amount, it.currency, targetCurrency) }

        val income = registeredIncomes + expenseIncomes
        val cashFlow = income - spent

        var owedToUser = 0.0
        var userOwes = 0.0
        for (g in groups) {
            val bal = metricsUseCase.calculateUserNetBalance(g, selfName, targetCurrency, selfEmail)
            if (bal > 0.01) {
                owedToUser += bal
            } else if (bal < -0.01) {
                userOwes += -bal
            }
        }

        val nonIncomeExp = filteredExp.filter { it.category != ExpenseCategories.INCOME }
        val categoryTotals = nonIncomeExp.groupBy { it.category }.mapValues { entry ->
            entry.value.sumOf { Currencies.convert(it.amount, it.currency, targetCurrency) }
        }
        val categoryBreakdown = categoryTotals.map { (cat, amt) ->
            CategorySpend(
                category = cat,
                amount = amt,
                percentage = if (spent > 0.0) (amt / spent) * 100.0 else 0.0
            )
        }.sortedByDescending { it.amount }

        val subsCount = recurring.count { !it.isIncome && it.category != ExpenseCategories.INCOME }

        val exceededCount = budgets.count { (cat, limit) ->
            val catSpent = allExpenses
                .filter {
                    it.category == cat && DateUtils.matchesDateRange(it.date, it.updatedAt, range)
                }
                .sumOf { Currencies.convert(it.amount, it.currency, targetCurrency) }
            limit > 0.0 && catSpent >= limit
        }

        return DashboardUiData(
            selectedDateRange = range,
            totalSpent = spent,
            totalIncome = income,
            totalInvestments = registeredInvestments,
            netCashFlow = cashFlow,
            netGroupOwed = owedToUser,
            netGroupOwes = userOwes,
            totalGroupBalance = owedToUser - userOwes,
            categoryBreakdown = categoryBreakdown,
            activeSubscriptionsCount = subsCount,
            exceededBudgetsCount = exceededCount,
            defaultCurrency = targetCurrency,
            filteredExpenses = filteredExp,
            groups = groups,
            isLoading = false
        )
    }
}
