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

    companion object {
        /** Safety cap for catch-up: at most 24 missed cycles are auto-logged
         *  in one run (a year of a monthly bill, ~6 months of a weekly one). */
        const val MAX_CATCHUP_CYCLES = 24
    }

    override suspend fun doWork(): ListenableWorker.Result {
        return try {
            val database = AppDatabase.getDatabase(applicationContext)
            val recurringList = database.financeDao().getAllRecurringExpenses().firstOrNull() ?: emptyList()

            val today = LocalDate.now()
            val outputFormatter = DateTimeFormatter.ofPattern("MMM dd, yyyy", Locale.US)

            for (item in recurringList) {
                if (item.autoAdd && item.nextDueDate.isNotBlank()) {
                    // Catch-up loop: if the worker was dormant (MIUI standby, device
                    // off) several cycles can be past due. Log every missed cycle
                    // with its own due date instead of just one, bounded by a cap.
                    // Each iteration re-reads the row so a concurrent run (periodic
                    // + app-start one-shot) that already advanced the due date does
                    // not insert duplicates.
                    var cycles = 0
                    var cursor = item
                    val loggedDates = mutableListOf<String>()
                    while (cycles < MAX_CATCHUP_CYCLES) {
                        try {
                            val dueDate = DateUtils.parseExpenseDate(cursor.nextDueDate.trim())
                            if (today.isBefore(dueDate)) break
                            val isItemIncome = cursor.isIncome || cursor.category == ExpenseCategories.INCOME
                            val loggedCycleDate = cursor.nextDueDate
                            if (isItemIncome) {
                                val incomeEntity = com.finance.splitup.data.db.IncomeEntity(
                                    id = UUID.randomUUID().toString(),
                                    title = cursor.title,
                                    amount = cursor.amount,
                                    source = cursor.title,
                                    date = cursor.nextDueDate,
                                    currency = cursor.currency,
                                    isDirty = true
                                )
                                database.financeDao().insertIncome(incomeEntity)

                                val expenseEntity = com.finance.splitup.data.db.ExpenseEntity(
                                    id = UUID.randomUUID().toString(),
                                    title = cursor.title,
                                    amount = cursor.amount,
                                    category = ExpenseCategories.INCOME,
                                    date = cursor.nextDueDate,
                                    description = "Automated Recurring Income (${cursor.frequency})",
                                    paidBy = "You",
                                    currency = cursor.currency,
                                    paymentMethod = "Direct Deposit",
                                    isDirty = true
                                )
                                database.financeDao().insertExpense(expenseEntity)
                            } else {
                                val expenseEntity = com.finance.splitup.data.db.ExpenseEntity(
                                    id = UUID.randomUUID().toString(),
                                    title = cursor.title,
                                    amount = cursor.amount,
                                    category = cursor.category,
                                    date = cursor.nextDueDate,
                                    description = "Automated Recurring Expense (${cursor.frequency})",
                                    paidBy = "You",
                                    currency = cursor.currency,
                                    paymentMethod = "Auto Debit",
                                    isDirty = true
                                )
                                database.financeDao().insertExpense(expenseEntity)
                            }

                            // Advance next due date based on frequency
                            val nextDate = when (cursor.frequency.lowercase(Locale.ROOT)) {
                                "weekly" -> dueDate.plusWeeks(1)
                                "yearly" -> dueDate.plusYears(1)
                                else -> dueDate.plusMonths(1) // Monthly or default
                            }

                            cursor = cursor.copy(
                                nextDueDate = nextDate.format(outputFormatter),
                                updatedAt = System.currentTimeMillis(),
                                isDirty = true
                            )
                            database.financeDao().upsertRecurringExpense(cursor)
                            cycles++
                            loggedDates.add(loggedCycleDate)

                            // Adopt any concurrent run's state: if another worker
                            // (periodic + app-start one-shot overlap) already advanced
                            // the row, continue from its due date instead of ours.
                            val freshest = database.financeDao().getRecurringExpenseById(item.id)
                            if (freshest == null) break // row deleted mid-run
                            if (freshest.nextDueDate != cursor.nextDueDate) cursor = freshest
                        } catch (e: Exception) {
                            android.util.Log.e("RecurringExpenseWorker", "Failed to parse due date for ${cursor.title}: ${cursor.nextDueDate}", e)
                            break
                        }
                    }
                    if (cycles > 0) {
                        notifyAutoLogged(cursor, cursor.isIncome || cursor.category == ExpenseCategories.INCOME, cycles, loggedDates)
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

    /** One summary notification for a catch-up run of an item (never one per
     *  missed cycle — that would flood the shade). */
    private fun notifyAutoLogged(
        item: com.finance.splitup.data.db.RecurringExpenseEntity,
        isItemIncome: Boolean,
        cycles: Int,
        loggedDates: List<String>
    ) {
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
                putExtra("extra_category", item.category)
            }
            val flags = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
            } else {
                android.app.PendingIntent.FLAG_UPDATE_CURRENT
            }
            val pendingIntent = android.app.PendingIntent.getActivity(
                applicationContext,
                ("auto_log_${item.id}").hashCode(),
                intent,
                flags
            )

            val firstDate = loggedDates.firstOrNull() ?: ""
            val summary = if (cycles == 1) {
                if (isItemIncome) "Auto-logged income '${item.title}' (${item.currency} ${item.amount}) for $firstDate."
                else "Auto-logged '${item.title}' (${item.currency} ${item.amount}) for due date $firstDate."
            } else {
                val shown = loggedDates.take(3).joinToString(", ") + if (loggedDates.size > 3) " …" else ""
                "Auto-logged $cycles missed cycles of '${item.title}' (${item.currency} ${item.amount}) for $shown."
            }

            val builder = androidx.core.app.NotificationCompat.Builder(applicationContext, "splitup_recurring_bills")
                .setSmallIcon(com.finance.splitup.R.mipmap.ic_launcher_round)
                .setLargeIcon(android.graphics.BitmapFactory.decodeResource(applicationContext.resources, com.finance.splitup.R.mipmap.ic_launcher_round))
                .setContentTitle(if (isItemIncome) "Recurring Income Received 💰" else "Recurring Expense Logged 🔄")
                .setContentText(summary)
                .setStyle(androidx.core.app.NotificationCompat.BigTextStyle().bigText(summary))
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .setPriority(androidx.core.app.NotificationCompat.PRIORITY_DEFAULT)

            @android.annotation.SuppressLint("MissingPermission")
            androidx.core.app.NotificationManagerCompat.from(applicationContext)
                .notify(("auto_log_${item.id}").hashCode(), builder.build())
        } catch (_: Exception) {}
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
        val canNotify = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            androidx.core.content.ContextCompat.checkSelfPermission(
                applicationContext,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        } else true
        if (!canNotify) return // never burn the dedup marker when we can't notify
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
                showReminderNotification(
                    title = if (isItemIncome) "Upcoming Income 💰" else "Upcoming Bill ⏰",
                    message = message
                )
                // Mark reminded only AFTER the notification was actually posted,
                // so a failed notify retries on the next worker run.
                prefs.edit().putString("last_reminded_${item.id}", todayStr).apply()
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
