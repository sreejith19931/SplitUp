package com.finance.splitup.data

import com.finance.splitup.data.db.GroupApprovalRequestEntity
import kotlinx.serialization.json.Json
import com.finance.splitup.domain.MoneyMath
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tests for the already-applied reconciliation predicate used by
 *  CloudSyncApprovals: a PENDING request whose change is already reflected in
 *  the group must be auto-approved instead of showing a (double-apply) card. */
class ApprovalReconcileTest {

    private fun exp(
        id: String, title: String, amount: Double, paidBy: String = "A",
        updatedAt: Long = 0L, currency: String = "EUR"
    ) = GroupExpense(
        id = id, title = title, amount = amount, paidBy = paidBy, date = "Today",
        splitAmong = listOf("A", "B"), currency = currency, updatedAt = updatedAt
    )

    private fun req(type: String, payloadJson: String, targetId: String = "e1") =
        GroupApprovalRequestEntity(
            id = "r1", groupId = "g1", groupName = "G", targetId = targetId,
            requestType = type, requestedBy = "B", requestedByEmail = "b@x.com",
            ownerName = "A", ownerEmail = "a@x.com", payloadJson = payloadJson,
            status = "PENDING", timestamp = 0L
        )

    @Test
    fun `settlement already recorded matches payload`() {
        val payload = exp("e1", "Payment: B to A", 10.0, paidBy = "B", updatedAt = 555L)
        val stored = exp("e1", "Payment: B to A", 10.0, paidBy = "B", updatedAt = 999L)
        val json = Json.encodeToString(GroupExpense.serializer(), payload)
        assertTrue(CloudSyncApprovals.sameExpenseIgnoringVolatile(payload, stored))
    }

    @Test
    fun `different amount does not match`() {
        val a = exp("e1", "Dinner", 10.0)
        val b = exp("e1", "Dinner", 12.0)
        assertFalse(CloudSyncApprovals.sameExpenseIgnoringVolatile(a, b))
    }

    @Test
    fun `split membership difference does not match`() {
        val a = exp("e1", "Dinner", 10.0).copy(splitAmong = listOf("A", "B"))
        val b = exp("e1", "Dinner", 10.0).copy(splitAmong = listOf("A", "B", "C"))
        assertFalse(CloudSyncApprovals.sameExpenseIgnoringVolatile(a, b))
    }

    @Test
    fun `edit matching stored content matches with different updatedAt`() {
        val payload = exp("e1", "Dinner (edited)", 15.0, updatedAt = 42L)
        val stored = exp("e1", "Dinner (edited)", 15.0, updatedAt = MoneyMath.toMinorUnits(1.0) * 999)
        assertTrue(CloudSyncApprovals.sameExpenseIgnoringVolatile(payload, stored))
    }

    @Test
    fun `receiptUrl difference is ignored (filled by uploader)`() {
        val payload = exp("e1", "Dinner", 10.0)
        val stored = exp("e1", "Dinner", 10.0).copy(receiptUrl = "https://storage/example.jpg")
        assertTrue(CloudSyncApprovals.sameExpenseIgnoringVolatile(payload, stored))
    }

    @Test
    fun `paidBy difference does not match`() {
        val a = exp("e1", "Dinner", 10.0, paidBy = "A")
        val b = exp("e1", "Dinner", 10.0, paidBy = "B")
        assertFalse(CloudSyncApprovals.sameExpenseIgnoringVolatile(a, b))
    }
}
