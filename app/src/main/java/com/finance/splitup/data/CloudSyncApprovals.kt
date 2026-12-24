package com.finance.splitup.data

import android.content.Context
import android.util.Log
import com.finance.splitup.R
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.finance.splitup.data.repository.FinanceRepository
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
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
                                val title = context.getString(R.string.dashboard_approval_needed, req.groupName)
                                val bodyRes = when (req.requestType) {
                                    "EXPENSE_EDIT" -> R.string.approval_needed_body_edit
                                    "EXPENSE_DELETE" -> R.string.approval_needed_body_delete
                                    else -> R.string.approval_needed_body_settlement
                                }
                                val body = context.getString(bodyRes, req.requestedBy, req.groupName)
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
            // R54: exact lookup document by email; never scan the users directory.
            val lookup = db.collection("user_lookup")
                .document(email.lowercase().trim())
                .get()
                .await()
            val resolvedUid = if (lookup.exists()) lookup.getString("uid") else null
            if (!resolvedUid.isNullOrBlank() && resolvedUid != senderUid) {
                recipientUids.add(resolvedUid)
            }
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed resolving user by email: $email", e)
        }
    }

    // 3. Name-only resolution was removed with the users directory scan (R54).
    //    Requests carry a real email address; unresolved legacy names get no push.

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

// L3: one structured scope for relay calls instead of a new unstructured
// CoroutineScope(Dispatchers.IO) per notification.
private val pushRelayScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/**
 * L3: builds the relay request body with a real JSON writer so quotes,
 * backslashes and control characters in a group name or message can never
 * produce malformed JSON.
 */
internal fun buildPushRelayPayload(
    title: String,
    body: String,
    targetUids: Collection<String>,
    groupId: String
): String = org.json.JSONObject().apply {
    put("title", title)
    put("body", body)
    put("targetUids", org.json.JSONArray(targetUids.toList()))
    put("groupId", groupId)
}.toString()

private fun sendOneSignalPushNotification(
    targetUids: Collection<String>,
    title: String,
    body: String,
    groupId: String
) {
    if (targetUids.isEmpty()) return
    pushRelayScope.launch {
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
            // L3: never hang a background push forever on a dead connection.
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.requestMethod = "POST"
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("Authorization", "Bearer $idToken")
            conn.doOutput = true

            val jsonPayload = buildPushRelayPayload(title, body, targetUids, groupId)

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
    // One notification builder for the whole app: localized Approve/Decline
    // labels, the group-activity channel, stable ids/request codes and dedupe
    // all live in NotificationHelper.
    NotificationHelper.post(
        context = context,
        title = title,
        message = body,
        channelId = NotificationHelper.CHANNEL_GROUP_ACTIVITY,
        groupId = groupId,
        requestId = requestId
    )
}
