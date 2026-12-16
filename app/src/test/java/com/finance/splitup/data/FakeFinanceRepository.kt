package com.finance.splitup.data

import com.finance.splitup.data.db.ActivityLogEntity
import com.finance.splitup.data.db.BudgetEntity
import com.finance.splitup.data.db.GroupApprovalRequestEntity
import com.finance.splitup.data.db.IncomeEntity
import com.finance.splitup.data.db.InvestmentEntity
import com.finance.splitup.data.db.RecurringExpenseEntity
import com.finance.splitup.data.repository.FinanceRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * In-memory repository for unit tests. Restore and delete paths need to check
 * what was written without a Room database or a device.
 */
class FakeFinanceRepository : FinanceRepository {

    val expenses = linkedMapOf<String, Expense>()
    val groups = linkedMapOf<String, Group>()
    val budgets = linkedMapOf<String, Double>()
    val budgetUpdatedAt = linkedMapOf<String, Long>()
    val activityLogs = mutableListOf<ActivityLogEntity>()
    val approvals = mutableListOf<GroupApprovalRequestEntity>()
    val incomes = linkedMapOf<String, IncomeEntity>()
    val investments = linkedMapOf<String, InvestmentEntity>()
    val recurring = linkedMapOf<String, RecurringExpenseEntity>()

    /** Ids written through the CLEAN variants (never pushed to the cloud). */
    val cleanExpenseIds = mutableListOf<String>()
    val dirtyExpenseIds = mutableListOf<String>()

    override fun getAllExpenses(): Flow<List<Expense>> = flowOf(expenses.values.toList())
    override suspend fun getExpenseCount(): Int = expenses.size
    override suspend fun getExpenseById(id: String): Expense? = expenses[id]
    override suspend fun insertExpense(expense: Expense) {
        dirtyExpenseIds += expense.id
        expenses[expense.id] = expense.copy(updatedAt = expense.updatedAt.takeIf { it > 0L } ?: System.currentTimeMillis())
    }
    override suspend fun insertExpenseClean(expense: Expense) {
        cleanExpenseIds += expense.id
        expenses[expense.id] = expense
    }
    override suspend fun deleteExpense(id: String) {
        expenses.remove(id)
    }

    override fun getAllGroups(): Flow<List<Group>> = flowOf(groups.values.toList())
    override suspend fun getGroupById(id: String): Group? = groups[id]
    override suspend fun getGroupCount(): Int = groups.size
    override suspend fun insertGroup(group: Group) {
        groups[group.id] = group
    }
    override suspend fun insertGroupClean(group: Group) {
        groups[group.id] = group
    }
    override suspend fun deleteGroup(id: String) {
        groups.remove(id)
    }

    override fun getAllBudgets(): Flow<Map<String, Double>> = flowOf(budgets.toMap())
    override suspend fun getBudgetCount(): Int = budgets.size
    override suspend fun upsertBudget(category: String, limit: Double) {
        budgets[category] = limit
    }
    override suspend fun upsertBudgetClean(category: String, limit: Double, updatedAt: Long) {
        budgets[category] = limit
        budgetUpdatedAt[category] = updatedAt
    }
    override suspend fun getBudgetUpdatedAt(category: String): Long = budgetUpdatedAt[category] ?: 0L

    override fun getUserProfile(): Flow<com.finance.splitup.data.db.UserProfileEntity?> = flowOf(null)
    override suspend fun upsertUserProfile(profile: com.finance.splitup.data.db.UserProfileEntity) = Unit

    override fun getActivityLogsForGroup(groupId: String): Flow<List<ActivityLogEntity>> = flowOf(activityLogs.filter { it.groupId == groupId })
    override fun getAllActivityLogs(): Flow<List<ActivityLogEntity>> = flowOf(activityLogs.toList())
    override suspend fun insertActivityLog(log: ActivityLogEntity) { activityLogs += log }
    override suspend fun markActivityLogUndone(id: String) {
        val index = activityLogs.indexOfFirst { it.id == id }
        if (index >= 0) activityLogs[index] = activityLogs[index].copy(isUndone = true)
    }

    override fun getPendingApprovalRequestsForOwner(ownerEmail: String): Flow<List<GroupApprovalRequestEntity>> =
        flowOf(approvals.filter { it.status == "PENDING" && ApprovalOwnerFilter.matches(it.ownerEmail, ownerEmail) })
    override fun getPendingApprovalRequestsForGroup(groupId: String): Flow<List<GroupApprovalRequestEntity>> =
        flowOf(approvals.filter { it.groupId == groupId })
    override suspend fun getApprovalRequestById(id: String): GroupApprovalRequestEntity? = approvals.find { it.id == id }
    override suspend fun upsertApprovalRequest(request: GroupApprovalRequestEntity) {
        approvals.removeAll { it.id == request.id }
        approvals += request
    }
    override suspend fun updateApprovalRequestStatus(id: String, status: String) {
        val index = approvals.indexOfFirst { it.id == id }
        if (index >= 0) approvals[index] = approvals[index].copy(status = status)
    }
    override suspend fun getAllApprovalRequests(): List<GroupApprovalRequestEntity> = approvals.toList()
    override suspend fun deleteApprovalRequest(id: String) { approvals.removeAll { it.id == id } }

    override fun getAllIncomes(): Flow<List<IncomeEntity>> = flowOf(incomes.values.toList())
    override suspend fun getIncomeCount(): Int = incomes.size
    override suspend fun getIncomeById(id: String): IncomeEntity? = incomes[id]
    override suspend fun insertIncome(income: IncomeEntity) {
        incomes[income.id] = income.copy(updatedAt = System.currentTimeMillis())
    }
    override suspend fun insertIncomeClean(income: IncomeEntity) {
        incomes[income.id] = income
    }
    override suspend fun deleteIncome(id: String) {
        incomes.remove(id)
    }

    override fun getAllInvestments(): Flow<List<InvestmentEntity>> = flowOf(investments.values.toList())
    override suspend fun getInvestmentCount(): Int = investments.size
    override suspend fun getInvestmentById(id: String): InvestmentEntity? = investments[id]
    override suspend fun insertInvestment(investment: InvestmentEntity) {
        investments[investment.id] = investment.copy(updatedAt = System.currentTimeMillis())
    }
    override suspend fun insertInvestmentClean(investment: InvestmentEntity) {
        investments[investment.id] = investment
    }
    override suspend fun deleteInvestment(id: String) {
        investments.remove(id)
    }

    override fun getAllRecurringExpenses(): Flow<List<RecurringExpenseEntity>> = flowOf(recurring.values.toList())
    override suspend fun getRecurringExpenseById(id: String): RecurringExpenseEntity? = recurring[id]
    override suspend fun upsertRecurringExpense(recurring: RecurringExpenseEntity) {
        this.recurring[recurring.id] = recurring.copy(updatedAt = System.currentTimeMillis())
    }
    override suspend fun upsertRecurringExpenseClean(recurring: RecurringExpenseEntity) {
        this.recurring[recurring.id] = recurring
    }
    override suspend fun deleteRecurringExpense(id: String) {
        recurring.remove(id)
    }

    override suspend fun getDirtyExpenses(): List<com.finance.splitup.data.db.ExpenseEntity> = emptyList()
    override suspend fun markExpensesClean(ids: List<String>) = Unit
    override suspend fun getDirtyGroups(): List<com.finance.splitup.data.db.GroupEntity> = emptyList()
    override suspend fun markGroupsClean(ids: List<String>) = Unit
    override suspend fun getDirtyIncomes(): List<IncomeEntity> = emptyList()
    override suspend fun markIncomesClean(ids: List<String>) = Unit
    override suspend fun getDirtyInvestments(): List<InvestmentEntity> = emptyList()
    override suspend fun markInvestmentsClean(ids: List<String>) = Unit
    override suspend fun getDirtyRecurringExpenses(): List<RecurringExpenseEntity> = emptyList()
    override suspend fun markRecurringExpensesClean(ids: List<String>) = Unit
    override suspend fun getDirtyBudgets(): List<BudgetEntity> = emptyList()
    override suspend fun markBudgetsClean(categories: List<String>) = Unit

    override suspend fun hasUnsyncedChanges(): Boolean = false
    override suspend fun clearAllLocalData() {
        expenses.clear()
        groups.clear()
        budgets.clear()
        incomes.clear()
        investments.clear()
        recurring.clear()
    }
}
