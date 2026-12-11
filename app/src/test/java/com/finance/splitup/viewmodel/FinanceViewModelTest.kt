package com.finance.splitup.viewmodel

import com.finance.splitup.data.Currencies
import com.finance.splitup.data.ExpenseCategories
import com.finance.splitup.data.Group
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FinanceViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun testGroupExpenseAndSettlementCalculation() {
        val viewModel = FinanceViewModel()

        // Create a new group
        viewModel.addGroup("Test Trip", "Trip", listOf("Alice", "Bob"))
        val group = viewModel.groups.value.first { it.name == "Test Trip" }

        // Add expense paid by You, split among You, Alice, Bob
        viewModel.addGroupExpense(
            groupId = group.id,
            title = "Dinner",
            amount = 90.0,
            paidBy = "You",
            splitAmong = listOf("You", "Alice", "Bob"),
            date = "Today"
        )

        val updatedGroup = viewModel.groups.value.first { it.id == group.id }
        val netBalances = viewModel.calculateNetBalances(updatedGroup)

        assertEquals(60.0, netBalances["You"] ?: 0.0, 0.01)
        assertEquals(-30.0, netBalances["Alice"] ?: 0.0, 0.01)
        assertEquals(-30.0, netBalances["Bob"] ?: 0.0, 0.01)

        val settlements = viewModel.calculateSettlements(updatedGroup)
        assertTrue(settlements.isNotEmpty())

        val expenseIdToDelete = updatedGroup.expenses.first().id
        viewModel.deleteGroupExpense(group.id, expenseIdToDelete)

        val groupAfterDelete = viewModel.groups.value.first { it.id == group.id }
        assertTrue(groupAfterDelete.expenses.none { it.id == expenseIdToDelete })
    }

    @Test
    fun testNonEvenSplitRounding() {
        val viewModel = FinanceViewModel()
        viewModel.addGroup("Trio Group", "Dinner", listOf("Alice", "Bob"))
        val group = viewModel.groups.value.first { it.name == "Trio Group" }

        viewModel.addGroupExpense(
            groupId = group.id,
            title = "Pizza",
            amount = 10.0,
            paidBy = "You",
            splitAmong = listOf("You", "Alice", "Bob"),
            date = "Today"
        )

        val updatedGroup = viewModel.groups.value.first { it.id == group.id }
        val netBalances = viewModel.calculateNetBalances(updatedGroup)

        // 10.0 / 3 = 3.3333333333333335 -> rounded share 3.33
        // You paid 10.0, share 3.33 -> net balance 6.67
        assertEquals(6.67, netBalances["You"] ?: 0.0, 0.01)
        assertEquals(-3.33, netBalances["Alice"] ?: 0.0, 0.01)
        assertEquals(-3.33, netBalances["Bob"] ?: 0.0, 0.01)
    }

    @Test
    fun testMemberNameNormalizationAndCaseMatching() {
        val viewModel = FinanceViewModel()
        viewModel.addGroup("Cabin Trip", "Trip", listOf("Alice"))
        val group = viewModel.groups.value.first { it.name == "Cabin Trip" }

        viewModel.addGroupExpense(
            groupId = group.id,
            title = "Groceries",
            amount = 50.0,
            paidBy = "alice ",
            splitAmong = listOf("You", "ALICE"),
            date = "Today"
        )

        val updatedGroup = viewModel.groups.value.first { it.id == group.id }
        val netBalances = viewModel.calculateNetBalances(updatedGroup)

        assertEquals(-25.0, netBalances["You"] ?: 0.0, 0.01)
        assertEquals(25.0, netBalances["Alice"] ?: 0.0, 0.01)
    }

    @Test
    fun testUpdateGroupRealignsMemberEmails() {
        val viewModel = FinanceViewModel()
        viewModel.addGroup(
            "AlignTrip", "Trip",
            listOf("Alice", "Bob"),
            memberEmails = listOf("you@x.com", "alice@x.com", "bob@x.com")
        )
        val group = viewModel.groups.value.first { it.name == "AlignTrip" }
        assertEquals(listOf("You", "Alice", "Bob"), group.members)
        assertEquals(listOf("you@x.com", "alice@x.com", "bob@x.com"), group.memberEmails)

        // Reorder members via the edit dialog path: each email must still belong
        // to its owner BY NAME. The order of the stored list carries no meaning
        // (see GroupMemberEmails), so the pairing is what gets asserted.
        viewModel.updateGroup(group.id, group.name, group.type, listOf("Bob", "You", "Alice"))
        val reordered = viewModel.groups.value.first { it.id == group.id }
        val paired = com.finance.splitup.data.GroupMemberEmails.byMember(reordered)
        assertEquals("bob@x.com", paired["Bob"])
        assertEquals("you@x.com", paired["You"])
        assertEquals("alice@x.com", paired["Alice"])

        // Removing a member drops their email; the others keep theirs.
        viewModel.updateGroup(reordered.id, reordered.name, reordered.type, listOf("You", "Alice"))
        val shrunk = viewModel.groups.value.first { it.id == group.id }
        assertEquals(listOf("You", "Alice"), shrunk.members)
        assertFalse(shrunk.memberEmails.contains("bob@x.com"))
        assertEquals("alice@x.com", com.finance.splitup.data.GroupMemberEmails.of(shrunk, "Alice"))
        assertEquals("you@x.com", com.finance.splitup.data.GroupMemberEmails.of(shrunk, "You"))
    }

    @Test
    fun testSameNameAccountIsNotTreatedAsMember() {
        val viewModel = FinanceViewModel()
        val group = Group(
            name = "SameName",
            members = listOf("Sreejith Rajagopalan"),
            memberEmails = listOf("punartham1993@gmail.com")
        )

        // Same display name, different account: must NOT count as a member.
        assertFalse(
            viewModel.isAlreadyMemberOfGroup(
                group,
                "Sreejith Rajagopalan",
                "sreejithrajagopalan@gmail.com"
            )
        )
        // The real member email still matches.
        assertTrue(
            viewModel.isAlreadyMemberOfGroup(
                group,
                "Sreejith Rajagopalan",
                "punartham1993@gmail.com"
            )
        )
        // No emails stored: fall back to name matching.
        assertTrue(
            viewModel.isAlreadyMemberOfGroup(
                group.copy(memberEmails = emptyList()),
                "Sreejith Rajagopalan",
                "x@y.com"
            )
        )
    }

    @Test
    fun testMemberManagement() {
        val viewModel = FinanceViewModel()
        viewModel.addGroup("Roommates", "Roommates", listOf("Alice"))
        val group = viewModel.groups.value.first { it.name == "Roommates" }

        assertTrue(group.members.contains("Alice"))

        // Test adding pending member (e.g. custom invite)
        viewModel.addGroupMember(group.id, "Charlie", isPending = true)
        var updatedGroup = viewModel.groups.value.first { it.id == group.id }
        assertTrue(updatedGroup.pendingMembers.contains("Charlie"))
        assertFalse(updatedGroup.members.contains("Charlie"))

        // Test adding active member (e.g. SplitUp user / contact)
        viewModel.addGroupMember(group.id, "Dave", "dave@example.com", isPending = false)
        updatedGroup = viewModel.groups.value.first { it.id == group.id }
        assertTrue(updatedGroup.members.contains("Dave"))
        assertFalse(updatedGroup.pendingMembers.contains("Dave"))

        viewModel.removeGroupMember(group.id, "Alice")
        updatedGroup = viewModel.groups.value.first { it.id == group.id }
        assertFalse(updatedGroup.members.contains("Alice"))

        viewModel.removeGroupMember(group.id, "Dave")
        updatedGroup = viewModel.groups.value.first { it.id == group.id }
        assertFalse(updatedGroup.members.contains("Dave"))
    }

    @Test
    fun testDeclineAndReAddGroupMember() {
        val viewModel = FinanceViewModel()
        viewModel.addGroup("Trip Group", "Trip", listOf("Alice"))
        val group = viewModel.groups.value.first { it.name == "Trip Group" }

        // Add Geetika as pending member
        viewModel.addGroupMember(group.id, "Geetika", "geetika@example.com", isPending = true)
        var updatedGroup = viewModel.groups.value.first { it.id == group.id }
        assertTrue(updatedGroup.pendingMembers.contains("Geetika"))

        // Re-adding Geetika should keep her as pending invitation rather than adding directly to members
        viewModel.addGroupMember(group.id, "Geetika", "geetika@example.com", isPending = true)
        updatedGroup = viewModel.groups.value.first { it.id == group.id }
        assertFalse(updatedGroup.members.contains("Geetika"))

        // Test matching helper functions
        assertTrue(viewModel.isUserMatch("Geetika", "Geetika Sharma", "geetika@example.com"))
        assertTrue(viewModel.isMemberMatch("Geetika", "Geetika", "geetika@example.com"))
    }

    @Test
    fun testBudgetThresholdWarning() {
        val viewModel = FinanceViewModel()
        val category = ExpenseCategories.FOOD
        viewModel.updateBudget(category, 100.0)

        assertNull(viewModel.budgetWarningMessage)

        // Adding 90.0 in Food exceeds 80% threshold (80.0)
        viewModel.addExpense(
            title = "Fancy Restaurant",
            amount = 90.0,
            category = category,
            date = "Today",
            description = "Dinner",
            paidBy = "You",
            currency = Currencies.EUR
        )

        assertNotNull(viewModel.budgetWarningMessage)
        viewModel.clearBudgetWarning()
        assertNull(viewModel.budgetWarningMessage)
    }

    @Test
    fun testMultiCurrencyExpenseCreation() {
        val viewModel = FinanceViewModel()
        val initialCount = viewModel.expenses.value.size

        viewModel.addExpense(
            title = "Tokyo Ramen",
            amount = 1200.0,
            category = ExpenseCategories.FOOD,
            date = "Today",
            description = "Shinjuku",
            paidBy = "You",
            currency = Currencies.EUR
        )

        assertEquals(initialCount + 1, viewModel.expenses.value.size)
        val added = viewModel.expenses.value.first()
        assertEquals("Tokyo Ramen", added.title)
        assertEquals(Currencies.EUR, added.currency)
    }

    @Test
    fun testMinFlowDebtSimplification() {
        val viewModel = FinanceViewModel()
        viewModel.addGroup("Trip Group", "Trip", listOf("Alice", "Bob", "Charlie"))
        val group = viewModel.groups.value.first { it.name == "Trip Group" }

        // Alice pays $30 for Alice and Bob -> Bob owes Alice $15
        viewModel.addGroupExpense(
            groupId = group.id,
            title = "Lunch",
            amount = 30.0,
            paidBy = "Alice",
            splitAmong = listOf("Alice", "Bob"),
            date = "Today"
        )

        // Bob pays $30 for Bob and Charlie -> Charlie owes Bob $15
        viewModel.addGroupExpense(
            groupId = group.id,
            title = "Taxi",
            amount = 30.0,
            paidBy = "Bob",
            splitAmong = listOf("Bob", "Charlie"),
            date = "Today"
        )

        val updatedGroup = viewModel.groups.value.first { it.id == group.id }
        val netBalances = viewModel.calculateNetBalances(updatedGroup)

        assertEquals(15.0, netBalances["Alice"] ?: 0.0, 0.01)
        assertEquals(0.0, netBalances["Bob"] ?: 0.0, 0.01)
        assertEquals(-15.0, netBalances["Charlie"] ?: 0.0, 0.01)

        val settlements = viewModel.calculateSettlements(updatedGroup)
        // Min-Flow debt simplification reduces transactions to 1: Charlie pays Alice $15
        assertEquals(1, settlements.size)
        assertEquals("Charlie", settlements.first().from)
        assertEquals("Alice", settlements.first().to)
        assertEquals(15.0, settlements.first().amount, 0.01)
    }

    @Test
    fun testCustomMemberSplitCalculations() {
        val viewModel = FinanceViewModel()
        viewModel.addGroup("Dinner Group", "Dinner", listOf("Alice", "Bob"))
        val group = viewModel.groups.value.first { it.name == "Dinner Group" }

        val customSplits = mapOf("You" to 20.0, "Alice" to 50.0, "Bob" to 30.0)
        viewModel.addGroupExpense(
            groupId = group.id,
            title = "Steakhouse",
            amount = 100.0,
            paidBy = "You",
            splitAmong = listOf("You", "Alice", "Bob"),
            date = "Today",
            splitMode = "CUSTOM",
            memberSplits = customSplits
        )

        val updatedGroup = viewModel.groups.value.first { it.id == group.id }
        val netBalances = viewModel.calculateNetBalances(updatedGroup)

        assertEquals(80.0, netBalances["You"] ?: 0.0, 0.01)
        assertEquals(-50.0, netBalances["Alice"] ?: 0.0, 0.01)
        assertEquals(-30.0, netBalances["Bob"] ?: 0.0, 0.01)
    }

    @Test
    fun testDefaultCurrencyPreferenceChangePreservesRecordedExpenseAmount() {
        val viewModel = FinanceViewModel()
        viewModel.addExpense(
            title = "Book",
            amount = 50.0,
            category = ExpenseCategories.SHOPPING,
            date = "Today",
            description = "Tech Book",
            paidBy = "You",
            currency = Currencies.USD
        )

        val recorded = viewModel.expenses.value.first { it.title == "Book" }
        assertEquals(50.0, recorded.amount, 0.01)
        assertEquals(Currencies.USD, recorded.currency)

        // Changing display currency preference
        viewModel.updateDefaultCurrencyAndConvert(Currencies.EUR)

        val recordedAfterPrefChange = viewModel.expenses.value.first { it.title == "Book" }
        assertEquals(50.0, recordedAfterPrefChange.amount, 0.01)
        assertEquals(Currencies.USD, recordedAfterPrefChange.currency)
    }

    @Test
    fun testCustomMemberToMemberPaymentAdjustment() {
        val viewModel = FinanceViewModel()
        viewModel.addGroup("Payment Group", "Trip", listOf("Alice", "Bob"))
        val group = viewModel.groups.value.first { it.name == "Payment Group" }

        // Alice pays $90 for Alice, Bob, You ($30 each)
        viewModel.addGroupExpense(
            groupId = group.id,
            title = "Dinner",
            amount = 90.0,
            paidBy = "Alice",
            splitAmong = listOf("You", "Alice", "Bob"),
            date = "Today"
        )

        // Bob pays You $30 directly instead of Alice
        viewModel.addGroupExpense(
            groupId = group.id,
            title = "Payment: Bob to You",
            amount = 30.0,
            paidBy = "Bob",
            splitAmong = listOf("You"),
            date = "Today",
            category = ExpenseCategories.SETTLEMENT
        )

        val updatedGroup = viewModel.groups.value.first { it.id == group.id }
        val netBalances = viewModel.calculateNetBalances(updatedGroup)

        assertEquals(60.0, netBalances["Alice"] ?: 0.0, 0.01)
        assertEquals(0.0, netBalances["Bob"] ?: 0.0, 0.01)
        assertEquals(-60.0, netBalances["You"] ?: 0.0, 0.01)
    }

    @Test
    fun testGroupIncomeCalculation() {
        val viewModel = FinanceViewModel()
        viewModel.addGroup("Income Group", "Trip", listOf("Alice", "Bob"))
        val group = viewModel.groups.value.first { it.name == "Income Group" }

        // Group receives $90 refund collected by Alice, split among You, Alice, Bob ($30 each)
        viewModel.addGroupExpense(
            groupId = group.id,
            title = "Vendor Refund",
            amount = 90.0,
            paidBy = "Alice",
            splitAmong = listOf("You", "Alice", "Bob"),
            date = "Today",
            category = ExpenseCategories.INCOME
        )

        val updatedGroup = viewModel.groups.value.first { it.id == group.id }
        val netBalances = viewModel.calculateNetBalances(updatedGroup)

        assertEquals(-60.0, netBalances["Alice"] ?: 0.0, 0.01)
        assertEquals(30.0, netBalances["You"] ?: 0.0, 0.01)
        assertEquals(30.0, netBalances["Bob"] ?: 0.0, 0.01)
    }

    @Test
    fun testSettlementConsolidation() {
        val viewModel = FinanceViewModel()
        viewModel.addGroup("Consolidate Group", "Trip", listOf("Alice"))
        val group = viewModel.groups.value.first { it.name == "Consolidate Group" }

        viewModel.addGroupExpense(
            groupId = group.id,
            title = "Payment 1",
            amount = 20.0,
            paidBy = "You",
            splitAmong = listOf("Alice"),
            date = "Today",
            category = ExpenseCategories.SETTLEMENT
        )
        viewModel.addGroupExpense(
            groupId = group.id,
            title = "Payment 2",
            amount = 30.0,
            paidBy = "You",
            splitAmong = listOf("Alice"),
            date = "Today",
            category = ExpenseCategories.SETTLEMENT
        )

        val updatedGroup = viewModel.groups.value.first { it.id == group.id }
        val settlements = viewModel.calculateSettlements(updatedGroup)

        assertEquals(1, settlements.size)
        assertEquals("Alice", settlements.first().from)
        assertEquals("You", settlements.first().to)
        assertEquals(50.0, settlements.first().amount, 0.01)
    }

    @Test
    fun testZeroSumPennyConservationInvariant() {
        val viewModel = FinanceViewModel()
        viewModel.addGroup("Odd Split Group", "Trip", listOf("Alice", "Bob", "Charlie", "David", "Eve", "Frank", "Grace"))
        val group = viewModel.groups.value.first { it.name == "Odd Split Group" }

        // $100 split among 8 members (100 / 8 = 12.50)
        viewModel.addGroupExpense(
            groupId = group.id,
            title = "Big Dinner",
            amount = 100.0,
            paidBy = "You",
            splitAmong = group.members,
            date = "Today"
        )

        val updatedGroup = viewModel.groups.value.first { it.id == group.id }
        val netBalances = viewModel.calculateNetBalances(updatedGroup)

        // Verify Zero-Sum Conservation Invariant: sum of all net balances MUST equal 0.00
        val sum = kotlin.math.round(netBalances.values.sum() * 100) / 100.0
        assertEquals(0.00, sum, 0.001)

        val settlements = viewModel.calculateSettlements(updatedGroup)
        assertTrue(settlements.isNotEmpty())
        // Verify total settlement payments equal sum of positive credits
        val totalSettled = settlements.sumOf { it.amount }
        val totalCredited = netBalances.values.filter { it > 0 }.sum()
        assertEquals(totalCredited, totalSettled, 0.01)
    }

    @Test
    fun testTargetCurrencySettlementCalculation() {
        val viewModel = FinanceViewModel()
        viewModel.addGroup("US Dollar Trip", "Trip", listOf("Alice", "Bob"))
        val group = viewModel.groups.value.first { it.name == "US Dollar Trip" }

        viewModel.addGroupExpense(
            groupId = group.id,
            title = "Hotel in NYC",
            amount = 150.0,
            paidBy = "You",
            splitAmong = listOf("You", "Alice", "Bob"),
            date = "Today",
            currency = Currencies.USD
        )

        val updatedGroup = viewModel.groups.value.first { it.id == group.id }
        val netBalancesInUsd = viewModel.calculateNetBalances(updatedGroup, Currencies.USD)

        assertEquals(100.0, netBalancesInUsd["You"] ?: 0.0, 0.01)
        assertEquals(-50.0, netBalancesInUsd["Alice"] ?: 0.0, 0.01)
        assertEquals(-50.0, netBalancesInUsd["Bob"] ?: 0.0, 0.01)

        val settlementsInUsd = viewModel.calculateSettlements(updatedGroup, Currencies.USD)
        assertEquals(2, settlementsInUsd.size)
        assertTrue(settlementsInUsd.all { it.amount == 50.0 })
    }

    @Test
    fun testGroupApprovalSettlementRecordCreation() {
        val viewModel = FinanceViewModel()
        // memberEmails are index-aligned with members; self is prepended.
        viewModel.addGroup(
            "Approval Group", "Trip", listOf("Alice", "Bob"),
            memberEmails = listOf("", "alice@example.com", ""),
            requireApproval = true
        )
        val group = viewModel.groups.value.first { it.name == "Approval Group" }
        assertTrue(group.requireApproval)

        var pendingTriggered = false
        viewModel.recordSettlementPayment(
            group = group,
            payer = "You",
            payee = "Alice",
            amount = 30.0,
            currency = Currencies.EUR,
            onResult = { isPending ->
                pendingTriggered = isPending
            }
        )

        assertTrue(pendingTriggered)
    }

    @Test
    fun testGroupApprovalSettlementFallbackWhenPayeeUnaddressable() {
        // Payee has no resolvable email: an approval request could never be
        // delivered or approved, so the settlement records directly instead.
        val viewModel = FinanceViewModel()
        viewModel.addGroup("Approval Group NB", "Trip", listOf("Alice", "Bob"), requireApproval = true)
        val group = viewModel.groups.value.first { it.name == "Approval Group NB" }

        var pendingTriggered = false
        viewModel.recordSettlementPayment(
            group = group,
            payer = "You",
            payee = "Alice",
            amount = 30.0,
            currency = Currencies.EUR,
            onResult = { isPending ->
                pendingTriggered = isPending
            }
        )

        assertFalse(pendingTriggered)
        val updatedGroup = viewModel.groups.value.first { it.id == group.id }
        assertTrue(updatedGroup.expenses.any { it.category == ExpenseCategories.SETTLEMENT })
    }

    @Test
    fun testApproveSettlementRecordRequest() {
        val viewModel = FinanceViewModel()
        viewModel.addGroup("Approval Group 2", "Trip", listOf("Alice", "Bob"), requireApproval = true)
        val group = viewModel.groups.value.first { it.name == "Approval Group 2" }

        val settlementExpense = com.finance.splitup.data.GroupExpense(
            id = "settlement_123",
            title = "Payment: You to Alice",
            amount = 30.0,
            paidBy = "You",
            date = "Today",
            splitAmong = listOf("Alice"),
            currency = Currencies.EUR,
            category = ExpenseCategories.SETTLEMENT
        )
        val payloadJson = kotlinx.serialization.json.Json.encodeToString(com.finance.splitup.data.GroupExpense.serializer(), settlementExpense)

        val request = com.finance.splitup.data.db.GroupApprovalRequestEntity(
            id = "req_1",
            groupId = group.id,
            groupName = group.name,
            targetId = settlementExpense.id,
            requestType = "SETTLEMENT_RECORD",
            requestedBy = "You",
            requestedByEmail = "you@example.com",
            ownerName = "Alice",
            ownerEmail = "alice@example.com",
            payloadJson = payloadJson,
            status = "PENDING",
            timestamp = System.currentTimeMillis()
        )

        viewModel.approveGroupRequest(request)

        val updatedGroup = viewModel.groups.value.first { it.id == group.id }
        assertTrue(updatedGroup.expenses.any { it.id == "settlement_123" })
        val addedExpense = updatedGroup.expenses.first { it.id == "settlement_123" }
        assertEquals(30.0, addedExpense.amount, 0.01)
        assertEquals("Payment: You to Alice", addedExpense.title)
    }

    @Test
    fun testApproveExpenseEditAndDeleteRequests() {
        val viewModel = FinanceViewModel()
        viewModel.addGroup("Approval Group 3", "Trip", listOf("Alice"), requireApproval = true)
        var group = viewModel.groups.value.first { it.name == "Approval Group 3" }

        viewModel.addGroupExpense(
            groupId = group.id,
            title = "Lunch",
            amount = 40.0,
            paidBy = "You",
            splitAmong = listOf("You", "Alice"),
            date = "Today"
        )
        group = viewModel.groups.value.first { it.id == group.id }
        val expenseId = group.expenses.first().id

        // Test EXPENSE_EDIT approval
        val editedExpense = group.expenses.first().copy(amount = 60.0, title = "Fancy Lunch")
        val editPayload = kotlinx.serialization.json.Json.encodeToString(com.finance.splitup.data.GroupExpense.serializer(), editedExpense)
        val editRequest = com.finance.splitup.data.db.GroupApprovalRequestEntity(
            id = "req_edit",
            groupId = group.id,
            groupName = group.name,
            targetId = expenseId,
            requestType = "EXPENSE_EDIT",
            requestedBy = "Alice",
            requestedByEmail = "alice@example.com",
            ownerName = "You",
            ownerEmail = "you@example.com",
            payloadJson = editPayload,
            status = "PENDING",
            timestamp = System.currentTimeMillis()
        )

        viewModel.approveGroupRequest(editRequest)

        group = viewModel.groups.value.first { it.id == group.id }
        assertEquals(60.0, group.expenses.first().amount, 0.01)
        assertEquals("Fancy Lunch", group.expenses.first().title)

        // Test EXPENSE_DELETE approval
        val deleteRequest = com.finance.splitup.data.db.GroupApprovalRequestEntity(
            id = "req_del",
            groupId = group.id,
            groupName = group.name,
            targetId = expenseId,
            requestType = "EXPENSE_DELETE",
            requestedBy = "Alice",
            requestedByEmail = "alice@example.com",
            ownerName = "You",
            ownerEmail = "you@example.com",
            payloadJson = expenseId,
            status = "PENDING",
            timestamp = System.currentTimeMillis()
        )

        viewModel.approveGroupRequest(deleteRequest)

        group = viewModel.groups.value.first { it.id == group.id }
        assertTrue(group.expenses.none { it.id == expenseId })
    }

    @Test
    fun testApproveMemberRemoveAndRejectRequests() {
        val viewModel = FinanceViewModel()
        viewModel.addGroup("Approval Group 4", "Trip", listOf("Alice", "Bob"), requireApproval = true)
        var group = viewModel.groups.value.first { it.name == "Approval Group 4" }
        assertTrue(group.members.contains("Bob"))

        // Test MEMBER_REMOVE approval
        val removeRequest = com.finance.splitup.data.db.GroupApprovalRequestEntity(
            id = "req_remove",
            groupId = group.id,
            groupName = group.name,
            targetId = "Bob",
            requestType = "MEMBER_REMOVE",
            requestedBy = "Alice",
            requestedByEmail = "alice@example.com",
            ownerName = "You",
            ownerEmail = "you@example.com",
            payloadJson = "Bob",
            status = "PENDING",
            timestamp = System.currentTimeMillis()
        )

        viewModel.approveGroupRequest(removeRequest)

        group = viewModel.groups.value.first { it.id == group.id }
        assertFalse(group.members.contains("Bob"))

        // Test request rejection
        val rejectRequest = com.finance.splitup.data.db.GroupApprovalRequestEntity(
            id = "req_reject",
            groupId = group.id,
            groupName = group.name,
            targetId = "Alice",
            requestType = "MEMBER_REMOVE",
            requestedBy = "Bob",
            requestedByEmail = "bob@example.com",
            ownerName = "You",
            ownerEmail = "you@example.com",
            payloadJson = "Alice",
            status = "PENDING",
            timestamp = System.currentTimeMillis()
        )

        viewModel.rejectGroupRequest(rejectRequest)
        // Group members remain unchanged after rejection
        group = viewModel.groups.value.first { it.id == group.id }
        assertTrue(group.members.contains("Alice"))
    }

    @Test
    fun undoOfDeletedExpenseRestoresTheSameRow() {
        val viewModel = FinanceViewModel()
        viewModel.addGroup("Undo Group", "Trip", listOf("Alice"))
        val group = viewModel.groups.value.first { it.name == "Undo Group" }
        viewModel.addGroupExpense(group.id, "Cinema", 20.0, "You", listOf("You", "Alice"), "Today")
        val expense = viewModel.groups.value.first { it.id == group.id }.expenses.first { it.title == "Cinema" }

        viewModel.deleteGroupExpense(group.id, expense.id)
        val afterDelete = viewModel.groups.value.first { it.id == group.id }
        assertTrue(afterDelete.expenses.none { it.id == expense.id })
        assertTrue(afterDelete.deletedExpenseIds.contains(expense.id))

        val deleteLog = com.finance.splitup.data.db.ActivityLogEntity(
            groupId = group.id,
            actionType = "EXPENSE_DELETED",
            description = "Deleted expense 'Cinema'",
            referenceId = expense.id,
            payloadJson = kotlinx.serialization.json.Json.encodeToString(
                com.finance.splitup.data.GroupExpense.serializer(), expense
            )
        )
        viewModel.undoActivityLog(deleteLog)

        val restoredGroup = viewModel.groups.value.first { it.id == group.id }
        val restored = restoredGroup.expenses.firstOrNull { it.title == "Cinema" }
        assertNotNull(restored)
        assertEquals(20.0, restored!!.amount, 0.01)
        // A new id on purpose: the old id stays tombstoned in the cloud, so a
        // row that reused it would be erased by the next sync.
        assertNotEquals(expense.id, restored.id)
        assertTrue(restoredGroup.deletedExpenseIds.contains(expense.id))
        assertEquals(1, restoredGroup.expenses.count { it.title == "Cinema" })
    }

    @Test
    fun withdrawMyRequestClearsMyOwnPendingRequest() {
        val viewModel = FinanceViewModel()
        viewModel.addGroup("Withdraw Group", "Trip", listOf("Alice"))
        val group = viewModel.groups.value.first { it.name == "Withdraw Group" }
        val req = com.finance.splitup.data.db.GroupApprovalRequestEntity(
            id = "req_mine",
            groupId = group.id,
            groupName = group.name,
            targetId = "t1",
            requestType = "SETTLEMENT_RECORD",
            requestedBy = viewModel.currentUserName,
            requestedByEmail = viewModel.currentUserEmail,
            ownerName = "Alice",
            ownerEmail = "alice@example.com",
            payloadJson = "{}",
            status = "PENDING"
        )
        viewModel._pendingApprovalRequestsFallback.value = listOf(req)
        assertTrue(viewModel.myPendingApprovalRequests.value.any { it.id == req.id })

        viewModel.withdrawMyRequest(req)

        assertFalse(viewModel.myPendingApprovalRequests.value.any { it.id == req.id })
    }

    @Test
    fun testDeclineExpenseEditRequestRemovesFromPendingList() {
        val viewModel = FinanceViewModel()
        viewModel.sendSampleApprovalRequest(null, "EXPENSE_EDIT")

        var pendingList = viewModel.pendingApprovalRequests.value
        assertTrue(pendingList.isNotEmpty())
        val reqToDecline = pendingList.first()

        viewModel.rejectGroupRequest(reqToDecline)

        pendingList = viewModel.pendingApprovalRequests.value
        assertFalse(pendingList.any { it.id == reqToDecline.id })
    }

    @Test
    fun approvalRequestTargetsTheRealGroupOwnerEmail() {
        val viewModel = FinanceViewModel()
        val group = Group(
            name = "Owner Group",
            type = "Trip",
            members = listOf("Bob", "Alice"),
            memberEmails = listOf("bob@example.com", "alice@example.com"),
            createdBy = "Alice",
            requireApproval = true
        )

        // Bob's address comes first in the list. A positional or "first other
        // member" guess addressed the request to Bob, who cannot approve it.
        assertEquals("alice@example.com", viewModel.resolveOwnerEmail(group, "You", "you@example.com"))
        assertEquals("Alice", viewModel.resolveOwnerName(group, "alice@example.com"))
    }

    @Test
    fun approvalRequestNeverFallsBackToAnotherMember() {
        val viewModel = FinanceViewModel()
        val group = Group(
            name = "No Owner Email",
            type = "Trip",
            members = listOf("Bob", "Alice"),
            memberEmails = listOf("bob@example.com", ""),
            createdBy = "Alice",
            requireApproval = true
        )

        // Alice has no address anywhere. Guessing Bob's would create a request
        // he can never approve, so no request address is returned at all.
        assertNull(viewModel.resolveOwnerEmail(group, "You", "you@example.com"))
    }

    @Test
    fun expenseOwnerEditsOwnExpenseWithoutApproval() {
        val viewModel = FinanceViewModel()
        val group = Group(
            name = "Payer Group",
            type = "Trip",
            members = listOf("You", "Alice"),
            memberEmails = listOf("you@example.com", "alice@example.com"),
            createdBy = "Alice",
            ownerEmail = "alice@example.com",
            requireApproval = true,
            expenses = listOf(
                com.finance.splitup.data.GroupExpense(
                    id = "payer_expense",
                    title = "Dinner",
                    amount = 40.0,
                    paidBy = "You",
                    date = "Today",
                    splitAmong = listOf("You", "Alice"),
                    currency = Currencies.EUR
                )
            )
        )
        // I am not the group owner here: the payer exemption alone must apply.
        assertFalse(viewModel.isGroupOwner(group))
        viewModel._groupsFallback.value = listOf(group)

        viewModel.updateGroupExpense(group.id, group.expenses.first().copy(title = "Dinner (edited)"))

        val updated = viewModel.groups.value.first { it.id == group.id }
        assertEquals("Dinner (edited)", updated.expenses.first().title)
    }

    @Test
    fun groupOwnerEditsMemberExpenseWithoutApproval() {
        val viewModel = FinanceViewModel()
        viewModel.addGroup(
            "Owner Edits", "Trip", listOf("Alice"),
            memberEmails = listOf("", "alice@example.com"),
            requireApproval = true
        )
        val group = viewModel.groups.value.first { it.name == "Owner Edits" }
        assertTrue(viewModel.isGroupOwner(group))

        viewModel.addGroupExpense(group.id, "Lunch", 40.0, "Alice", listOf("You", "Alice"), "Today")
        val withExpense = viewModel.groups.value.first { it.id == group.id }
        assertTrue(withExpense.expenses.isNotEmpty())

        viewModel.updateGroupExpense(group.id, withExpense.expenses.first().copy(title = "Lunch (edited)"))

        val updated = viewModel.groups.value.first { it.id == group.id }
        assertEquals("Lunch (edited)", updated.expenses.first().title)
    }

    @Test
    fun namesakeMemberIsNotTreatedAsThePayer() {
        val viewModel = FinanceViewModel()
        // Two accounts, one display name. The payer row is shortened on screen
        // ("Sreejith R."), and the other member has the full name.
        val group = Group(
            name = "Namesake Group",
            type = "Trip",
            members = listOf("Sreejith rajagopalan", "Sreejith Rajagopalan"),
            memberEmails = listOf("sreejithrajagopalan@gmail.com", "punartham1993@gmail.com"),
            createdBy = "Sreejith rajagopalan",
            ownerEmail = "sreejithrajagopalan@gmail.com",
            requireApproval = true
        )

        // The other account is not the payer, so its edit needs approval.
        assertFalse(
            viewModel.isPayerSelfFor(
                "Sreejith R.", group, "Sreejith Rajagopalan", "punartham1993@gmail.com"
            )
        )
        // The payer itself still needs no approval.
        assertTrue(
            viewModel.isPayerSelfFor(
                "Sreejith R.", group, "Sreejith rajagopalan", "sreejithrajagopalan@gmail.com"
            )
        )
        // Local rows store "You" for the phone's own account.
        assertTrue(
            viewModel.isPayerSelfFor(
                "You", group, "Sreejith Rajagopalan", "punartham1993@gmail.com"
            )
        )
    }

    @Test
    fun memberEditOfPayerExpenseWaitsForApproval() {
        val viewModel = FinanceViewModel()
        val group = Group(
            name = "Namesake Group 2",
            type = "Trip",
            members = listOf("Sreejith rajagopalan", "Sreejith Rajagopalan"),
            memberEmails = listOf("sreejithrajagopalan@gmail.com", "punartham1993@gmail.com"),
            createdBy = "Sreejith rajagopalan",
            ownerEmail = "sreejithrajagopalan@gmail.com",
            requireApproval = true,
            expenses = listOf(
                com.finance.splitup.data.GroupExpense(
                    id = "namesake_expense",
                    title = "Lunch",
                    amount = 30.0,
                    paidBy = "Sreejith R.",
                    date = "Today",
                    splitAmong = listOf("Sreejith rajagopalan", "Sreejith Rajagopalan"),
                    currency = Currencies.EUR
                )
            )
        )
        viewModel._groupsFallback.value = listOf(group)

        viewModel.updateGroupExpense(group.id, group.expenses.first().copy(amount = 45.0))

        // Without an email match the edit may not apply on its own.
        val updated = viewModel.groups.value.first { it.id == group.id }
        assertEquals(30.0, updated.expenses.first().amount, 0.01)
    }

    @Test
    fun ownerSeesNamesakeMemberRequestAsActionable() {
        val viewModel = FinanceViewModel()
        val request = com.finance.splitup.data.db.GroupApprovalRequestEntity(
            id = "namesake_req",
            groupId = "g_namesake",
            groupName = "Namesake Group",
            targetId = "e1",
            requestType = "EXPENSE_EDIT",
            requestedBy = "Sreejith Rajagopalan",
            requestedByEmail = "punartham1993@gmail.com",
            ownerName = "Sreejith rajagopalan",
            ownerEmail = "sreejithrajagopalan@gmail.com",
            payloadJson = "{}",
            status = "PENDING"
        )

        // The owner shares the display name with the member but is the
        // addressee, so the card must show.
        assertFalse(
            viewModel.isApprovalSenderMe(request, "Sreejith rajagopalan", "sreejithrajagopalan@gmail.com")
        )
        assertTrue(
            viewModel.isApprovalActionableByMe(request, "Sreejith rajagopalan", "sreejithrajagopalan@gmail.com")
        )
        // The sender cannot act on its own request.
        assertFalse(
            viewModel.isApprovalActionableByMe(request, "Sreejith Rajagopalan", "punartham1993@gmail.com")
        )
    }

    @Test
    fun ownRowIsThePayerWhenTwoAccountsShareAName() {
        val viewModel = FinanceViewModel()
        val group = Group(
            name = "Namesake Group 3",
            type = "Trip",
            members = listOf("Sreejith rajagopalan", "Sreejith Rajagopalan"),
            memberEmails = listOf("sreejithrajagopalan@gmail.com", "punartham1993@gmail.com"),
            createdBy = "Sreejith rajagopalan",
            ownerEmail = "sreejithrajagopalan@gmail.com",
            requireApproval = true
        )

        // The form stores the member row's text. The member's own row is the
        // payer, so its add needs no approval — even though the other account
        // carries the same name in a different case.
        assertTrue(
            viewModel.isPayerSelfFor(
                "Sreejith Rajagopalan", group, "Sreejith Rajagopalan", "punartham1993@gmail.com"
            )
        )
        // The owner is not the payer of that row.
        assertFalse(
            viewModel.isPayerSelfFor(
                "Sreejith Rajagopalan", group, "Sreejith rajagopalan", "sreejithrajagopalan@gmail.com"
            )
        )
    }

    @Test
    fun approvalsListShowsOnlyRequestsAddressedToMe() {
        val viewModel = FinanceViewModel()
        fun request(ownerName: String, ownerEmail: String, requestedBy: String, requestedByEmail: String) =
            com.finance.splitup.data.db.GroupApprovalRequestEntity(
                id = "r_${ownerEmail}_$requestedByEmail",
                groupId = "g1",
                groupName = "Group",
                targetId = "t1",
                requestType = "EXPENSE_EDIT",
                requestedBy = requestedBy,
                requestedByEmail = requestedByEmail,
                ownerName = ownerName,
                ownerEmail = ownerEmail,
                payloadJson = "{}",
                status = "PENDING"
            )

        assertTrue(
            viewModel.isApprovalActionableByMe(
                request("You", "you@example.com", "Bob", "bob@example.com"),
                "You", "you@example.com"
            )
        )
        // Addressed to another member by email: not mine.
        assertFalse(
            viewModel.isApprovalActionableByMe(
                request("You", "alice@example.com", "Bob", "bob@example.com"),
                "You", "you@example.com"
            )
        )
        // My own request is never actionable by me.
        assertFalse(
            viewModel.isApprovalActionableByMe(
                request("You", "you@example.com", "You", "you@example.com"),
                "You", "you@example.com"
            )
        )
        // A decided request is not actionable.
        assertFalse(
            viewModel.isApprovalActionableByMe(
                request("You", "you@example.com", "Bob", "bob@example.com").copy(status = "APPROVED"),
                "You", "you@example.com"
            )
        )
    }
}

