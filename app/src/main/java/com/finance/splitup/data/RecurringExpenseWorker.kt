package com.finance.splitup.data

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import com.finance.splitup.data.db.AppDatabase
import kotlinx.coroutines.flow.firstOrNull
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.UUID

class RecurringExpenseWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): ListenableWorker.Result {
        return try {
            val database = AppDatabase.getDatabase(applicationContext)
            val recurringList = database.financeDao().getAllRecurringExpenses().firstOrNull() ?: emptyList()

            val today = LocalDate.now()
            val outputFormatter = DateTimeFormatter.ofPattern("MMM dd, yyyy", Locale.US)

            for (item in recurringList) {
                if (item.autoAdd && item.nextDueDate.isNotBlank()) {
                    try {
                        val dueDate = DateUtils.parseExpenseDate(item.nextDueDate.trim())
                        // If today is on or after the due date, auto-add expense and advance next due date
                        if (!today.isBefore(dueDate)) {
                            val isItemIncome = item.isIncome || item.category == ExpenseCategories.INCOME
                            if (isItemIncome) {
                                val incomeEntity = com.finance.splitup.data.db.IncomeEntity(
                                    id = UUID.randomUUID().toString(),
                                    title = item.title,
                                    amount = item.amount,
                                    source = item.title,
                                    date = item.nextDueDate,
                                    currency = item.currency,
                                    isDirty = true
                                )
                                database.financeDao().insertIncome(incomeEntity)

                                val expenseEntity = com.finance.splitup.data.db.ExpenseEntity(
                                    id = UUID.randomUUID().toString(),
                                    title = item.title,
                                    amount = item.amount,
                                    category = ExpenseCategories.INCOME,
                                    date = item.nextDueDate,
                                    description = "Automated Recurring Income (${item.frequency})",
                                    paidBy = "You",
                                    currency = item.currency,
                                    paymentMethod = "Direct Deposit",
                                    isDirty = true
                                )
                                database.financeDao().insertExpense(expenseEntity)
                            } else {
                                val expenseEntity = com.finance.splitup.data.db.ExpenseEntity(
                                    id = UUID.randomUUID().toString(),
                                    title = item.title,
                                    amount = item.amount,
                                    category = item.category,
                                    date = item.nextDueDate,
                                    description = "Automated Recurring Expense (${item.frequency})",
                                    paidBy = "You",
                                    currency = item.currency,
                                    paymentMethod = "Auto Debit",
                                    isDirty = true
                                )
                                database.financeDao().insertExpense(expenseEntity)
                            }

                            // Advance next due date based on frequency
                            val nextDate = when (item.frequency.lowercase(Locale.ROOT)) {
                                "weekly" -> dueDate.plusWeeks(1)
                                "yearly" -> dueDate.plusYears(1)
                                else -> dueDate.plusMonths(1) // Monthly or default
                            }

                            val updatedItem = item.copy(
                                nextDueDate = nextDate.format(outputFormatter),
                                updatedAt = System.currentTimeMillis(),
                                isDirty = true
                            )
                            database.financeDao().upsertRecurringExpense(updatedItem)

                            try {
                                val hasPermission = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                                    androidx.core.content.ContextCompat.checkSelfPermission(
                                        applicationContext,
                                        android.Manifest.permission.POST_NOTIFICATIONS
                                    ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                                } else true

                                if (hasPermission) {
                                    val notificationManager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
                                    if (notificationManager != null) {
                                        val channel = android.app.NotificationChannel(
                                            "splitup_recurring_bills",
                                            "Subscriptions & Recurring Bills",
                                            android.app.NotificationManager.IMPORTANCE_DEFAULT
                                        ).apply { description = "Notifications for auto-logged subscriptions and bill reminders" }
                                        notificationManager.createNotificationChannel(channel)
                                    }

                                    val intent = android.content.Intent(applicationContext, com.finance.splitup.MainActivity::class.java).apply {
                                        flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP
                                        putExtra("extra_target_screen", "personal_expenses")
                                        putExtra("extra_category", item.category)
                                    }
                                    val flags = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                                        android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
                                    } else {
                                        android.app.PendingIntent.FLAG_UPDATE_CURRENT
                                    }
                                    val pendingIntent = android.app.PendingIntent.getActivity(
                                        applicationContext,
                                        System.currentTimeMillis().toInt(),
                                        intent,
                                        flags
                                    )

                                    val builder = androidx.core.app.NotificationCompat.Builder(applicationContext, "splitup_recurring_bills")
                                        .setSmallIcon(com.finance.splitup.R.mipmap.ic_launcher_round)
                                        .setLargeIcon(android.graphics.BitmapFactory.decodeResource(applicationContext.resources, com.finance.splitup.R.mipmap.ic_launcher_round))
                                        .setContentTitle(if (isItemIncome) "Recurring Income Received 💰" else "Recurring Expense Logged 🔄")
                                        .setContentText(if (isItemIncome) "Auto-logged income '${item.title}' (${item.currency} ${item.amount}) for ${item.nextDueDate}." else "Auto-logged '${item.title}' (${item.currency} ${item.amount}) for due date ${item.nextDueDate}.")
                                        .setAutoCancel(true)
                                        .setContentIntent(pendingIntent)
                                        .setPriority(androidx.core.app.NotificationCompat.PRIORITY_DEFAULT)

                                    @android.annotation.SuppressLint("MissingPermission")
                                    androidx.core.app.NotificationManagerCompat.from(applicationContext)
                                        .notify(System.currentTimeMillis().toInt(), builder.build())
                                }
                            } catch (_: Exception) {}
                        }
                    } catch (e: Exception) {
                        android.util.Log.e("RecurringExpenseWorker", "Failed to parse due date for ${item.title}: ${item.nextDueDate}", e)
                    }
                }
            }
            notifyUpcomingItems(database, recurringList, today)

            ListenableWorker.Result.success()
        } catch (e: Exception) {
            android.util.Log.e("RecurringExpenseWorker", "Worker failed", e)
            ListenableWorker.Result.failure()
        }
    }

    /** Remind the user about subscriptions / recurring bills / income that are due
     *  soon (or overdue) — so they hear about it even without opening the app.
     *  De-duplicated per item per calendar day so re-runs never double-notify. */
    private fun notifyUpcomingItems(
        database: AppDatabase,
        items: List<com.finance.splitup.data.db.RecurringExpenseEntity>,
        today: LocalDate
    ) {
        val prefs = applicationContext.getSharedPreferences("splitup_recurring_prefs", Context.MODE_PRIVATE)
        val todayStr = today.format(DateTimeFormatter.ISO_LOCAL_DATE)
        for (item in items) {
            if (item.nextDueDate.isBlank()) continue
            try {
                val dueDate = DateUtils.parseExpenseDate(item.nextDueDate.trim())
                val daysUntil = ChronoUnit.DAYS.between(today, dueDate)
                val isItemIncome = item.isIncome || item.category == ExpenseCategories.INCOME

                val message = when {
                    // Overdue and not auto-logged (auto-logged items are handled above)
                    daysUntil < 0 && !item.autoAdd -> "'${item.title}' was due on ${item.nextDueDate} — remember to log it."
                    daysUntil == 0L && !item.autoAdd -> "'${item.title}' is due today."
                    daysUntil in 1..2 -> if (item.autoAdd) {
                        if (isItemIncome) "'${item.title}' (${item.currency} ${item.amount}) will be auto-logged in $daysUntil day(s)."
                        else "'${item.title}' (${item.currency} ${item.amount}) auto-debits in $daysUntil day(s)."
                    } else {
                        "'${item.title}' (${item.currency} ${item.amount}) is due in $daysUntil day(s)."
                    }
                    else -> null
                } ?: continue

                // Dedup: skip if we already reminded about this item today
                if (prefs.getString("last_reminded_${item.id}", null) == todayStr) continue
                prefs.edit().putString("last_reminded_${item.id}", todayStr).apply()

                showReminderNotification(
                    title = if (isItemIncome) "Upcoming Income 💰" else "Upcoming Bill ⏰",
                    message = message
                )
            } catch (e: Exception) {
                android.util.Log.e("RecurringExpenseWorker", "Failed reminder for ${item.title}: ${item.nextDueDate}", e)
            }
        }
    }

    private fun showReminderNotification(title: String, message: String) {
        try {
            val hasPermission = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                androidx.core.content.ContextCompat.checkSelfPermission(
                    applicationContext,
                    android.Manifest.permission.POST_NOTIFICATIONS
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            } else true
            if (!hasPermission) return

            val notificationManager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
            if (notificationManager != null) {
                val channel = android.app.NotificationChannel(
                    "splitup_recurring_bills",
                    "Subscriptions & Recurring Bills",
                    android.app.NotificationManager.IMPORTANCE_DEFAULT
                ).apply { description = "Notifications for auto-logged subscriptions and bill reminders" }
                notificationManager.createNotificationChannel(channel)
            }

            val intent = android.content.Intent(applicationContext, com.finance.splitup.MainActivity::class.java).apply {
                flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("extra_target_screen", "personal_expenses")
            }
            val flags = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
            } else {
                android.app.PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pendingIntent = android.app.PendingIntent.getActivity(
                applicationContext,
                ("reminder$" + title + message).hashCode(),
                intent,
                flags
            )

            val builder = androidx.core.app.NotificationCompat.Builder(applicationContext, "splitup_recurring_bills")
                .setSmallIcon(com.finance.splitup.R.mipmap.ic_launcher_round)
                .setLargeIcon(android.graphics.BitmapFactory.decodeResource(applicationContext.resources, com.finance.splitup.R.mipmap.ic_launcher_round))
                .setContentTitle(title)
                .setContentText(message)
                .setStyle(androidx.core.app.NotificationCompat.BigTextStyle().bigText(message))
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .setPriority(androidx.core.app.NotificationCompat.PRIORITY_DEFAULT)

            androidx.core.app.NotificationManagerCompat.from(applicationContext)
                .notify((title + message).hashCode(), builder.build())
        } catch (_: Exception) {}
    }
}
