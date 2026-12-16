package com.finance.splitup.data.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface FinanceDao {
    @Query("SELECT * FROM expenses ORDER BY ROWID DESC")
    fun getAllExpenses(): Flow<List<ExpenseEntity>>

    @Query("SELECT COUNT(*) FROM expenses")
    suspend fun getExpenseCount(): Int

    @Upsert
    suspend fun insertExpense(expense: ExpenseEntity)

    @Query("SELECT * FROM expenses WHERE id = :id LIMIT 1")
    suspend fun getExpenseById(id: String): ExpenseEntity?

    @Query("DELETE FROM expenses WHERE id = :id")
    suspend fun deleteExpense(id: String)

    @Query("SELECT * FROM user_groups")
    fun getAllGroups(): Flow<List<GroupEntity>>

    @Query("SELECT * FROM user_groups WHERE id = :id LIMIT 1")
    suspend fun getGroupById(id: String): GroupEntity?

    @Query("SELECT COUNT(*) FROM user_groups")
    suspend fun getGroupCount(): Int

    @Upsert
    suspend fun insertGroup(group: GroupEntity)

    @Query("DELETE FROM user_groups WHERE id = :id")
    suspend fun deleteGroup(id: String)

    @Query("SELECT * FROM budgets")
    fun getAllBudgets(): Flow<List<BudgetEntity>>

    @Query("SELECT COUNT(*) FROM budgets")
    suspend fun getBudgetCount(): Int

    @Upsert
    suspend fun upsertBudget(budget: BudgetEntity)

    @Query("SELECT * FROM user_profiles WHERE id = 'current_user'")
    fun getUserProfile(): Flow<UserProfileEntity?>

    @Upsert
    suspend fun upsertUserProfile(profile: UserProfileEntity)

    @Query("SELECT * FROM activity_logs WHERE groupId = :groupId ORDER BY timestamp DESC")
    fun getActivityLogsForGroup(groupId: String): Flow<List<ActivityLogEntity>>

    @Upsert
    suspend fun insertActivityLog(log: ActivityLogEntity)

    @Query("SELECT * FROM recurring_expenses")
    fun getAllRecurringExpenses(): Flow<List<RecurringExpenseEntity>>

    @Upsert
    suspend fun upsertRecurringExpense(recurring: RecurringExpenseEntity)

    @Query("SELECT * FROM recurring_expenses WHERE id = :id LIMIT 1")
    suspend fun getRecurringExpenseById(id: String): RecurringExpenseEntity?

    @Query("DELETE FROM recurring_expenses WHERE id = :id")
    suspend fun deleteRecurringExpense(id: String)

    @Query("SELECT * FROM incomes")
    fun getAllIncomes(): Flow<List<IncomeEntity>>

    @Query("SELECT COUNT(*) FROM incomes")
    suspend fun getIncomeCount(): Int

    @Upsert
    suspend fun insertIncome(income: IncomeEntity)

    @Query("SELECT * FROM incomes WHERE id = :id LIMIT 1")
    suspend fun getIncomeById(id: String): IncomeEntity?

    @Query("DELETE FROM incomes WHERE id = :id")
    suspend fun deleteIncome(id: String)

    @Query("SELECT * FROM investments")
    fun getAllInvestments(): Flow<List<InvestmentEntity>>

    @Query("SELECT COUNT(*) FROM investments")
    suspend fun getInvestmentCount(): Int

    @Upsert
    suspend fun insertInvestment(investment: InvestmentEntity)

    @Query("SELECT * FROM investments WHERE id = :id LIMIT 1")
    suspend fun getInvestmentById(id: String): InvestmentEntity?

    @Query("DELETE FROM investments WHERE id = :id")
    suspend fun deleteInvestment(id: String)

    // Dirty state queries for Delta Sync
    @Query("SELECT * FROM expenses WHERE isDirty = 1")
    suspend fun getDirtyExpenses(): List<ExpenseEntity>

    @Query("UPDATE expenses SET isDirty = 0 WHERE id IN (:ids)")
    suspend fun markExpensesClean(ids: List<String>)

    @Query("SELECT * FROM user_groups WHERE isDirty = 1")
    suspend fun getDirtyGroups(): List<GroupEntity>

    @Query("UPDATE user_groups SET isDirty = 0 WHERE id IN (:ids)")
    suspend fun markGroupsClean(ids: List<String>)

    @Query("SELECT * FROM incomes WHERE isDirty = 1")
    suspend fun getDirtyIncomes(): List<IncomeEntity>

    @Query("UPDATE incomes SET isDirty = 0 WHERE id IN (:ids)")
    suspend fun markIncomesClean(ids: List<String>)

    @Query("SELECT * FROM investments WHERE isDirty = 1")
    suspend fun getDirtyInvestments(): List<InvestmentEntity>

    @Query("UPDATE investments SET isDirty = 0 WHERE id IN (:ids)")
    suspend fun markInvestmentsClean(ids: List<String>)

    @Query("SELECT * FROM recurring_expenses WHERE isDirty = 1")
    suspend fun getDirtyRecurringExpenses(): List<RecurringExpenseEntity>

    @Query("UPDATE recurring_expenses SET isDirty = 0 WHERE id IN (:ids)")
    suspend fun markRecurringExpensesClean(ids: List<String>)

    @Query("SELECT * FROM budgets WHERE isDirty = 1")
    suspend fun getDirtyBudgets(): List<BudgetEntity>

    @Query("UPDATE budgets SET isDirty = 0 WHERE category IN (:categories)")
    suspend fun markBudgetsClean(categories: List<String>)

    @Query("DELETE FROM expenses")
    suspend fun deleteAllExpenses()

    @Query("DELETE FROM user_groups")
    suspend fun deleteAllGroups()

    @Query("DELETE FROM budgets")
    suspend fun deleteAllBudgets()

    @Query("DELETE FROM user_profiles")
    suspend fun deleteAllUserProfiles()

    @Query("SELECT * FROM activity_logs ORDER BY timestamp DESC")
    fun getAllActivityLogs(): Flow<List<ActivityLogEntity>>

    @Query("UPDATE activity_logs SET isUndone = 1 WHERE id = :id")
    suspend fun markActivityLogUndone(id: String)

    @Query("SELECT * FROM group_approval_requests WHERE status = 'PENDING' ORDER BY timestamp DESC")
    fun getPendingApprovalRequestsForOwner(): Flow<List<GroupApprovalRequestEntity>>

    @Query("SELECT * FROM group_approval_requests WHERE status = 'PENDING' AND LOWER(ownerEmail) = :ownerEmail ORDER BY timestamp DESC")
    fun getPendingApprovalRequestsForOwnerEmail(ownerEmail: String): Flow<List<GroupApprovalRequestEntity>>

    @Query("SELECT updatedAt FROM budgets WHERE category = :category LIMIT 1")
    suspend fun getBudgetUpdatedAt(category: String): Long?

    @Query("SELECT * FROM group_approval_requests WHERE id = :id LIMIT 1")
    suspend fun getApprovalRequestById(id: String): GroupApprovalRequestEntity?

    @Query("SELECT * FROM group_approval_requests WHERE groupId = :groupId ORDER BY timestamp DESC")
    fun getPendingApprovalRequestsForGroup(groupId: String): Flow<List<GroupApprovalRequestEntity>>

    @Query("SELECT * FROM group_approval_requests ORDER BY timestamp DESC")
    suspend fun getAllApprovalRequests(): List<GroupApprovalRequestEntity>

    @Upsert
    suspend fun upsertApprovalRequest(request: GroupApprovalRequestEntity)

    @Query("UPDATE group_approval_requests SET status = :status WHERE id = :id")
    suspend fun updateApprovalRequestStatus(id: String, status: String)

    @Query("DELETE FROM group_approval_requests WHERE id = :id")
    suspend fun deleteApprovalRequest(id: String)

    @Query("DELETE FROM group_approval_requests")
    suspend fun deleteAllApprovalRequests()

    @Query("DELETE FROM activity_logs")
    suspend fun deleteAllActivityLogs()

    @Query("DELETE FROM recurring_expenses")
    suspend fun deleteAllRecurringExpenses()

    @Query("DELETE FROM incomes")
    suspend fun deleteAllIncomes()

    @Query("DELETE FROM investments")
    suspend fun deleteAllInvestments()

    @androidx.room.Transaction
    suspend fun clearAllLocalData() {
        deleteAllExpenses()
        deleteAllGroups()
        deleteAllBudgets()
        deleteAllUserProfiles()
        deleteAllActivityLogs()
        deleteAllRecurringExpenses()
        deleteAllIncomes()
        deleteAllInvestments()
        deleteAllApprovalRequests()
    }
}

@Database(entities = [ExpenseEntity::class, GroupEntity::class, BudgetEntity::class, UserProfileEntity::class, ActivityLogEntity::class, RecurringExpenseEntity::class, IncomeEntity::class, GroupApprovalRequestEntity::class, InvestmentEntity::class], version = 29, exportSchema = true)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun financeDao(): FinanceDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        private val MIGRATION_14_15 = object : androidx.room.migration.Migration(14, 15) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE activity_logs ADD COLUMN referenceId TEXT NOT NULL DEFAULT ''")
            }
        }

        private val MIGRATION_15_16 = object : androidx.room.migration.Migration(15, 16) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE expenses ADD COLUMN receiptUrl TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE group_expenses ADD COLUMN receiptUrl TEXT DEFAULT NULL")
            }
        }

        private val MIGRATION_16_17 = object : androidx.room.migration.Migration(16, 17) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE user_groups ADD COLUMN isArchived INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_17_18 = object : androidx.room.migration.Migration(17, 18) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE expenses ADD COLUMN lineItems TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE group_expenses ADD COLUMN lineItems TEXT NOT NULL DEFAULT '[]'")
            }
        }

        private val MIGRATION_18_19 = object : androidx.room.migration.Migration(18, 19) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE recurring_expenses ADD COLUMN isIncome INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_19_20 = object : androidx.room.migration.Migration(19, 20) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE activity_logs ADD COLUMN payloadJson TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE activity_logs ADD COLUMN isUndone INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE TABLE IF NOT EXISTS group_approval_requests (id TEXT NOT NULL PRIMARY KEY, groupId TEXT NOT NULL DEFAULT '', groupName TEXT NOT NULL DEFAULT '', targetId TEXT NOT NULL DEFAULT '', requestType TEXT NOT NULL DEFAULT '', requestedBy TEXT NOT NULL DEFAULT '', requestedByEmail TEXT NOT NULL DEFAULT '', ownerName TEXT NOT NULL DEFAULT '', ownerEmail TEXT NOT NULL DEFAULT '', payloadJson TEXT NOT NULL DEFAULT '', status TEXT NOT NULL DEFAULT 'PENDING', timestamp INTEGER NOT NULL DEFAULT 0)")
            }
        }

        private val MIGRATION_20_21 = object : androidx.room.migration.Migration(20, 21) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE user_groups ADD COLUMN requireApproval INTEGER NOT NULL DEFAULT 1")
            }
        }

        private val MIGRATION_21_22 = object : androidx.room.migration.Migration(21, 22) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS investments (id TEXT NOT NULL PRIMARY KEY, title TEXT NOT NULL DEFAULT '', amount REAL NOT NULL DEFAULT 0.0, category TEXT NOT NULL DEFAULT 'Stocks & Equities', date TEXT NOT NULL DEFAULT 'Today', description TEXT NOT NULL DEFAULT '', brokerOrPlatform TEXT NOT NULL DEFAULT '', currency TEXT NOT NULL DEFAULT 'EUR', updatedAt INTEGER NOT NULL DEFAULT 0, isDirty INTEGER NOT NULL DEFAULT 1)")
            }
        }

        private val MIGRATION_22_23 = object : androidx.room.migration.Migration(22, 23) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE investments ADD COLUMN transactionType TEXT NOT NULL DEFAULT 'BUY'")
            }
        }

        // v24: deleted-expense tombstones on user_groups (per-expense LWW sync).
        // GroupExpense.updatedAt rides inside the JSON expenses column — no
        // column change needed there (Moshi fills the default 0 for legacy rows).
        private val MIGRATION_23_24 = object : androidx.room.migration.Migration(23, 24) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE user_groups ADD COLUMN deletedExpenseIds TEXT NOT NULL DEFAULT '[]'")
            }
        }

        // v25: drop the never-used group_expenses mirror table (expenses live
        // in user_groups' JSON column; the entity had zero usages).
        private val MIGRATION_24_25 = object : androidx.room.migration.Migration(24, 25) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS group_expenses")
            }
        }

        // v26: account-based group ownership (gaps #12/#13). Existing groups
        // keep an empty ownerEmail and fall back to the safer legacy check.
        internal val MIGRATION_25_26 = object : androidx.room.migration.Migration(25, 26) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE user_groups ADD COLUMN ownerEmail TEXT NOT NULL DEFAULT ''")
            }
        }

        // v27: removed-member tombstones on user_groups. They were lost on every
        // save, so a removed invite came back from the cloud copy.
        internal val MIGRATION_26_27 = object : androidx.room.migration.Migration(26, 27) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE user_groups ADD COLUMN removedMemberKeys TEXT NOT NULL DEFAULT '[]'")
            }
        }

        // v28: members keyed by account id. Older groups keep an empty list and
        // are mapped at load time; the new shape is written on the next save.
        internal val MIGRATION_27_28 = object : androidx.room.migration.Migration(27, 28) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE user_groups ADD COLUMN memberAccounts TEXT NOT NULL DEFAULT '[]'")
            }
        }

        // v29: a personal expense keeps the rate of the day it was entered, the
        // same way a group row does. 0 means an old row, which uses the live rate.
        internal val MIGRATION_28_29 = object : androidx.room.migration.Migration(28, 29) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE expenses ADD COLUMN fxRateToEur REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE expenses ADD COLUMN fxRateDate INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * Every migration, oldest first. The database builder and the upgrade
         * test use the same list, so a new migration cannot be added to one and
         * forgotten in the other.
         */
        internal val MIGRATIONS: Array<androidx.room.migration.Migration> = arrayOf(
            MIGRATION_14_15, MIGRATION_15_16, MIGRATION_16_17, MIGRATION_17_18,
            MIGRATION_18_19, MIGRATION_19_20, MIGRATION_20_21, MIGRATION_21_22,
            MIGRATION_22_23, MIGRATION_23_24, MIGRATION_24_25, MIGRATION_25_26,
            MIGRATION_26_27, MIGRATION_27_28, MIGRATION_28_29
        )

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "splitup_database"
                )
                .addMigrations(*MIGRATIONS)
                .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
