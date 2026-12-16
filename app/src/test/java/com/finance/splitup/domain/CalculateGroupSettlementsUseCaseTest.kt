package com.finance.splitup.domain

import com.finance.splitup.data.Currencies
import com.finance.splitup.data.Group
import com.finance.splitup.data.GroupExpense
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CalculateGroupSettlementsUseCaseTest {

    private val useCase = CalculateGroupSettlementsUseCase()

    @Test
    fun testEqualSplitNetBalances() {
        val expense = GroupExpense(
            title = "Dinner",
            amount = 60.0,
            paidBy = "Alice",
            splitAmong = listOf("Alice", "Bob", "Charlie"),
            currency = Currencies.EUR
        )
        val group = Group(
            id = "g1",
            name = "Trip",
            members = listOf("Alice", "Bob", "Charlie"),
            expenses = listOf(expense)
        )

        val balances = useCase.calculateNetBalances(group, Currencies.EUR, "Alice")

        assertEquals(40.0, balances["Alice"] ?: 0.0, 0.01)
        assertEquals(-20.0, balances["Bob"] ?: 0.0, 0.01)
        assertEquals(-20.0, balances["Charlie"] ?: 0.0, 0.01)
    }

    @Test
    fun testCalculateSettlementsSimplification() {
        val expense = GroupExpense(
            title = "Hotel",
            amount = 90.0,
            paidBy = "Alice",
            splitAmong = listOf("Alice", "Bob", "Charlie"),
            currency = Currencies.EUR
        )
        val group = Group(
            id = "g1",
            name = "Trip",
            members = listOf("Alice", "Bob", "Charlie"),
            expenses = listOf(expense)
        )

        val settlements = useCase.calculateSettlements(group, Currencies.EUR, "Alice")

        assertEquals(2, settlements.size)
        assertTrue(settlements.any { it.from == "Bob" && it.to == "Alice" && abs(it.amount - 30.0) < 0.01 })
        assertTrue(settlements.any { it.from == "Charlie" && it.to == "Alice" && abs(it.amount - 30.0) < 0.01 })
    }

    @Test
    fun namesakeMembersKeepSeparateBalancesAndSelfIsResolvedByEmail() {
        // Two accounts share the display name "Sreejith" but have different emails.
        val group = Group(
            id = "namesakes",
            name = "Namesakes",
            members = listOf("Sreejith", "Sreejith", "Alice"),
            memberEmails = listOf("owner@x.com", "guest@x.com", "alice@x.com"),
            memberAccounts = listOf(
                com.finance.splitup.data.GroupMember("uid-owner", "Sreejith", "owner@x.com"),
                com.finance.splitup.data.GroupMember("uid-guest", "Sreejith", "guest@x.com"),
                com.finance.splitup.data.GroupMember("uid-alice", "Alice", "alice@x.com")
            ),
            createdBy = "Sreejith",
            ownerEmail = "owner@x.com",
            expenses = listOf(
                // The guest pays 30 for all three: each share is 10.
                GroupExpense(
                    id = "n1",
                    title = "Dinner",
                    amount = 30.0,
                    paidBy = "guest@x.com",
                    splitAmong = listOf("Sreejith", "Sreejith", "Alice"),
                    currency = Currencies.EUR
                )
            )
        )

        val netsForGuest = useCase.calculateNetBalances(
            group,
            Currencies.EUR,
            currentUserName = "Sreejith",
            currentUserEmail = "guest@x.com"
        )
        // Three distinct rows, not one merged "Sreejith" balance.
        assertEquals(3, netsForGuest.size)
        val guestKey = netsForGuest.keys.firstOrNull { it.contains("guest@x.com") }
        val ownerKey = netsForGuest.keys.firstOrNull { it.contains("owner@x.com") }
        assertTrue("keys=$netsForGuest", guestKey != null && ownerKey != null)
        assertEquals(20.0, netsForGuest[guestKey!!] ?: 0.0, 0.01)
        assertEquals(-10.0, netsForGuest[ownerKey!!] ?: 0.0, 0.01)
        assertEquals(-10.0, netsForGuest["Alice"] ?: 0.0, 0.01)
        assertEquals(0.0, netsForGuest.values.sum(), 0.001)

        // The owner resolves to the owner row by email.
        val netsForOwner = useCase.calculateNetBalances(
            group,
            Currencies.EUR,
            currentUserName = "Sreejith",
            currentUserEmail = "owner@x.com"
        )
        assertEquals(-10.0, netsForOwner[ownerKey] ?: 0.0, 0.01)
        assertEquals(20.0, netsForOwner[guestKey] ?: 0.0, 0.01)
    }

    @Test
    fun aLargeRoundingResidualIsStillZeroedOut() {
        // Many tiny converted rows: each row's split must still keep the sum at 0.
        val group = Group(
            id = "many",
            name = "Many",
            members = listOf("A", "B", "C"),
            expenses = (1..31).map { i ->
                GroupExpense(
                    id = "e$i",
                    title = "Row $i",
                    amount = 0.01 + (i % 3) * 0.011,
                    paidBy = listOf("A", "B", "C")[i % 3],
                    splitAmong = listOf("A", "B", "C"),
                    currency = Currencies.USD,
                    fxRateToEur = 1.08
                )
            }
        )
        val nets = useCase.calculateNetBalances(group, Currencies.EUR, "A", "a@x.com")
        assertEquals(0.0, nets.values.sum(), 1e-9)
    }

    private fun abs(value: Double) = kotlin.math.abs(value)
}
