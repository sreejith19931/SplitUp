package com.finance.splitup.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.TypeConverter
import com.finance.splitup.data.Currencies
import com.finance.splitup.data.Expense
import com.finance.splitup.data.ExpenseCategories
import com.finance.splitup.data.Group
import com.finance.splitup.data.GroupExpense
import com.finance.splitup.data.GroupMember
import com.finance.splitup.data.ReceiptLineItem
import kotlinx.serialization.Serializable
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory

class Converters {
    private val moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
    private val stringListType = Types.newParameterizedType(List::class.java, String::class.java)
    private val stringListAdapter = moshi.adapter<List<String>>(stringListType)

    private val expenseListType = Types.newParameterizedType(List::class.java, GroupExpense::class.java)
    private val expenseListAdapter = moshi.adapter<List<GroupExpense>>(expenseListType)

    private val mapType = Types.newParameterizedType(Map::class.java, String::class.java, Double::class.javaObjectType)
    private val mapAdapter = moshi.adapter<Map<String, Double>>(mapType)

    private val lineItemListType = Types.newParameterizedType(List::class.java, ReceiptLineItem::class.java)
    private val lineItemListAdapter = moshi.adapter<List<ReceiptLineItem>>(lineItemListType)

    @TypeConverter
    fun fromReceiptLineItemList(value: List<ReceiptLineItem>): String {
        return try {
            lineItemListAdapter.toJson(value) ?: "[]"
        } catch (_: Exception) {
            "[]"
        }
    }

    @TypeConverter
    fun toReceiptLineItemList(value: String): List<ReceiptLineItem> {
        if (value.isBlank()) return emptyList()
        return try {
            lineItemListAdapter.fromJson(value) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    private val memberListType = Types.newParameterizedType(List::class.java, GroupMember::class.java)
    private val memberListAdapter = moshi.adapter<List<GroupMember>>(memberListType)

    @TypeConverter
    fun fromGroupMemberList(value: List<GroupMember>): String {
        return try {
            memberListAdapter.toJson(value) ?: "[]"
        } catch (_: Exception) {
            "[]"
        }
    }

    @TypeConverter
    fun toGroupMemberList(value: String): List<GroupMember> {
        if (value.isBlank()) return emptyList()
        return try {
            memberListAdapter.fromJson(value) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    @TypeConverter
    fun fromStringList(value: List<String>): String {
        return try {
            stringListAdapter.toJson(value) ?: "[]"
        } catch (_: Exception) {
            "[]"
        }
    }

    @TypeConverter
    fun toStringList(value: String): List<String> {
        if (value.isBlank()) return emptyList()
        return try {
            stringListAdapter.fromJson(value) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    @TypeConverter
    fun fromGroupExpenseList(value: List<GroupExpense>): String {
        return try {
            expenseListAdapter.toJson(value) ?: "[]"
        } catch (_: Exception) {
            "[]"
        }
    }

    @TypeConverter
    fun toGroupExpenseList(value: String): List<GroupExpense> {
        if (value.isBlank()) return emptyList()
        return try {
            expenseListAdapter.fromJson(value) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    @TypeConverter
    fun fromStringDoubleMap(value: Map<String, Double>): String {
        return try {
            mapAdapter.toJson(value) ?: "{}"
        } catch (_: Exception) {
            "{}"
        }
    }

    @TypeConverter
    fun toStringDoubleMap(value: String): Map<String, Double> {
        if (value.isBlank()) return emptyMap()
        return try {
            mapAdapter.fromJson(value) ?: emptyMap()
        } catch (_: Exception) {
            emptyMap()
        }
    }
}

@Entity(tableName = "expenses")
data class ExpenseEntity(
    @PrimaryKey
    val id: String = java.util.UUID.randomUUID().toString(),
    val title: String = "",
    val amount: Double = 0.0,
    val category: String = "",
    val date: String = "",
    val description: String = "",
    val paidBy: String = "",
    val currency: String = Currencies.EUR,
    val paymentMethod: String = "Cash",
    val receiptImagePath: String? = null,
    val receiptUrl: String? = null,
    val lineItems: List<ReceiptLineItem> = emptyList(),
    // The rate of the day this row was entered (0 = an old row: live rate).
    val fxRateToEur: Double = 0.0,
    val fxRateDate: Long = 0L,
    val updatedAt: Long = System.currentTimeMillis(),
    val isDirty: Boolean = true
) {
    fun toDomain() = Expense(
        id = id, title = title, amount = amount, category = category, date = date,
        description = description, paidBy = paidBy, currency = currency,
        paymentMethod = paymentMethod, receiptImagePath = receiptImagePath,
        receiptUrl = receiptUrl, lineItems = lineItems,
        fxRateToEur = fxRateToEur, fxRateDate = fxRateDate, updatedAt = updatedAt
    )
    companion object {
        fun fromDomain(expense: Expense, isDirty: Boolean = true) = ExpenseEntity(
            id = expense.id, title = expense.title, amount = expense.amount,
            category = expense.category, date = expense.date, description = expense.description,
            paidBy = expense.paidBy, currency = expense.currency,
            paymentMethod = expense.paymentMethod, receiptImagePath = expense.receiptImagePath,
            receiptUrl = expense.receiptUrl, lineItems = expense.lineItems,
            fxRateToEur = expense.fxRateToEur, fxRateDate = expense.fxRateDate,
            updatedAt = expense.updatedAt, isDirty = isDirty
        )
    }
}

@Entity(tableName = "user_groups")
data class GroupEntity(
    @PrimaryKey
    val id: String = java.util.UUID.randomUUID().toString(),
    val name: String = "",
    val type: String = "",
    val members: List<String> = emptyList(),
    val pendingMembers: List<String> = emptyList(),
    val memberUids: List<String> = emptyList(),
    val memberEmails: List<String> = emptyList(),
    // Members keyed by account id. Empty on groups saved by older builds.
    val memberAccounts: List<GroupMember> = emptyList(),
    val expenses: List<GroupExpense> = emptyList(),
    val createdBy: String = "",
    // Gap #12/#13: the owner's account email, so ownership never depends on a
    // display name. Empty on groups saved by older builds.
    val ownerEmail: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    val emoji: String = "✈️",
    val colorHex: String = "#3B82F6",
    val isArchived: Boolean = false,
    val requireApproval: Boolean = true,
    val deletedExpenseIds: List<String> = emptyList(),
    // Names and addresses of members a device removed. Without a column the
    // list was lost on every save, so the push merge pulled the removed invite
    // straight back (two-phone QA, 11 Dec).
    val removedMemberKeys: List<String> = emptyList(),
    val isDirty: Boolean = true
) {
    fun toDomain() = Group(
        id = id, name = name, type = type, members = members, pendingMembers = pendingMembers,
        memberUids = memberUids, memberEmails = memberEmails, memberAccounts = memberAccounts, expenses = expenses,
        createdBy = createdBy, ownerEmail = ownerEmail, updatedAt = updatedAt, emoji = emoji,
        colorHex = colorHex, isArchived = isArchived, requireApproval = requireApproval,
        deletedExpenseIds = deletedExpenseIds, removedMemberKeys = removedMemberKeys
    )
    companion object {
        fun fromDomain(group: Group, isDirty: Boolean = true) = GroupEntity(
            id = group.id, name = group.name, type = group.type, members = group.members,
            pendingMembers = group.pendingMembers, memberUids = group.memberUids,
            memberEmails = group.memberEmails, memberAccounts = group.memberAccounts, expenses = group.expenses,
            createdBy = group.createdBy, ownerEmail = group.ownerEmail, updatedAt = group.updatedAt,
            emoji = group.emoji, colorHex = group.colorHex, isArchived = group.isArchived,
            requireApproval = group.requireApproval, deletedExpenseIds = group.deletedExpenseIds,
            removedMemberKeys = group.removedMemberKeys,
            isDirty = isDirty
        )
    }
}

@Entity(tableName = "budgets")
data class BudgetEntity(
    @PrimaryKey
    val category: String = "",
    val limit: Double = 0.0,
    val updatedAt: Long = System.currentTimeMillis(),
    val isDirty: Boolean = true
)

@Entity(tableName = "user_profiles")
data class UserProfileEntity(
    @PrimaryKey
    val id: String = "current_user",
    val upiVpa: String = "",
    val paypalHandle: String = "",
    val venmoHandle: String = "",
    val revolutHandle: String = ""
)

@Serializable
@Entity(tableName = "activity_logs")
data class ActivityLogEntity(
    @PrimaryKey
    val id: String = java.util.UUID.randomUUID().toString(),
    val groupId: String = "",
    val timestamp: Long = System.currentTimeMillis(),
    val actorName: String = "",
    val actionType: String = "",
    val description: String = "",
    val referenceId: String = "",
    val payloadJson: String = "",
    val isUndone: Boolean = false
)

@Serializable
@Entity(tableName = "group_approval_requests")
data class GroupApprovalRequestEntity(
    @PrimaryKey
    val id: String = java.util.UUID.randomUUID().toString(),
    val groupId: String = "",
    val groupName: String = "",
    val targetId: String = "",
    val requestType: String = "",
    val requestedBy: String = "",
    val requestedByEmail: String = "",
    val ownerName: String = "",
    val ownerEmail: String = "",
    val payloadJson: String = "",
    val status: String = "PENDING",
    val timestamp: Long = System.currentTimeMillis()
)

@Serializable
@Entity(tableName = "recurring_expenses")
data class RecurringExpenseEntity(
    @PrimaryKey
    val id: String = java.util.UUID.randomUUID().toString(),
    val title: String = "",
    val amount: Double = 0.0,
    val category: String = "",
    val frequency: String = "Monthly",
    val nextDueDate: String = "",
    val currency: String = Currencies.EUR,
    val autoAdd: Boolean = true,
    val isIncome: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
    val isDirty: Boolean = true
)

@Serializable
@Entity(tableName = "incomes")
data class IncomeEntity(
    @PrimaryKey
    val id: String = java.util.UUID.randomUUID().toString(),
    val title: String = "",
    val amount: Double = 0.0,
    val source: String = "Salary",
    val date: String = "Today",
    val currency: String = Currencies.EUR,
    val updatedAt: Long = System.currentTimeMillis(),
    val isDirty: Boolean = true
)

@Serializable
@Entity(tableName = "investments")
data class InvestmentEntity(
    @PrimaryKey
    val id: String = java.util.UUID.randomUUID().toString(),
    val title: String = "",
    val amount: Double = 0.0,
    val category: String = "Stocks & Equities",
    val date: String = "Today",
    val description: String = "",
    val brokerOrPlatform: String = "",
    val transactionType: String = "BUY",
    val currency: String = Currencies.EUR,
    val updatedAt: Long = System.currentTimeMillis(),
    val isDirty: Boolean = true
)
