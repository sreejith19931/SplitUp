package com.finance.splitup.data

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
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
        const val KEY_GROUP_ID = "group_id"
        const val KEY_NOTIFICATION_ID = "notification_id"
        const val ACTION_APPROVE = "ACTION_APPROVE_REQUEST"
        const val ACTION_DECLINE = "ACTION_DECLINE_REQUEST"
    }

    override suspend fun doWork(): Result {
        val action = inputData.getString(KEY_ACTION)
        if (action != ACTION_APPROVE && action != ACTION_DECLINE) return Result.success()
        val reqId = inputData.getString(KEY_REQUEST_ID) ?: return Result.success()
        val expectedGroupId = inputData.getString(KEY_GROUP_ID).orEmpty()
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
            // The action belongs to the notification's group; a request from
            // another group (or a forged extra) is refused.
            if (expectedGroupId.isNotBlank() && req.groupId != expectedGroupId) {
                AppLog.w(TAG, "Blocked approval action: group mismatch for $reqId")
                return Result.success()
            }
            // A request already decided in the hub must not be re-applied by a
            // late notification action.
            if (req.status != "PENDING") return Result.success()

            val groupEntity = dao.getGroupById(req.groupId) ?: return Result.success()
            val group = groupEntity.toDomain()

            // Security guard: only the group owner (by verified account email)
            // may approve/decline via the notification shade.
            if (!isCurrentUserGroupOwner(group)) {
                AppLog.w(TAG, "Blocked approval action by non-owner for group ${group.id}")
                return Result.success()
            }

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
                        NotificationHelper.post(
                            context = applicationContext,
                            title = applicationContext.getString(com.finance.splitup.R.string.service_approval_failed_title),
                            message = applicationContext.getString(
                                com.finance.splitup.R.string.service_approval_failed_body,
                                req.requestedBy, req.requestType, req.groupName
                            ),
                            channelId = NotificationHelper.CHANNEL_FCM_APPROVALS,
                            targetScreen = "group_detail",
                            groupId = req.groupId
                        )
                        return Result.success()
                    }

                    dao.updateApprovalRequestStatus(req.id, "APPROVED")
                    CloudSyncApprovals.updateApprovalRequestStatusInCloud(req.id, "APPROVED")

                    NotificationHelper.post(
                        context = applicationContext,
                        title = applicationContext.getString(com.finance.splitup.R.string.service_approval_approved_title),
                        message = applicationContext.getString(
                            com.finance.splitup.R.string.service_approval_approved_body,
                            req.requestedBy, req.groupName
                        ),
                        channelId = NotificationHelper.CHANNEL_FCM_APPROVALS,
                        targetScreen = "group_detail",
                        groupId = req.groupId
                    )
                }
                ACTION_DECLINE -> {
                    dao.updateApprovalRequestStatus(req.id, "REJECTED")
                    CloudSyncApprovals.updateApprovalRequestStatusInCloud(req.id, "REJECTED")

                    NotificationHelper.post(
                        context = applicationContext,
                        title = applicationContext.getString(com.finance.splitup.R.string.service_approval_declined_title),
                        message = applicationContext.getString(
                            com.finance.splitup.R.string.service_approval_declined_body,
                            req.requestedBy, req.groupName
                        ),
                        channelId = NotificationHelper.CHANNEL_FCM_APPROVALS,
                        targetScreen = "group_detail",
                        groupId = req.groupId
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

    /**
     * True only when the signed-in account's email matches the group's
     * stored ownerEmail. A blank owner or a display-name match never counts:
     * names are shared, account emails are not.
     */
    private fun isCurrentUserGroupOwner(group: com.finance.splitup.data.Group): Boolean {
        val user = try { FirebaseAuth.getInstance().currentUser } catch (_: Exception) { null } ?: return false
        val selfEmail = user.email?.trim()?.lowercase().orEmpty()
        if (selfEmail.isBlank()) return false
        val ownerEmail = group.ownerEmail.trim().lowercase()
        return ownerEmail.isNotBlank() && ownerEmail == selfEmail
    }
}
