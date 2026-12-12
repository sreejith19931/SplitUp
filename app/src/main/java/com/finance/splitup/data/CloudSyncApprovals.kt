package com.finance.splitup.data

import android.content.Context
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.finance.splitup.data.repository.FinanceRepository
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.serialization.json.Json
import com.finance.splitup.domain.MoneyMath

/**
 * Approval-request cloud sync + push-notification delivery for group
 * activity, split out of [CloudSyncManager] (which keeps the group /
 * expense / profile sync core). Shared Firebase handles come from
 * [CloudSyncManager]'s internal members.
 */
object CloudSyncApprovals {
    private const val TAG = "CloudSyncApprovals"

    // Shared Firebase handles live in CloudSyncManager; expose them here as
    // private aliases so the moved function bodies keep working unchanged.
    private val firestore get() = CloudSyncManager.firestore
    private val auth get() = CloudSyncManager.auth
    private val ACTIVITY_LOG_CATCHUP_LIMIT = CloudSyncManager.ACTIVITY_LOG_CATCHUP_LIMIT
    private const val SYNC_TIMEOUT_MS = CloudSyncManager.SYNC_TIMEOUT_MS
    internal const val HOUSEKEEPING_KEEP_MS = CloudSyncManager.HOUSEKEEPING_KEEP_MS

suspend fun syncApprovalRequestToCloud(request: com.finance.splitup.data.db.GroupApprovalRequestEntity) {
    val db = firestore ?: return
    try {
        withTimeout(SYNC_TIMEOUT_MS) {
            db.collection("approval_requests")
                .document(request.id)
                .set(request)
                .await()
        }
    } catch (e: Exception) {
        AppLog.e(TAG, "Failed syncApprovalRequestToCloud ${request.id}", e)
    }
}

suspend fun updateApprovalRequestStatusInCloud(requestId: String, status: String) {
    val db = firestore ?: return
    try {
        withTimeout(SYNC_TIMEOUT_MS) {
            db.collection("approval_requests")
                .document(requestId)
                .update("status", status)
                .await()
        }
    } catch (e: Exception) {
        AppLog.e(TAG, "Failed updateApprovalRequestStatusInCloud $requestId", e)
    }
}

/**
 * Catch-up fetch for ONE group's approval requests, run when that group's
 * page is opened. The global poll and the realtime incoming-notification
 * listener can both miss a request (app closed, notification cleared,
 * poll not fired yet) — then the required approver saw no trace of the
 * request anywhere, including the group page where they're meant to act.
 *
 * Rules constrain reads to requests addressed to me (ownerEmail) or sent
 * by me (requestedByEmail), so both queries must constrain those fields.
 */
suspend fun fetchGroupApprovalRequestsFromCloud(groupId: String, repository: FinanceRepository) {
    val db = firestore ?: return
    val user = auth?.currentUser ?: return
    val email = (user.email ?: "").lowercase().trim()
    if (email.isBlank()) return
    try {
        withTimeout(SYNC_TIMEOUT_MS) {
            // Requests waiting for MY approval in this group.
            val forMe = try {
                db.collection("approval_requests")
                    .whereEqualTo("groupId", groupId)
                    .whereEqualTo("ownerEmail", email)
                    .whereEqualTo("status", "PENDING")
                    .get()
                    .await()
            } catch (e: Exception) {
                AppLog.w(TAG, "Group approval fetch (approver) failed for $groupId", e)
                null
            }
            for (doc in forMe?.documents ?: emptyList()) {
                val req = doc.toObject(com.finance.splitup.data.db.GroupApprovalRequestEntity::class.java)
                if (req != null && req.status == "PENDING") {
                    repository.upsertApprovalRequest(req)
                }
            }

            // My own sent requests in this group: reconcile their decided
            // status and clean up resolved rows (same rules as the global
            // fetch's sender branch).
            val fromMe = try {
                db.collection("approval_requests")
                    .whereEqualTo("groupId", groupId)
                    .whereEqualTo("requestedByEmail", email)
                    .get()
                    .await()
            } catch (e: Exception) {
                AppLog.w(TAG, "Group approval fetch (sender) failed for $groupId", e)
                null
            }
            for (doc in fromMe?.documents ?: emptyList()) {
                val req = doc.toObject(com.finance.splitup.data.db.GroupApprovalRequestEntity::class.java)
                if (req == null) continue
                val existing = repository.getApprovalRequestById(req.id)
                if (existing != null && existing.status != req.status) {
                    repository.upsertApprovalRequest(existing.copy(status = req.status))
                }
                if (req.status != "PENDING" && System.currentTimeMillis() - req.timestamp > HOUSEKEEPING_KEEP_MS) {
                    repository.deleteApprovalRequest(req.id)
                }
            }
        }
    } catch (e: Exception) {
        AppLog.e(TAG, "fetchGroupApprovalRequestsFromCloud failed for $groupId", e)
    }
}

/**
 * Catch-up fetch for ONE group's activity log, run when that group's page
 * is opened. Activity logs are stored in a shared per-group subcollection
 * (groups/{id}/activityLogs) so the feed survives reinstalls and shows
 * other members' actions — the local Room table alone would reset to
 * empty on a fresh install.
 *
 * Upsert by log id makes the merge idempotent; entries already local are
 * simply replaced. Local rows that are NOT in the cloud snapshot (logs
 * written offline and never synced) are kept — we only add.
 */
suspend fun fetchGroupActivityLogsFromCloud(groupId: String, repository: FinanceRepository) {
    val db = firestore ?: return
    if (auth?.currentUser == null) return
    try {
        withTimeout(SYNC_TIMEOUT_MS) {
            val snap = try {
                db.collection("groups").document(groupId)
                    .collection("activityLogs")
                    .orderBy("timestamp", com.google.firebase.firestore.Query.Direction.DESCENDING)
                    .limit(ACTIVITY_LOG_CATCHUP_LIMIT)
                    .get()
                    .await()
            } catch (e: Exception) {
                AppLog.w(TAG, "Activity log fetch failed for $groupId", e)
                null
            } ?: return@withTimeout
            for (doc in snap.documents) {
                try {
                    val log = doc.toObject(com.finance.splitup.data.db.ActivityLogEntity::class.java) ?: continue
                    repository.insertActivityLog(log)
                } catch (e: Exception) {
                    AppLog.w(TAG, "Skipping unparsable activity log ${doc.id} for $groupId", e)
                }
            }
        }
    } catch (e: Exception) {
        AppLog.e(TAG, "fetchGroupActivityLogsFromCloud failed for $groupId", e)
    }
}

suspend fun fetchApprovalRequestsFromCloud(repository: FinanceRepository, context: Context? = null) {
    val db = firestore ?: return
    val user = auth?.currentUser ?: return
    val email = (user.email ?: "").lowercase().trim()
    val name = (user.displayName ?: "").lowercase().trim()
    try {
        withTimeout(SYNC_TIMEOUT_MS) {
            // Firestore rules scope reads to requests addressed to me (ownerEmail)
            // or sent by me (requestedByEmail) — the queries must constrain those
            // same fields, otherwise the whole query is rejected
            // ("rules are not filters").
            // Fetch ALL requests addressed to me (any status) so remote
            // decisions — approve/reject by another owner device, or a
            // WITHDRAWN by the requester — reconcile into the local DB.
            // The old PENDING-only query meant a withdrawn request kept
            // its local card stuck at PENDING and stayed actionable.
            val asOwner = db.collection("approval_requests")
                .whereEqualTo("ownerEmail", email)
                .get()
                .await()
            val asSender: com.google.firebase.firestore.QuerySnapshot? = if (email.isNotBlank()) {
                try {
                    // Fetch ALL my sent requests (any status) so decided ones
                    // can be reconciled into the local DB — the old PENDING-only
                    // query meant a decided request kept its local row stuck at
                    // PENDING forever and resolved rows were never cleaned up.
                    db.collection("approval_requests")
                        .whereEqualTo("requestedByEmail", email)
                        .get()
                        .await()
                } catch (_: Exception) {
                    null
                }
            } else null
            val snapshotDocs = (asOwner.documents + (asSender?.documents ?: emptyList()))
                .distinctBy { it.id }
            for (doc in snapshotDocs) {
                val req = doc.toObject(com.finance.splitup.data.db.GroupApprovalRequestEntity::class.java)
                if (req != null) {
                    val reqOwnerEmail = req.ownerEmail.lowercase().trim()
                    val reqOwnerName = req.ownerName.lowercase().trim()
                    val reqSenderEmail = req.requestedByEmail.lowercase().trim()
                    val reqSenderName = req.requestedBy.lowercase().trim()

                    // Address first: display names are not unique, and two
                    // accounts sharing one made the owner read a member's
                    // request as its own (so no card was ever stored for it).
                    val isForMe = addressMatchesMe(reqOwnerEmail, reqOwnerName, email, name)
                    val isFromMe = addressMatchesMe(reqSenderEmail, reqSenderName, email, name)

                    if (isForMe && !isFromMe) {
                        val existing = repository.getApprovalRequestById(req.id)
                        if (existing == null) {
                            // A PENDING request whose target change is ALREADY
                            // applied (owner approved on another device, then the
                            // status write was lost / raced) must not present an
                            // actionable card — re-approving would double-apply
                            // (e.g. a duplicated settlement expense).
                            if (req.status == "PENDING" && isRequestAlreadyApplied(req, repository)) {
                                repository.upsertApprovalRequest(req.copy(status = "APPROVED"))
                                updateApprovalRequestStatusInCloud(req.id, "APPROVED")
                                continue
                            }
                            repository.upsertApprovalRequest(req)
                            if (req.status == "PENDING" && context != null) {
                                val title = "Approval Needed ✋ • ${req.groupName}"
                                val body = "${req.requestedBy} requested to ${if (req.requestType == "EXPENSE_EDIT") "edit an expense" else if (req.requestType == "EXPENSE_DELETE") "delete an expense" else "record a settlement"} in '${req.groupName}'"
                                showSystemNotification(context, title, body, req.id, req.groupId)
                            }
                        } else if (existing.status == "PENDING" && req.status == "PENDING" && isRequestAlreadyApplied(req, repository)) {
                            repository.updateApprovalRequestStatus(req.id, "APPROVED")
                            updateApprovalRequestStatusInCloud(req.id, "APPROVED")
                        } else if (existing.status != req.status || existing.payloadJson != req.payloadJson) {
                            // Status decided/withdrawn remotely, or the
                            // requester replaced the payload (re-edit) —
                            // reconcile so the card stays current.
                            repository.upsertApprovalRequest(
                                existing.copy(
                                    status = req.status,
                                    payloadJson = req.payloadJson,
                                    timestamp = req.timestamp
                                )
                            )
                        }
                    } else if (isFromMe) {
                        // Reconcile decisions on requests I sent + housekeeping.
                        val existing = repository.getApprovalRequestById(req.id)
                        if (existing != null && existing.status != req.status) {
                            repository.upsertApprovalRequest(existing.copy(status = req.status))
                        }
                        // Drop resolved rows so the local table doesn't grow
                        // without bound.
                        val resolvedAge = System.currentTimeMillis() -
                                (if (existing != null) maxOf(existing.timestamp, req.timestamp) else req.timestamp)
                        if (req.status != "PENDING" && resolvedAge > HOUSEKEEPING_KEEP_MS) {
                            repository.deleteApprovalRequest(req.id)
                        }
                    }
                }
            }

            // Sweep locally-resolved rows (ones I decided) that no longer have
            // a PENDING cloud doc to update them — the asOwner query only sees
            // PENDING, so without this sweep they would live forever.
            try {
                for (local in repository.getAllApprovalRequests()) {
                    if (local.status != "PENDING" &&
                        System.currentTimeMillis() - local.timestamp > HOUSEKEEPING_KEEP_MS
                    ) {
                        repository.deleteApprovalRequest(local.id)
                    }
                }
            } catch (e: Exception) {
                AppLog.w(TAG, "Approval-request housekeeping sweep failed", e)
            }
        }
    } catch (e: Exception) {
        AppLog.e(TAG, "Failed fetchApprovalRequestsFromCloud", e)
    }
}

suspend fun sendGroupActivityNotification(
    group: Group,
    title: String,
    body: String,
    requestId: String? = null,
    targetEmail: String? = null,
    targetName: String? = null,
    requestType: String? = null,
    targetId: String? = null,
    payloadJson: String? = null,
    push: Boolean = true
) {
    val user = auth?.currentUser ?: return
    val db = firestore ?: return
    val senderUid = user.uid

    // Approval requests are addressed to a specific approver (ownerEmail);
    // only that member hears about them. Routine activity stays a broadcast.
    val isAddressed = !targetEmail.isNullOrBlank()
    val recipientUids: MutableSet<String> = if (isAddressed) {
        mutableSetOf()
    } else {
        group.memberUids.filter { it != senderUid }.distinct().toMutableSet()
    }

    // 1. Fetch group from cloud to get updated memberUids if local is empty
    if (!isAddressed) {
        try {
            val globalGroupDoc = db.collection("groups").document(group.id).get().await()
            if (globalGroupDoc.exists()) {
                val cloudGroup = globalGroupDoc.toObject(Group::class.java)
                if (cloudGroup != null) {
                    recipientUids.addAll(cloudGroup.memberUids.filter { it != senderUid })
                }
            }
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed fetching cloud group for member UIDs", e)
        }
    }

    // 2. Resolve UIDs by member emails or targetEmail
    val (rawEmails, rawNames) = notificationCandidates(
        memberEmails = group.memberEmails,
        memberNames = group.members + listOfNotNull(group.createdBy),
        targetEmail = targetEmail,
        targetName = targetName
    )
    val candidateEmails = rawEmails
        .filter { it.isNotBlank() && !it.equals(user.email, ignoreCase = true) }
        .distinct()

    for (email in candidateEmails) {
        try {
            val userDocs = db.collection("users")
                .whereEqualTo("email", email.lowercase().trim())
                .get()
                .await()
            for (uDoc in userDocs.documents) {
                if (uDoc.id != senderUid) {
                    recipientUids.add(uDoc.id)
                }
            }
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed resolving user by email: $email", e)
        }
    }

    // 3. Resolve UIDs by name — always needed for an addressed request whose
    //    email lookup came up empty.
    val candidateNames = rawNames
        .filter { it.isNotBlank() && !it.equals("You", ignoreCase = true) && !it.equals(user.displayName, ignoreCase = true) }
        .distinct()

    if (recipientUids.isEmpty() && !(isAddressed && targetEmail.isNullOrBlank())) {
        for (name in candidateNames) {
            try {
                val userDocs = db.collection("users")
                    .whereEqualTo("displayName", name)
                    .get()
                    .await()
                for (uDoc in userDocs.documents) {
                    if (uDoc.id != senderUid) {
                        recipientUids.add(uDoc.id)
                    }
                }
            } catch (e: Exception) {
                AppLog.e(TAG, "Failed resolving user by name: $name", e)
            }
        }
    }

    if (recipientUids.isEmpty()) return

    for (targetUid in recipientUids) {
        try {
            val notificationData = mutableMapOf<String, Any>(
                "title" to title,
                "body" to body,
                "senderUid" to senderUid,
                "senderName" to (user.displayName?.ifBlank { null } ?: user.email?.substringBefore("@") ?: "A group member"),
                "groupId" to group.id,
                "groupName" to group.name,
                "timestamp" to System.currentTimeMillis()
            )
            if (!requestId.isNullOrBlank()) {
                notificationData["requestId"] = requestId
                if (!requestType.isNullOrBlank()) notificationData["requestType"] = requestType
                if (!targetId.isNullOrBlank()) notificationData["targetId"] = targetId
                if (!payloadJson.isNullOrBlank()) notificationData["payloadJson"] = payloadJson
                if (!targetName.isNullOrBlank()) notificationData["ownerName"] = targetName
                if (!targetEmail.isNullOrBlank()) notificationData["ownerEmail"] = targetEmail
            }
            db.collection("users")
                .document(targetUid)
                .collection("incoming_notifications")
                .add(notificationData)
                .await()
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed to send notification doc to user $targetUid", e)
        }
    }

    // Push via the Vercel relay only when the event actually requires someone's
    // attention (approval flows). Routine activity stays in the in-app hub.
    if (push) {
        // The sender's Firebase ID token authorizes the request and the relay
        // (not this APK) holds the OneSignal REST key.
        sendOneSignalPushNotification(recipientUids, title, body, group.id)
    }
}


        /**
         * True when the change described by a PENDING request is ALREADY reflected
         * in the group — i.e. the owner approved it on another device (or applied
         * it directly) and the status write back to this device raced/lost.
         * Comparisons ignore `updatedAt` on purpose: the applying device re-stamps
         * it, so equality of the meaning-bearing fields is the test.
         *
         * - SETTLEMENT_RECORD / EXPENSE_ADD: an expense with the target id whose
         *   content matches the payload.
         * - EXPENSE_EDIT: the target expense's content matches the payload.
         * - EXPENSE_DELETE: the target id is in the group's delete tombstones.
         */
        internal suspend fun isRequestAlreadyApplied(
            req: com.finance.splitup.data.db.GroupApprovalRequestEntity,
            repository: FinanceRepository
        ): Boolean {
            return try {
                val group = repository.getGroupById(req.groupId) ?: return false
                when (req.requestType) {
                    "SETTLEMENT_RECORD", "EXPENSE_ADD", "EXPENSE_EDIT" -> {
                        val payload = Json.decodeFromString(GroupExpense.serializer(), req.payloadJson)
                        val actual = group.expenses.firstOrNull { it.id == req.targetId }
                        actual != null && sameExpenseIgnoringVolatile(payload, actual)
                    }
                    "EXPENSE_DELETE" -> req.targetId in group.deletedExpenseIds
                    else -> false
                }
            } catch (_: Exception) {
                false
            }
        }

        /** Payload vs stored comparison that ignores fields the apply path owns
         *  (updatedAt is re-stamped at apply time, receiptUrl may have been filled
         *  in by the uploader). */
        internal fun sameExpenseIgnoringVolatile(a: GroupExpense, b: GroupExpense): Boolean {
            return a.id == b.id &&
                    a.title == b.title &&
                    MoneyMath.isZero(a.amount - b.amount) &&
                    a.paidBy == b.paidBy &&
                    a.splitAmong.toSet() == b.splitAmong.toSet() &&
                    a.currency == b.currency &&
                    a.splitMode == b.splitMode &&
                    a.memberSplits == b.memberSplits &&
                    a.category == b.category
        }
}

/**
 * True when a stored address or name belongs to the signed-in account.
 *
 * A stored email decides on its own. Names are only compared when the stored
 * email is blank: display names are not unique, so a name match could claim
 * another account's request (or hide my own behind a namesake's).
 */
internal fun addressMatchesMe(
    storedEmail: String,
    storedName: String,
    myEmail: String,
    myName: String
): Boolean {
    val e = storedEmail.trim().lowercase()
    val me = myEmail.trim().lowercase()
    if (e.isNotBlank() && me.isNotBlank()) return e == me
    val n = storedName.trim().lowercase()
    if (n == "you") return true
    if (n.isBlank()) return false
    val my = myName.trim().lowercase()
    return my.isNotBlank() && n == my
}

/**
 * Who an in-app notification may be addressed to: the emails and names to
 * resolve into recipient accounts.
 *
 * A notification addressed to [targetEmail] goes to that one member and nobody
 * else. Resolving every group member instead sent an approval request to
 * members who could not approve it, while the real approver saw nothing.
 * Routine activity (no [targetEmail]) stays a group-wide broadcast.
 */
internal fun notificationCandidates(
    memberEmails: List<String>,
    memberNames: List<String>,
    targetEmail: String?,
    targetName: String?
): Pair<List<String>, List<String>> {
    val addressee = targetEmail?.trim().orEmpty()
    if (addressee.isNotEmpty()) {
        return listOf(addressee) to listOfNotNull(targetName?.trim()?.takeIf { it.isNotEmpty() })
    }
    return memberEmails to memberNames
}

/** Vercel serverless function that verifies the caller's Firebase ID token and
 *  forwards the push to OneSignal — the REST API key never ships in the APK. */
private const val PUSH_RELAY_URL = "https://splitupfin.vercel.app/api/notify"

private val TAG2 = "CloudSyncApprovals"

private fun sendOneSignalPushNotification(
    targetUids: Collection<String>,
    title: String,
    body: String,
    groupId: String
) {
    if (targetUids.isEmpty()) return
    CoroutineScope(Dispatchers.IO).launch {
        try {
            val idToken = try {
                CloudSyncManager.auth?.currentUser?.getIdToken(false)?.await()?.token
            } catch (e: Exception) {
                AppLog.w(TAG2, "Push relay skipped: no valid Firebase ID token (signed out?)", e)
                null
            }
            if (idToken.isNullOrBlank()) {
                AppLog.w(TAG2, "Push relay skipped: sender is not signed in")
                return@launch
            }

            val url = java.net.URL(PUSH_RELAY_URL)
            val conn = url.openConnection() as java.net.HttpURLConnection
            conn.requestMethod = "POST"
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("Authorization", "Bearer $idToken")
            conn.doOutput = true

            val uidsJsonArray = targetUids.joinToString(prefix = "[", postfix = "]") { "\"$it\"" }
            val cleanTitle = title.replace("\"", "\\\"").replace("\n", " ")
            val cleanBody = body.replace("\"", "\\\"").replace("\n", " ")
            val jsonPayload = """
                {
                  "title": "$cleanTitle",
                  "body": "$cleanBody",
                  "targetUids": $uidsJsonArray,
                  "groupId": "$groupId"
                }
            """.trimIndent()

            conn.outputStream.use { os ->
                val input = jsonPayload.toByteArray(Charsets.UTF_8)
                os.write(input, 0, input.size)
            }

            val responseCode = conn.responseCode
            if (responseCode !in 200..299) {
                val err = try { conn.errorStream?.bufferedReader()?.use { it.readText() }?.take(300) } catch (_: Exception) { null }
                AppLog.e(TAG2, "Push relay rejected notification: HTTP $responseCode $err")
            } else {
                AppLog.d(TAG2, "Push relay accepted notification: HTTP $responseCode")
            }
        } catch (e: Exception) {
            AppLog.e(TAG2, "Failed sending push via relay", e)
        }
    }
}


internal fun showSystemNotification(context: Context, title: String, body: String, requestId: String? = null, groupId: String? = null) {
    val hasPermission = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
        androidx.core.content.ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.POST_NOTIFICATIONS
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    } else true

    if (!hasPermission) return

    val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
    if (notificationManager != null) {
        val channel = android.app.NotificationChannel(
            SplitUpMessagingService.CHANNEL_ID,
            "Group & Cloud Notifications",
            android.app.NotificationManager.IMPORTANCE_DEFAULT
        ).apply { description = "Instant notifications for group expenses and updates" }
        notificationManager.createNotificationChannel(channel)
    }

    val intent = android.content.Intent(context, com.finance.splitup.MainActivity::class.java).apply {
        flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP
        // Deep-link the tap when we know the group (approval requests and
        // group activity otherwise just opened the app's current screen).
        if (!groupId.isNullOrBlank()) {
            putExtra("extra_target_screen", "group_detail")
            putExtra("extra_group_id", groupId)
        }
    }
    val pendingIntent = android.app.PendingIntent.getActivity(
        context,
        System.currentTimeMillis().toInt(),
        intent,
        android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
    )

    // Full-millisecond ID masked positive — the old "millis % 10000" wrapped
    // every ~10 s, so two pushes arriving close together replaced each other.
    val notificationId = (System.currentTimeMillis() and 0x7FFFFFFF).toInt()

    val builder = androidx.core.app.NotificationCompat.Builder(context, SplitUpMessagingService.CHANNEL_ID)
        .setSmallIcon(com.finance.splitup.R.mipmap.ic_launcher_round)
        .setLargeIcon(android.graphics.BitmapFactory.decodeResource(context.resources, com.finance.splitup.R.mipmap.ic_launcher_round))
        .setContentTitle(title)
        .setContentText(body)
        .setAutoCancel(true)
        .setContentIntent(pendingIntent)
        .setPriority(androidx.core.app.NotificationCompat.PRIORITY_HIGH)

    if (!requestId.isNullOrBlank()) {
        val approveIntent = android.content.Intent(context, NotificationActionReceiver::class.java).apply {
            action = "ACTION_APPROVE_REQUEST"
            putExtra("request_id", requestId)
            putExtra("notification_id", notificationId)
        }
        val approvePendingIntent = android.app.PendingIntent.getBroadcast(
            context,
            (System.currentTimeMillis() + 1).toInt(),
            approveIntent,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
        )
        builder.addAction(android.R.drawable.ic_input_add, "Approve", approvePendingIntent)

        val declineIntent = android.content.Intent(context, NotificationActionReceiver::class.java).apply {
            action = "ACTION_DECLINE_REQUEST"
            putExtra("request_id", requestId)
            putExtra("notification_id", notificationId)
        }
        val declinePendingIntent = android.app.PendingIntent.getBroadcast(
            context,
            (System.currentTimeMillis() + 2).toInt(),
            declineIntent,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
        )
        builder.addAction(android.R.drawable.ic_delete, "Decline", declinePendingIntent)
    }

    try {
        @android.annotation.SuppressLint("MissingPermission")
        androidx.core.app.NotificationManagerCompat.from(context).notify(notificationId, builder.build())
    } catch (e: Exception) {
        AppLog.e(TAG2, "Failed to show system notification", e)
    }
}
