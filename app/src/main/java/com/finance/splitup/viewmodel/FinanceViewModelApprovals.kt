package com.finance.splitup.viewmodel

import androidx.lifecycle.viewModelScope
import com.finance.splitup.R
import com.finance.splitup.data.Currencies
import com.finance.splitup.data.ExpenseCategories
import com.finance.splitup.data.Group
import com.finance.splitup.data.GroupExpense
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import com.finance.splitup.viewmodel.FinanceViewModel.Companion.CHANNEL_GROUP_ACTIVITY

/**
 * Approval-request and settlement-recording logic for [FinanceViewModel],
 * split out of the main file as extension functions. These functions share
 * the ViewModel's state (repository, group flows, self identity) via
 * `internal` members declared there.
 */

/** Localized noun for a request type in notifications ("expense edit", ...). */
private fun FinanceViewModel.requestLabel(type: String?): String = appString(
    when (type) {
        "EXPENSE_EDIT" -> R.string.notify_label_edit
        "EXPENSE_DELETE" -> R.string.notify_label_delete
        "SETTLEMENT_RECORD" -> R.string.notify_label_settlement
        else -> R.string.notify_label_change
    },
    fallback = when (type) {
        "EXPENSE_EDIT" -> "expense edit"
        "EXPENSE_DELETE" -> "expense delete"
        "SETTLEMENT_RECORD" -> "settlement"
        else -> "change"
    }
)

/** Like [requestLabel] but "request" for the unknown type (requester wording). */
private fun FinanceViewModel.requesterLabel(type: String?): String = appString(
    when (type) {
        "EXPENSE_EDIT" -> R.string.notify_label_edit
        "EXPENSE_DELETE" -> R.string.notify_label_delete
        "SETTLEMENT_RECORD" -> R.string.notify_label_settlement
        else -> R.string.notify_label_request
    },
    fallback = when (type) {
        "EXPENSE_EDIT" -> "expense edit"
        "EXPENSE_DELETE" -> "expense delete"
        "SETTLEMENT_RECORD" -> "settlement"
        else -> "request"
    }
)

private fun FinanceViewModel.pendingRequestBodyRes(type: String?): Int = when (type) {
    "EXPENSE_EDIT" -> R.string.notify_pending_edit_body
    "EXPENSE_DELETE" -> R.string.notify_pending_delete_body
    "SETTLEMENT_RECORD" -> R.string.notify_pending_settlement_body
    else -> R.string.notify_pending_change_body
}

/** Withdraws every PENDING approval request for a target (expense).
 *  Called when the requester reverts their change, or when the change was
 *  applied directly — approvers must never see a request for a change
 *  that no longer exists or is already done. */
fun FinanceViewModel.withdrawApprovalRequests(group: Group, targetId: String, requestType: String? = null) {
    viewModelScope.launch {
        withdrawPendingRequests(group, targetId, requestType)
    }
}

/** Withdraws ONE of my own pending requests. The sender cancels the request,
 *  so the approver no longer sees it and nothing is applied. Without this,
 *  a request sent by mistake could only be cleared by the other person. */
fun FinanceViewModel.withdrawMyRequest(request: com.finance.splitup.data.db.GroupApprovalRequestEntity) {
    viewModelScope.launch {
        if (request.status != "PENDING") return@launch
        if (repository != null) {
            repository.updateApprovalRequestStatus(request.id, "WITHDRAWN")
        }
        _pendingApprovalRequestsFallback.update { current -> current.filter { it.id != request.id } }
        com.finance.splitup.data.CloudSyncApprovals.updateApprovalRequestStatusInCloud(request.id, "WITHDRAWN")
        val group = groups.value.find { it.id == request.groupId }
        if (group != null) {
            val what = requestLabel(request.requestType)
            logActivity(
                groupId = group.id,
                actorName = currentUserName,
                actionType = "REQUEST_WITHDRAWN",
                description = "Withdrew their $what request",
                referenceId = request.id
            )
            com.finance.splitup.data.CloudSyncApprovals.sendGroupActivityNotification(
                group = group,
                title = appString(
                    R.string.notify_request_withdrawn_title,
                    group.name,
                    fallback = "Request Withdrawn • %1\$s"
                ),
                body = appString(
                    R.string.notify_request_withdrawn_body,
                    request.requestedBy, what, group.name,
                    fallback = "%1\$s withdrew their %2\$s request in '%3\$s'."
                ),
                targetEmail = request.ownerEmail.ifBlank { null },
                targetName = request.ownerName
            )
        }
        com.finance.splitup.data.UiMessage.show("Request withdrawn. Nothing was changed.")
    }
}

internal suspend fun FinanceViewModel.withdrawPendingRequests(
    group: Group,
    targetId: String,
    requestType: String? = null,
    requestedByEmail: String? = null,
    excludeIds: List<String> = emptyList()
): Int {
    if (repository == null) return 0
    val matched = repository.getAllApprovalRequests().filter {
        it.status == "PENDING" &&
                it.groupId == group.id &&
                it.targetId == targetId &&
                (requestType == null || it.requestType == requestType) &&
                (requestedByEmail.isNullOrBlank() || it.requestedByEmail == requestedByEmail) &&
                it.id !in excludeIds
    }
    for (req in matched) {
        repository.updateApprovalRequestStatus(req.id, "WITHDRAWN")
        _pendingApprovalRequestsFallback.update { current -> current.filter { it.id != req.id } }
        com.finance.splitup.data.CloudSyncApprovals.updateApprovalRequestStatusInCloud(req.id, "WITHDRAWN")
        com.finance.splitup.data.CloudSyncApprovals.sendGroupActivityNotification(
            group = group,
            title = appString(
                R.string.notify_request_withdrawn_title,
                group.name,
                fallback = "Request Withdrawn • %1\$s"
            ),
            body = appString(
                R.string.notify_request_withdrawn_body,
                req.requestedBy, requestLabel(req.requestType), group.name,
                fallback = "%1\$s withdrew their %2\$s request in '%3\$s'."
            ),
            targetEmail = req.ownerEmail.ifBlank { null },
            targetName = req.ownerName
        )
    }
    return matched.size
}

fun FinanceViewModel.recordSettlementPayment(
    group: Group,
    payer: String,
    payee: String,
    amount: Double,
    currency: String = Currencies.EUR,
    onResult: (isPendingApproval: Boolean) -> Unit
) {
    val actualPayer = payer.ifBlank { "You" }
    val actualPayee = payee.ifBlank { "You" }
    val selfName = currentUserName
    // R26: identify the payee by account row identity, not only by name.
    val isSelfPayee = actualPayee.trim().equals("You", ignoreCase = true) ||
        isPayerSelfFor(actualPayee, group, selfName, currentUserEmail)

    val requiresApproval = group.requireApproval && !isSelfPayee

    val settlementExpense = GroupExpense(
        title = "Payment: $actualPayer to $actualPayee",
        amount = amount,
        paidBy = actualPayer,
        date = "Today",
        splitAmong = listOf(actualPayee),
        currency = currency,
        splitMode = "EQUAL",
        memberSplits = emptyMap(),
        category = ExpenseCategories.SETTLEMENT,
        updatedAt = System.currentTimeMillis()
    )

    if (requiresApproval) {
        val payload = kotlinx.serialization.json.Json.encodeToString(GroupExpense.serializer(), settlementExpense)
        // The payee must be addressable by a real email, or the request could
        // never be delivered or approved — in that case record it directly.
        // Paired by member name, never by list position: members and
        // memberEmails differ in length and order (see GroupMemberEmails).
        val payeeRowIndex = group.members.indexOfFirst { it.trim() == actualPayee.trim() }
        val payeeEmail = (if (payeeRowIndex >= 0) {
            com.finance.splitup.data.GroupIdentity.emailOf(group, actualPayee, payeeRowIndex)
        } else {
            com.finance.splitup.data.GroupMemberEmails.of(group, actualPayee)
        }).takeIf { it.contains('@') }

        if (payeeEmail == null) {
            addGroupExpense(
                groupId = group.id,
                title = settlementExpense.title,
                amount = settlementExpense.amount,
                paidBy = settlementExpense.paidBy,
                splitAmong = settlementExpense.splitAmong,
                date = settlementExpense.date,
                currency = settlementExpense.currency,
                splitMode = settlementExpense.splitMode,
                memberSplits = settlementExpense.memberSplits,
                category = settlementExpense.category,
                skipApproval = true
            )
            onResult(false)
            return
        }

        createApprovalRequest(
            group = group,
            targetId = settlementExpense.id,
            requestType = "SETTLEMENT_RECORD",
            ownerName = actualPayee,
            ownerEmail = payeeEmail,
            payloadJson = payload
        )
        onResult(true)
    } else {
        addGroupExpense(
            groupId = group.id,
            title = settlementExpense.title,
            amount = settlementExpense.amount,
            paidBy = settlementExpense.paidBy,
            splitAmong = settlementExpense.splitAmong,
            date = settlementExpense.date,
            currency = settlementExpense.currency,
            splitMode = settlementExpense.splitMode,
            memberSplits = settlementExpense.memberSplits,
            category = settlementExpense.category,
            skipApproval = true
        )
        onResult(false)
    }
}

/** Whether an existing approval request targets the same underlying
 *  change. Expense edits/deletes share one target id per expense, so id
 *  equality suffices; a settlement's target id is a fresh UUID on every
 *  attempt, so the payload CONTENT (ignoring the generated id) is
 *  compared instead — repeated submits/undos no longer stack duplicate
 *  requests on the owner. */
private fun FinanceViewModel.sameApprovalTarget(
    existing: com.finance.splitup.data.db.GroupApprovalRequestEntity,
    targetId: String,
    requestType: String,
    payloadJson: String
): Boolean {
    if (requestType != "SETTLEMENT_RECORD") return existing.targetId == targetId
    return try {
        val a = kotlinx.serialization.json.Json.decodeFromString(GroupExpense.serializer(), existing.payloadJson).copy(id = "")
        val b = kotlinx.serialization.json.Json.decodeFromString(GroupExpense.serializer(), payloadJson).copy(id = "")
        a == b
    } catch (_: Exception) {
        false
    }
}

fun FinanceViewModel.createApprovalRequest(
    group: Group,
    targetId: String,
    requestType: String,
    ownerName: String,
    ownerEmail: String,
    payloadJson: String
) {
    viewModelScope.launch {
        val requesterEmail = currentUserEmail.trim().lowercase()

        // One pending request per (group, request type, requester, change).
        // Retrying an unchanged request is a no-op; retrying after editing
        // replaces the payload so the owner always sees ONE current request.
        var existingId: String? = null
        var isUpdate = false
        if (repository != null) {
            val existing = repository.getAllApprovalRequests().firstOrNull { req ->
                req.status == "PENDING" &&
                        req.groupId == group.id &&
                        req.requestType == requestType &&
                        (req.requestedByEmail.isBlank() || req.requestedByEmail == requesterEmail) &&
                        sameApprovalTarget(req, targetId, requestType, payloadJson)
            }
            // Retrying an unchanged request must be a pure no-op. The
            // supersede-withdraw below used to run BEFORE this check with
            // an always-empty exclude list, so the "already pending" path
            // actually WITHDREW the pending request it reported as pending.
            if (existing != null && existing.payloadJson == payloadJson) {
                val pendingFallback = when (requestType) {
                    "EXPENSE_EDIT" -> "Your edit request in '%1\$s' is already awaiting approval from %2\$s."
                    "EXPENSE_DELETE" -> "Your delete request in '%1\$s' is already awaiting approval from %2\$s."
                    "SETTLEMENT_RECORD" -> "Your settlement request in '%1\$s' is already awaiting approval from %2\$s."
                    else -> "Your request in '%1\$s' is already awaiting approval from %2\$s."
                }
                postSystemNotification(
                    appString(R.string.notify_request_pending_title, fallback = "Already Pending"),
                    appString(
                        pendingRequestBodyRes(requestType),
                        group.name, ownerName,
                        fallback = pendingFallback
                    ),
                    CHANNEL_GROUP_ACTIVITY
                )
                return@launch
            }
            existingId = existing?.id
            isUpdate = existing != null
            // This request supersedes the requester's OTHER pending
            // requests for the same expense (e.g. a delete request that is
            // now an edit request). The one being replaced/kept is spared.
            withdrawPendingRequests(
                group, targetId,
                requestedByEmail = requesterEmail,
                excludeIds = listOfNotNull(existingId)
            )
        }

        val req = com.finance.splitup.data.db.GroupApprovalRequestEntity(
            id = existingId ?: java.util.UUID.randomUUID().toString(),
            groupId = group.id,
            groupName = group.name,
            targetId = targetId,
            requestType = requestType,
            requestedBy = currentUserName,
            requestedByEmail = requesterEmail,
            ownerName = ownerName,
            ownerEmail = ownerEmail.trim().lowercase(),
            payloadJson = payloadJson,
            status = "PENDING",
            timestamp = System.currentTimeMillis()
        )
        if (repository != null) {
            repository.upsertApprovalRequest(req)
        }
        com.finance.splitup.data.CloudSyncApprovals.syncApprovalRequestToCloud(req)
        // Always one push per change — a replaced payload announces the
        // update instead of stacking a second request notification.
        com.finance.splitup.data.CloudSyncApprovals.sendGroupActivityNotification(
            group = group,
            title = if (isUpdate) {
                appString(R.string.approval_request_updated_title, group.name, fallback = "Request Updated • %1\$s")
            } else {
                appString(R.string.dashboard_approval_needed, group.name, fallback = "Approval Needed • %1\$s")
            },
            body = if (isUpdate) {
                appString(
                    R.string.approval_request_updated_body,
                    currentUserName, requestLabel(requestType), group.name,
                    fallback = "%1\$s updated their %2\$s request in '%3\$s'."
                )
            } else {
                val bodyRes = when (requestType) {
                    "EXPENSE_EDIT" -> R.string.approval_needed_body_edit
                    "EXPENSE_DELETE" -> R.string.approval_needed_body_delete
                    else -> R.string.approval_needed_body_settlement
                }
                val bodyFallback = when (requestType) {
                    "EXPENSE_EDIT" -> "%1\$s requested to edit an expense in '%2\$s'"
                    "EXPENSE_DELETE" -> "%1\$s requested to delete an expense in '%2\$s'"
                    else -> "%1\$s requested to record a settlement in '%2\$s'"
                }
                appString(bodyRes, currentUserName, group.name, fallback = bodyFallback)
            },
            requestId = req.id,
            targetEmail = ownerEmail,
            targetName = ownerName,
            requestType = requestType,
            targetId = targetId,
            payloadJson = payloadJson
        )
        val msgTitle = if (requestType == "SETTLEMENT_RECORD") "Settlement Approval Requested" else "Approval Request Sent"
        val msgBody = when (requestType) {
            "SETTLEMENT_RECORD" -> "Your recorded settlement payment in '${group.name}' was sent to $ownerName for approval."
            "EXPENSE_EDIT" -> if (isUpdate) "Your updated expense in '${group.name}' replaced the earlier pending request for $ownerName." else "Your edited expense in '${group.name}' was sent to $ownerName for approval."
            "EXPENSE_DELETE" -> if (isUpdate) "Your delete request in '${group.name}' was renewed for $ownerName." else "Your request to delete expense in '${group.name}' was sent to $ownerName for approval."
            else -> "Your request in '${group.name}' was sent to $ownerName for approval."
        }
        postSystemNotification(msgTitle, msgBody, CHANNEL_GROUP_ACTIVITY)
    }
}


fun FinanceViewModel.approveGroupRequest(request: com.finance.splitup.data.db.GroupApprovalRequestEntity) {
    viewModelScope.launch {
        var applyFailed = false
        when (request.requestType) {
            "SETTLEMENT_RECORD" -> {
                try {
                    val settlementExpense = kotlinx.serialization.json.Json.decodeFromString(GroupExpense.serializer(), request.payloadJson)
                    val group = groups.value.find { it.id == request.groupId } ?: repository?.getGroupById(request.groupId)
                    if (group != null) {
                        val updatedExpenses = listOf(settlementExpense) + group.expenses.filter { it.id != settlementExpense.id }
                        val updatedGroup = group.copy(
                            expenses = updatedExpenses,
                            updatedAt = System.currentTimeMillis()
                        )
                        if (repository != null) {
                            repository.insertGroup(updatedGroup)
                            com.finance.splitup.data.CloudSyncManager.syncGroupToCloud(updatedGroup, repository, getApplication())
                        } else {
                            _groupsFallback.update { current ->
                                current.map { if (it.id == group.id) updatedGroup else it }
                            }
                        }
                        val symbol = Currencies.getSymbol(settlementExpense.currency)
                        val amtFormatted = com.finance.splitup.data.LocaleFormats.fixed2(settlementExpense.amount)
                        logActivity(group.id, request.ownerName, "EXPENSE_ADDED", "Approved settlement of $symbol$amtFormatted from ${request.requestedBy}", referenceId = settlementExpense.id)
                    }
                } catch (e: Exception) {
                    com.finance.splitup.data.AppLog.e("FinanceViewModel", "Failed to apply approved settlement for ${request.id}", e)
                    applyFailed = true
                }
            }
            "EXPENSE_DELETE" -> {
                val group = groups.value.find { it.id == request.groupId } ?: repository?.getGroupById(request.groupId)
                if (group != null) {
                    val updatedGroup = group.copy(
                        expenses = group.expenses.filter { it.id != request.targetId },
                        // Tombstone so the cloud merge never resurrects it.
                        deletedExpenseIds = (group.deletedExpenseIds + request.targetId).distinct(),
                        updatedAt = System.currentTimeMillis()
                    )
                    if (repository != null) {
                        repository.insertGroup(updatedGroup)
                        com.finance.splitup.data.CloudSyncManager.syncGroupToCloud(updatedGroup, repository, getApplication())
                    } else {
                        _groupsFallback.update { current ->
                            current.map { if (it.id == group.id) updatedGroup else it }
                        }
                    }
                    com.finance.splitup.data.CloudSyncManager.deleteGroupExpenseFromCloud(request.groupId, request.targetId)
                }
            }
            "EXPENSE_EDIT", "EXPENSE_ADD" -> {
                try {
                    val editedExpense = kotlinx.serialization.json.Json.decodeFromString(GroupExpense.serializer(), request.payloadJson)
                    val group = groups.value.find { it.id == request.groupId } ?: repository?.getGroupById(request.groupId)
                    if (group != null) {
                        // Approval is the latest intent — re-stamp at apply
                        // time so the sync merge treats it as newest.
                        val stampedEdit = editedExpense.copy(updatedAt = System.currentTimeMillis())
                        val updatedExpenses = if (group.expenses.any { it.id == stampedEdit.id }) {
                            group.expenses.map { if (it.id == stampedEdit.id) stampedEdit else it }
                        } else {
                            listOf(stampedEdit) + group.expenses
                        }
                        val updatedGroup = group.copy(
                            expenses = updatedExpenses,
                            updatedAt = System.currentTimeMillis()
                        )
                        if (request.requestType == "EXPENSE_ADD") {
                            logActivity(group.id, request.requestedBy, "EXPENSE_ADDED", "Approved new expense '${stampedEdit.title}'", referenceId = stampedEdit.id)
                        }
                        if (repository != null) {
                            repository.insertGroup(updatedGroup)
                            com.finance.splitup.data.CloudSyncManager.syncGroupToCloud(updatedGroup, repository, getApplication())
                        } else {
                            _groupsFallback.update { current ->
                                current.map { if (it.id == group.id) updatedGroup else it }
                            }
                        }
                    }
                } catch (e: Exception) {
                    com.finance.splitup.data.AppLog.e("FinanceViewModel", "Failed to apply approved edit for ${request.id}", e)
                    applyFailed = true
                }
            }
            "MEMBER_REMOVE" -> {
                val group = groups.value.find { it.id == request.groupId }
                if (group != null) {
                    val updatedMembers = group.members.filter { !it.equals(request.targetId, ignoreCase = true) }
                    val updatedPending = group.pendingMembers.filter { !it.equals(request.targetId, ignoreCase = true) }
                    val removedKeys = (group.removedMemberKeys + request.targetId.trim().lowercase())
                        .filter { it.isNotEmpty() }.distinct()
                    val updatedGroup = group.copy(
                        members = updatedMembers,
                        pendingMembers = updatedPending,
                        removedMemberKeys = removedKeys.takeLast(100),
                        updatedAt = System.currentTimeMillis()
                    )
                    if (repository != null) {
                        repository.insertGroup(updatedGroup)
                        com.finance.splitup.data.CloudSyncManager.syncGroupToCloud(updatedGroup, repository, getApplication())
                    } else {
                        _groupsFallback.update { current ->
                            current.map { if (it.id == group.id) updatedGroup else it }
                        }
                    }
                }
            }
        }
        if (applyFailed) {
            // The change could not be decoded/applied — do NOT mark the request
            // approved (that used to make the change vanish silently).
            if (repository != null) {
                repository.updateApprovalRequestStatus(request.id, "FAILED")
            }
            _pendingApprovalRequestsFallback.update { current -> current.filter { it.id != request.id } }
            com.finance.splitup.data.CloudSyncApprovals.updateApprovalRequestStatusInCloud(request.id, "FAILED")
            postSystemNotification(
                appString(R.string.service_approval_failed_title, fallback = "Request could not be applied"),
                appString(
                    R.string.notify_request_failed_body,
                    request.requestedBy, requestLabel(request.requestType), request.groupName,
                    fallback = "%1\$s's %2\$s in '%3\$s' failed to apply."
                ),
                CHANNEL_GROUP_ACTIVITY,
                groupId = request.groupId
            )
            return@launch
        }
        if (repository != null) {
            repository.updateApprovalRequestStatus(request.id, "APPROVED")
        }
        _pendingApprovalRequestsFallback.update { current -> current.filter { it.id != request.id } }
        com.finance.splitup.data.CloudSyncApprovals.updateApprovalRequestStatusInCloud(request.id, "APPROVED")
        val isSettlement = request.requestType == "SETTLEMENT_RECORD"
        val notifTitle = if (isSettlement) {
            appString(R.string.notify_settlement_approved_title, fallback = "Settlement Approved!")
        } else {
            appString(R.string.service_approval_approved_title, fallback = "Request Approved!")
        }
        val notifMsg = if (isSettlement) {
            appString(
                R.string.notify_settlement_approved_body,
                request.requestedBy, request.groupName,
                fallback = "Approved settlement payment from %1\$s in '%2\$s'"
            )
        } else {
            appString(
                R.string.service_approval_approved_body,
                request.requestedBy, request.groupName,
                fallback = "Approved %1\$s's request in '%2\$s'"
            )
        }
        postSystemNotification(notifTitle, notifMsg, CHANNEL_GROUP_ACTIVITY, groupId = request.groupId)
        val group = groups.value.find { it.id == request.groupId }
        if (group != null) {
            // The approved change is now applied — any other pending
            // requests for the same expense are obsolete.
            withdrawPendingRequests(group, request.targetId, excludeIds = listOf(request.id))
            // Tell the REQUESTER their change has gone through — a group
            // broadcast can miss them entirely.
            com.finance.splitup.data.CloudSyncApprovals.sendGroupActivityNotification(
                group,
                appString(R.string.service_approval_approved_title, fallback = "Request Approved!"),
                appString(
                    R.string.notify_requester_approved_body,
                    request.ownerName, requesterLabel(request.requestType), request.groupName,
                    fallback = "%1\$s approved your %2\$s in '%3\$s'."
                ),
                targetEmail = request.requestedByEmail.ifBlank { null },
                targetName = request.requestedBy
            )
        }
    }
}

fun FinanceViewModel.rejectGroupRequest(request: com.finance.splitup.data.db.GroupApprovalRequestEntity) {
    viewModelScope.launch {
        if (repository != null) {
            repository.updateApprovalRequestStatus(request.id, "REJECTED")
        }
        _pendingApprovalRequestsFallback.update { current -> current.filter { it.id != request.id } }
        com.finance.splitup.data.CloudSyncApprovals.updateApprovalRequestStatusInCloud(request.id, "REJECTED")
        val isSettlement = request.requestType == "SETTLEMENT_RECORD"
        val notifTitle = if (isSettlement) {
            appString(R.string.notify_settlement_declined_title, fallback = "Settlement Declined")
        } else {
            appString(R.string.service_approval_declined_title, fallback = "Request Declined")
        }
        val notifMsg = if (isSettlement) {
            appString(
                R.string.notify_settlement_declined_body,
                request.requestedBy, request.groupName,
                fallback = "Declined settlement payment from %1\$s in '%2\$s'"
            )
        } else {
            appString(
                R.string.service_approval_declined_body,
                request.requestedBy, request.groupName,
                fallback = "Declined %1\$s's request in '%2\$s'"
            )
        }
        postSystemNotification(notifTitle, notifMsg, CHANNEL_GROUP_ACTIVITY, groupId = request.groupId)
        val group = groups.value.find { it.id == request.groupId }
        if (group != null) {
            // Tell the REQUESTER their request was declined.
            com.finance.splitup.data.CloudSyncApprovals.sendGroupActivityNotification(
                group,
                appString(R.string.service_approval_declined_title, fallback = "Request Declined"),
                appString(
                    R.string.notify_requester_declined_body,
                    request.ownerName, requesterLabel(request.requestType), request.groupName,
                    fallback = "%1\$s declined your %2\$s in '%3\$s'."
                ),
                targetEmail = request.requestedByEmail.ifBlank { null },
                targetName = request.requestedBy
            )
        }
    }
}

/** Catch-up fetch of this group's approval requests straight from the
 *  cloud, so the required approver always sees pending requests on the
 *  group page even if the realtime notification and the global poll both
 *  missed them. Runs when the group page is opened.
 *
 *  Also reconciles MY OWN sent requests: a decision taken on another
 *  device (approve/decline) must clear the "awaiting approval" note and
 *  the ⏳ badge here, and an APPROVED change must land in the local group
 *  at once — otherwise the requester keeps seeing the stale card until a
 *  full app restart pulls the group again. */
fun FinanceViewModel.refreshGroupApprovalRequests(groupId: String) {
    if (repository == null) return // guests have no approvals
    viewModelScope.launch {
        try {
            com.finance.splitup.data.CloudSyncApprovals.fetchGroupApprovalRequestsFromCloud(groupId, repository)
        } catch (e: Exception) {
            com.finance.splitup.data.AppLog.e("FinanceViewModel", "Group approval catch-up failed for $groupId", e)
        }
        reconcileMyDecidedRequestsInGroup(groupId)
    }
}

/** Applies a decision that was made on ANOTHER device to this (requester)
 *  device: updates the local request row, applies an APPROVED change to the
 *  local group, and drops the row from the pending fallback list so the UI
 *  recomposes without an app restart. Safe to call for any request id. */
fun FinanceViewModel.applyApprovalDecisionLocally(requestId: String, status: String) {
    if (requestId.isBlank()) return
    viewModelScope.launch {
        val local = repository?.getApprovalRequestById(requestId)
            ?: _pendingApprovalRequestsFallback.value.firstOrNull { it.id == requestId }
            ?: return@launch
        if (local.status == status) return@launch
        if (status == "APPROVED") applyApprovedPayloadLocally(local)
        if (repository != null) {
            repository.upsertApprovalRequest(local.copy(status = status))
        }
        _pendingApprovalRequestsFallback.update { current -> current.filter { it.id != requestId } }
    }
}

/** Pulls the cloud status of my own requests in one group and applies any
 *  decision that the local row has not seen yet. Constrained by
 *  requestedByEmail, which firestore.rules allows the sender to read. */
internal suspend fun FinanceViewModel.reconcileMyDecidedRequestsInGroup(groupId: String) {
    if (repository == null) return
    val db = com.finance.splitup.data.CloudSyncManager.firestore ?: return
    val email = (com.finance.splitup.data.CloudSyncManager.auth?.currentUser?.email ?: "")
        .lowercase().trim()
    if (email.isBlank()) return
    val docs = try {
        withTimeout(8_000L) {
            db.collection("approval_requests")
                .whereEqualTo("groupId", groupId)
                .whereEqualTo("requestedByEmail", email)
                .get()
                .await()
        }
    } catch (e: Exception) {
        com.finance.splitup.data.AppLog.w("FinanceViewModel", "My approval decision reconcile failed for $groupId", e)
        return
    }
    for (doc in docs.documents) {
        val remote = try {
            doc.toObject(com.finance.splitup.data.db.GroupApprovalRequestEntity::class.java)
        } catch (_: Exception) {
            null
        } ?: continue
        if (remote.status == "PENDING") continue
        val local = repository.getApprovalRequestById(remote.id) ?: continue
        if (local.status != "PENDING") continue
        if (remote.status == "APPROVED") applyApprovedPayloadLocally(local)
        repository.upsertApprovalRequest(local.copy(status = remote.status))
        _pendingApprovalRequestsFallback.update { current -> current.filter { it.id != remote.id } }
    }
}

/** Writes the approved change into the local group right away (same rules
 *  as the approver's apply step), so the requester's expense card, totals
 *  and settlement rows match the decision before the next group sync. */
private suspend fun FinanceViewModel.applyApprovedPayloadLocally(
    request: com.finance.splitup.data.db.GroupApprovalRequestEntity
) {
    val group = groups.value.find { it.id == request.groupId }
        ?: repository?.getGroupById(request.groupId)
        ?: return
    val updated: Group = when (request.requestType) {
        "EXPENSE_EDIT", "EXPENSE_ADD" -> {
            val decoded = try {
                kotlinx.serialization.json.Json.decodeFromString(GroupExpense.serializer(), request.payloadJson)
            } catch (_: Exception) {
                return
            }
            val stamped = decoded.copy(updatedAt = System.currentTimeMillis())
            val expenses = if (group.expenses.any { it.id == stamped.id }) {
                group.expenses.map { if (it.id == stamped.id) stamped else it }
            } else {
                listOf(stamped) + group.expenses
            }
            group.copy(expenses = expenses, updatedAt = System.currentTimeMillis())
        }
        "EXPENSE_DELETE" -> group.copy(
            expenses = group.expenses.filter { it.id != request.targetId },
            deletedExpenseIds = (group.deletedExpenseIds + request.targetId).distinct(),
            updatedAt = System.currentTimeMillis()
        )
        "SETTLEMENT_RECORD" -> {
            val decoded = try {
                kotlinx.serialization.json.Json.decodeFromString(GroupExpense.serializer(), request.payloadJson)
            } catch (_: Exception) {
                return
            }
            if (group.expenses.any { it.id == decoded.id }) return
            group.copy(
                expenses = listOf(decoded) + group.expenses,
                updatedAt = System.currentTimeMillis()
            )
        }
        else -> return
    }
    if (repository != null) {
        repository.insertGroup(updated)
        com.finance.splitup.data.CloudSyncManager.syncGroupToCloud(updated, repository, getApplication())
    } else {
        _groupsFallback.update { current ->
            current.map { if (it.id == updated.id) updated else it }
        }
    }
}


fun FinanceViewModel.sendSampleApprovalRequest(groupId: String? = null, requestType: String = "EXPENSE_EDIT") {
    viewModelScope.launch {
        var targetGroup = groups.value.find { it.id == groupId } ?: groups.value.firstOrNull()
        if (targetGroup == null) {
            val newGroup = Group(
                name = "Sample Trip",
                type = "Trip",
                members = listOf("You", "Alice", "Bob"),
                requireApproval = true
            )
            if (repository != null) {
                repository.insertGroup(newGroup)
            }
            _groupsFallback.update { listOf(newGroup) + it }
            targetGroup = newGroup
        }

        val sampleExpense = targetGroup.expenses.firstOrNull() ?: GroupExpense(
            title = "Dinner & Drinks",
            amount = 90.0,
            paidBy = "You",
            date = "Today",
            splitAmong = listOf("You", "Alice", "Bob"),
            currency = Currencies.EUR
        )

        val editedExpense = sampleExpense.copy(
            title = "${sampleExpense.title} (Edited)",
            amount = sampleExpense.amount + 30.0
        )
        val payloadJson = kotlinx.serialization.json.Json.encodeToString(GroupExpense.serializer(), editedExpense)

        val req = com.finance.splitup.data.db.GroupApprovalRequestEntity(
            id = "sample_req_${System.currentTimeMillis()}",
            groupId = targetGroup.id,
            groupName = targetGroup.name,
            targetId = sampleExpense.id,
            requestType = requestType,
            requestedBy = "Alice",
            requestedByEmail = "alice@example.com",
            ownerName = currentUserName,
            ownerEmail = currentUserEmail.ifBlank { "You" },
            payloadJson = payloadJson,
            status = "PENDING",
            timestamp = System.currentTimeMillis()
        )

        if (repository != null) {
            try {
                repository.upsertApprovalRequest(req)
            } catch (_: Exception) {}
        }
        _pendingApprovalRequestsFallback.update { current -> listOf(req) + current.filter { it.id != req.id } }
        com.finance.splitup.data.CloudSyncApprovals.syncApprovalRequestToCloud(req)
        postSystemNotification(
            "Approval Needed • ${targetGroup.name}",
            "Alice requested to edit expense '${sampleExpense.title}' to €${com.finance.splitup.data.LocaleFormats.fixed2(editedExpense.amount)}",
            CHANNEL_GROUP_ACTIVITY,
            groupId = targetGroup.id,
            requestId = req.id
        )
    }
}
