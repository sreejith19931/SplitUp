package com.finance.splitup.data

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.finance.splitup.data.db.AppDatabase
import com.finance.splitup.data.repository.OfflineFirstFinanceRepository
import kotlinx.coroutines.flow.firstOrNull

class CloudSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        private const val TAG = "CloudSyncWorker"

        /**
         * This worker runs without the activity, so it cannot use the encrypted
         * preferences. It keeps its own plain file. Writing plain values into
         * "splitup_sync_prefs" put unencrypted keys next to the keys that
         * EncryptedPrefs opens with a Keystore key.
         */
        const val PREFS_NAME = "splitup_worker_prefs"

        /** The encrypted file this worker must not touch. */
        const val ENCRYPTED_PREFS_NAME = "splitup_sync_prefs"
    }

    override suspend fun doWork(): Result {
        return try {
            val database = AppDatabase.getDatabase(applicationContext)
            val repository = OfflineFirstFinanceRepository(database.financeDao())

            val prefs = applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            var lastCheckTime = prefs.getLong("last_notification_check_time", 0L)
            if (lastCheckTime == 0L) {
                lastCheckTime = System.currentTimeMillis()
                prefs.edit().putLong("last_notification_check_time", lastCheckTime).apply()
            }

            // Capture existing local expense IDs before syncing
            val existingExpenseIds = repository.getAllExpenses().firstOrNull()?.map { it.id }?.toSet() ?: emptySet()

            CloudSyncManager.performCloudSync(repository, applicationContext)

            // Check for truly new expenses pulled from the cloud (not created locally by this user)
            val allExpenses = repository.getAllExpenses().firstOrNull() ?: emptyList()
            val trulyNewRemoteExpenses = allExpenses.filter { expense ->
                expense.id !in existingExpenseIds && expense.updatedAt > lastCheckTime
            }

            if (trulyNewRemoteExpenses.isNotEmpty()) {
                val hasPermission = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                    androidx.core.content.ContextCompat.checkSelfPermission(
                        applicationContext,
                        android.Manifest.permission.POST_NOTIFICATIONS
                    ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                } else true

                if (hasPermission) {
                    val latest = trulyNewRemoteExpenses.maxByOrNull { it.updatedAt }
                    val titleText = if (trulyNewRemoteExpenses.size == 1 && latest != null) {
                        applicationContext.getString(
                            com.finance.splitup.R.string.service_sync_new_expense_title, latest.title
                        )
                    } else {
                        applicationContext.getString(
                            com.finance.splitup.R.string.service_sync_new_updates_title,
                            trulyNewRemoteExpenses.size
                        )
                    }
                    val bodyText = if (trulyNewRemoteExpenses.size == 1 && latest != null) {
                        applicationContext.getString(
                            com.finance.splitup.R.string.service_sync_new_expense_body,
                            latest.currency,
                            com.finance.splitup.data.LocaleFormats.fixed2(latest.amount),
                            latest.paidBy
                        )
                    } else {
                        applicationContext.getString(com.finance.splitup.R.string.service_sync_updates_body)
                    }

                    // L5: one notification builder for the whole app (monochrome
                    // status icon, stable request codes, no duplicate defaults).
                    NotificationHelper.post(
                        context = applicationContext,
                        title = titleText,
                        message = bodyText,
                        channelId = NotificationHelper.CHANNEL_CLOUD_SYNC
                    )
                }
            }

            prefs.edit().putLong("last_notification_check_time", System.currentTimeMillis()).apply()

            Result.success()
        } catch (e: Exception) {
            AppLog.e(TAG, "CloudSyncWorker background sync failed", e)
            Result.retry()
        }
    }
}
