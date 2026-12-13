package com.finance.splitup.data

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.finance.splitup.data.AppLog
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.finance.splitup.MainActivity
import com.finance.splitup.data.db.AppDatabase
import com.finance.splitup.data.repository.OfflineFirstFinanceRepository
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.flow.firstOrNull

/**
 * Applies an inline Approve/Decline action from the notification shade.
 * Runs inside WorkManager so database + network work is not bound by the
 * 10-second BroadcastReceiver window.
 */
class ApprovalActionWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        private const val TAG = "ApprovalActionWorker"
        const val KEY_ACTION = "action"
        const val KEY_REQUEST_ID = "request_id"
        const val KEY_NOTIFICATION_ID = "notification_id"
        const val ACTION_APPROVE = "ACTION_APPROVE_REQUEST"
        const val ACTION_DECLINE = "ACTION_DECLINE_REQUEST"
    }

    // Runtime-guarded per call (canPostNotifications); lint cannot see across
    // the helper boundary, so the annotation documents that the check exists.
    @android.annotation.SuppressLint("MissingPermission")
    override suspend fun doWork(): Result {
        val action = inputData.getString(KEY_ACTION)
        val reqId = inputData.getString(KEY_REQUEST_ID) ?: return Result.success()
        val notifId = inputData.getInt(KEY_NOTIFICATION_ID, -1)

        return try {
            val notificationManager = NotificationManagerCompat.from(applicationContext)
            if (notifId != -1) {
                notificationManager.cancel(notifId)
            }

            val database = AppDatabase.getDatabase(applicationContext)
            val dao = database.financeDao()
            val repository = OfflineFirstFinanceRepository(dao)

            val req = dao.getApprovalRequestById(reqId)
                ?: dao.getPendingApprovalRequestsForOwner().firstOrNull()?.find { it.id == reqId }
            if (req == null) return Result.success()
            // A request already decided in the hub must not be re-applied by a
            // late notification action.
            if (req.status != "PENDING") return Result.success()

            val groupEntity = dao.getGroupById(req.groupId) ?: return Result.success()
            val group = groupEntity.toDomain()

            // Security guard: only the group owner may approve/decline via the
            // notification shade, even if a stale request row is present.
            if (!isCurrentUserGroupOwner(group)) {
                AppLog.w(TAG, "Blocked approval action by non-owner for group ${group.id}")
                return Result.success()
            }

            val clickIntent = Intent(applicationContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("extra_target_screen", "group_detail")
                putExtra("extra_group_id", req.groupId)
            }
            val clickPendingIntent = PendingIntent.getActivity(
                applicationContext,
                System.currentTimeMillis().toInt(),
                clickIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            when (action) {
                ACTION_APPROVE -> {
                    // Apply the change FIRST and only then mark APPROVED — the old
                    // order marked the request approved before touching the group,
                    // so a failed apply (e.g. undecodable payload) silently lost
                    // the change while the request disappeared as "approved".
                    val applied = try {
                        applyApprovedChange(req, group, repository)
                        true
                    } catch (e: Exception) {
                        AppLog.e(TAG, "Failed to apply approved change for $reqId", e)
                        false
                    }
                    if (!applied) {
                        // Undecodable payload is a permanent error: mark FAILED so
                        // the request doesn't retry forever or vanish as approved.
                        dao.updateApprovalRequestStatus(req.id, "FAILED")
                        CloudSyncApprovals.updateApprovalRequestStatusInCloud(req.id, "FAILED")
                        if (canPostNotifications()) notificationManager.notify(
                            System.currentTimeMillis().toInt(),
                            NotificationCompat.Builder(applicationContext, SplitUpMessagingService.CHANNEL_GROUP_APPROVALS)
                                .setSmallIcon(com.finance.splitup.R.mipmap.ic_launcher_round)
                                .setContentTitle(applicationContext.getString(com.finance.splitup.R.string.service_approval_failed_title))
                                .setContentText(
                                    applicationContext.getString(
                                        com.finance.splitup.R.string.service_approval_failed_body,
                                        req.requestedBy, req.requestType, req.groupName
                                    )
                                )
                                .setAutoCancel(true)
                                .setContentIntent(clickPendingIntent)
                                .build()
                        )
                        return Result.success()
                    }

                    dao.updateApprovalRequestStatus(req.id, "APPROVED")
                    CloudSyncApprovals.updateApprovalRequestStatusInCloud(req.id, "APPROVED")

                    if (canPostNotifications()) notificationManager.notify(
                        System.currentTimeMillis().toInt(),
                        NotificationCompat.Builder(applicationContext, SplitUpMessagingService.CHANNEL_GROUP_APPROVALS)
                            .setSmallIcon(com.finance.splitup.R.mipmap.ic_launcher_round)
                            .setLargeIcon(android.graphics.BitmapFactory.decodeResource(applicationContext.resources, com.finance.splitup.R.mipmap.ic_launcher_round))
                            .setContentTitle(applicationContext.getString(com.finance.splitup.R.string.service_approval_approved_title))
                            .setContentText(
                                applicationContext.getString(
                                    com.finance.splitup.R.string.service_approval_approved_body,
                                    req.requestedBy, req.groupName
                                )
                            )
                            .setAutoCancel(true)
                            .setContentIntent(clickPendingIntent)
                            .setPriority(NotificationCompat.PRIORITY_HIGH)
                            .build()
                    )
                }
                ACTION_DECLINE -> {
                    dao.updateApprovalRequestStatus(req.id, "REJECTED")
                    CloudSyncApprovals.updateApprovalRequestStatusInCloud(req.id, "REJECTED")

                    if (canPostNotifications()) notificationManager.notify(
                        System.currentTimeMillis().toInt(),
                        NotificationCompat.Builder(applicationContext, SplitUpMessagingService.CHANNEL_GROUP_APPROVALS)
                            .setSmallIcon(com.finance.splitup.R.mipmap.ic_launcher_round)
                            .setLargeIcon(android.graphics.BitmapFactory.decodeResource(applicationContext.resources, com.finance.splitup.R.mipmap.ic_launcher_round))
                            .setContentTitle(applicationContext.getString(com.finance.splitup.R.string.service_approval_declined_title))
                            .setContentText(
                                applicationContext.getString(
                                    com.finance.splitup.R.string.service_approval_declined_body,
                                    req.requestedBy, req.groupName
                                )
                            )
                            .setAutoCancel(true)
                            .setContentIntent(clickPendingIntent)
                            .setPriority(NotificationCompat.PRIORITY_HIGH)
                            .build()
                    )
                }
            }
            Result.success()
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed to apply approval action for $reqId", e)
            Result.retry()
        }
    }

    /** Applies an approved request's change to the group. Throws on bad
     *  payloads so the caller can mark the request FAILED instead of losing it. */
    private suspend fun applyApprovedChange(
        req: com.finance.splitup.data.db.GroupApprovalRequestEntity,
        group: com.finance.splitup.data.Group,
        repository: OfflineFirstFinanceRepository
    ) {
        when (req.requestType) {
            "SETTLEMENT_RECORD", "EXPENSE_EDIT", "EXPENSE_ADD" -> {
                val expense = kotlinx.serialization.json.Json.decodeFromString(
                    com.finance.splitup.data.GroupExpense.serializer(), req.payloadJson
                )
                val updatedExpenses = if (group.expenses.any { it.id == expense.id }) {
                    group.expenses.map { if (it.id == expense.id) expense else it }
                } else {
                    listOf(expense) + group.expenses
                }
                val updatedGroup = group.copy(expenses = updatedExpenses, updatedAt = System.currentTimeMillis())
                repository.insertGroup(updatedGroup)
                CloudSyncManager.syncGroupToCloud(updatedGroup, repository, applicationContext)
            }
            "EXPENSE_DELETE" -> {
                val updatedExpenses = group.expenses.filter { it.id != req.targetId }
                val updatedGroup = group.copy(expenses = updatedExpenses, updatedAt = System.currentTimeMillis())
                repository.insertGroup(updatedGroup)
                CloudSyncManager.syncGroupToCloud(updatedGroup, repository, applicationContext)
                CloudSyncManager.deleteGroupExpenseFromCloud(req.groupId, req.targetId)
            }
        }
    }

    /** Mirrors FinanceViewModel.isUserMatch/isGroupOwner using only FirebaseAuth. */
    /** POST_NOTIFICATIONS is runtime-granted on API 33+; posting without it
     *  throws a SecurityException that would fail the worker. */
    private fun canPostNotifications(): Boolean =
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            androidx.core.content.ContextCompat.checkSelfPermission(
                applicationContext,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        } else true

    private fun isCurrentUserGroupOwner(group: com.finance.splitup.data.Group): Boolean {
        if (group.createdBy.isBlank() || group.createdBy.equals("You", ignoreCase = true)) return true
        val user = try { FirebaseAuth.getInstance().currentUser } catch (_: Exception) { null } ?: return false
        val selfName = (user.displayName?.ifBlank { null }) ?: (user.email?.substringBefore("@")) ?: return false
        val selfEmail = user.email?.lowercase() ?: ""

        val mLower = group.createdBy.lowercase().trim()
        val sNameLower = selfName.lowercase().trim()
        // Tolerant of shortened forms but NOT of a shared first name between
        // different people ("Anna Müller" ≠ "Anna Schmidt").
        if (isSamePersonName(mLower, sNameLower)) return true
        if (selfEmail.isNotBlank()) {
            if (mLower == selfEmail || (mLower == selfEmail.substringBefore("@") && sNameLower.contains(mLower))) return true
        }
        return false
    }

    private fun isSamePersonName(aFull: String, bFull: String): Boolean {
        if (aFull == bFull) return true
        val aFirst = aFull.substringBefore(" ")
        val bFirst = bFull.substringBefore(" ")
        if (aFirst != bFirst || aFirst.isBlank()) return false
        val aLast = aFull.substringAfter(" ", "")
        val bLast = bFull.substringAfter(" ", "")
        if (aLast == bLast || aLast.isBlank() || bLast.isBlank()) return true
        // Different last tokens: only an initial-prefix match counts
        // ("Anna M." ≈ "Anna Müller"), never differing surnames.
        val aInitial = aLast.removeSuffix(".").take(1)
        val bInitial = bLast.removeSuffix(".").take(1)
        return aInitial.isNotEmpty() && aInitial == bInitial
    }
}
