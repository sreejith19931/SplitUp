package com.finance.splitup.data

import java.util.Locale

/** Builds the exact, human-readable change details for a pending approval
 *  request, so the approver sees precisely what will change before deciding.
 *
 *  The diff is computed at review time: the request's payload holds the
 *  proposed expense, and the approver's own copy of the group holds the
 *  current one — no schema change needed.
 */
object ApprovalChangeFormatter {

    private fun money(currency: String, amount: Double): String {
        val sym = Currencies.getSymbol(currency)
        return "$sym${String.format(Locale.US, "%.2f", amount)}"
    }

    private fun names(list: List<String>): String =
        list.filter { it.isNotBlank() }.joinToString(", ").ifBlank { "—" }

    /** Lines describing exactly what the requested action would change.
     *  Empty list means nothing better than the generic summary is available. */
    fun changeLines(request: com.finance.splitup.data.db.GroupApprovalRequestEntity, group: Group?): List<String> {
        return try {
            when (request.requestType) {
                "EXPENSE_EDIT", "EXPENSE_ADD" -> expenseChangeLines(request, group)
                "EXPENSE_DELETE" -> deleteChangeLines(request, group)
                "SETTLEMENT_RECORD" -> settlementLines(request)
                "MEMBER_REMOVE" -> memberRemoveLines(request)
                else -> emptyList()
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun decodeExpense(request: com.finance.splitup.data.db.GroupApprovalRequestEntity): GroupExpense? =
        try {
            kotlinx.serialization.json.Json.decodeFromString(GroupExpense.serializer(), request.payloadJson)
        } catch (_: Exception) {
            null
        }

    private fun expenseChangeLines(
        request: com.finance.splitup.data.db.GroupApprovalRequestEntity,
        group: Group?
    ): List<String> {
        val proposed = decodeExpense(request) ?: return emptyList()
        val current = group?.expenses?.find { it.id == proposed.id }
        if (current == null) {
            return listOf(
                "New expense: '${proposed.title}' — ${money(proposed.currency, proposed.amount)}, paid by ${proposed.paidBy.ifBlank { "—" }}, ${proposed.date}, split among ${names(proposed.splitAmong)}"
            )
        }
        val lines = mutableListOf<String>()
        if (!current.title.equals(proposed.title, ignoreCase = false)) {
            lines += "Title: '${current.title}' → '${proposed.title}'"
        }
        if (kotlin.math.abs(current.amount - proposed.amount) > 0.005) {
            lines += "Amount: ${money(current.currency, current.amount)} → ${money(proposed.currency, proposed.amount)}"
        }
        if (!current.paidBy.equals(proposed.paidBy, ignoreCase = true)) {
            lines += "Paid by: ${current.paidBy.ifBlank { "—" }} → ${proposed.paidBy.ifBlank { "—" }}"
        }
        if (!current.date.equals(proposed.date, ignoreCase = true)) {
            lines += "Date: ${current.date} → ${proposed.date}"
        }
        if (current.splitAmong.toSet() != proposed.splitAmong.toSet()) {
            lines += "Split among: ${names(current.splitAmong)} → ${names(proposed.splitAmong)}"
        }
        if (!current.category.equals(proposed.category, ignoreCase = true)) {
            lines += "Category: ${current.category} → ${proposed.category}"
        }
        if (lines.isEmpty()) {
            lines += "Expense already matches this request (nothing left to change)."
        }
        return lines
    }

    private fun deleteChangeLines(
        request: com.finance.splitup.data.db.GroupApprovalRequestEntity,
        group: Group?
    ): List<String> {
        val targetId = request.payloadJson.trim().removeSurrounding("\"")
        val current = group?.expenses?.find { it.id == request.targetId || it.id == targetId }
        return if (current != null) {
            listOf(
                "Deletes '${current.title}' — ${money(current.currency, current.amount)}, paid by ${current.paidBy.ifBlank { "—" }}, ${current.date}"
            )
        } else {
            listOf("Deletes an expense that is no longer in the group (may already be removed).")
        }
    }

    private fun settlementLines(request: com.finance.splitup.data.db.GroupApprovalRequestEntity): List<String> {
        val settlement = decodeExpense(request) ?: return emptyList()
        val payer = settlement.paidBy.ifBlank { request.requestedBy }
        val payee = settlement.splitAmong.firstOrNull()?.ifBlank { request.ownerName } ?: request.ownerName
        return listOf(
            "Records a payment of ${money(settlement.currency, settlement.amount)} from $payer to $payee, ${settlement.date}."
        )
    }

    private fun memberRemoveLines(request: com.finance.splitup.data.db.GroupApprovalRequestEntity): List<String> {
        val member = request.payloadJson.trim().removeSurrounding("\"")
        if (member.isBlank() || member.startsWith("{")) return emptyList()
        return listOf("Removes member '$member' from '${request.groupName}'.")
    }
}
