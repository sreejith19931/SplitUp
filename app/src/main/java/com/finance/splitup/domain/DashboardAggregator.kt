package com.finance.splitup.domain

import com.finance.splitup.data.Currencies
import com.finance.splitup.data.DateUtils
import com.finance.splitup.data.FxRate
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

        val spent = MoneyMath.sumRounded(
            filteredExp
                .filter { it.category != ExpenseCategories.INCOME }
                .map { FxRate.convertExpense(it, targetCurrency) }
        )

        val expenseIncomes = MoneyMath.sumRounded(
            filteredExp
                .filter { it.category == ExpenseCategories.INCOME }
                .map { FxRate.convertExpense(it, targetCurrency) }
        )

        val registeredIncomes = MoneyMath.sumRounded(
            filteredInc.map { Currencies.convert(it.amount, it.currency, targetCurrency) }
        )

        // A SELL reduces the invested total; BUY and DIVIDEND_RETURN add to it.
        val registeredInvestments = MoneyMath.sumRounded(
            filteredInv.map { inv ->
                val converted = Currencies.convert(inv.amount, inv.currency, targetCurrency)
                if (inv.transactionType.equals("SELL", ignoreCase = true)) -converted else converted
            }
        )

        val income = registeredIncomes + expenseIncomes
        val cashFlow = income - spent

        // The Financial Health card stays hidden until the user has at least
        // one real (non-zero) income or expense entry.
        val hasRealTransactions = allExpenses.any { it.amount != 0.0 } || incomes.any { it.amount != 0.0 }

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
            MoneyMath.sumRounded(entry.value.map { FxRate.convertExpense(it, targetCurrency) })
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
            val catSpent = MoneyMath.sumRounded(
                allExpenses
                    .filter {
                        it.category == cat && DateUtils.matchesDateRange(it.date, it.updatedAt, range)
                    }
                    .map { FxRate.convertExpense(it, targetCurrency) }
            )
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
            isLoading = false,
            hasRealTransactions = hasRealTransactions
        )
    }
}
