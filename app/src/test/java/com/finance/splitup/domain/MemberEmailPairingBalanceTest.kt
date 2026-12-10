package com.finance.splitup.domain

import com.finance.splitup.data.Group
import com.finance.splitup.data.GroupExpense
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Balances must not depend on the two member lists being index-aligned.
 * `members` grows in join order and `memberEmails` in invite order, so they
 * differ in length and order in real groups.
 */
class MemberEmailPairingBalanceTest {

    private val useCase = CalculateGroupSettlementsUseCase()

    private val dinner = GroupExpense(
        id = "e1",
        title = "Dinner",
        amount = 30.0,
        paidBy = "Alice",
        splitAmong = listOf("Alice", "Bob", "Charlie")
    )

    private fun group(emails: List<String>) = Group(
        id = "g1",
        name = "Trip",
        members = listOf("Alice", "Bob", "Charlie"),
        memberEmails = emails,
        expenses = listOf(dinner)
    )

    @Test
    fun misalignedAndShorterEmailListGivesTheSameBalances() {
        val noEmails = useCase.calculateNetBalances(group(emptyList()), currentUserName = "Alice")
        val reversed = useCase.calculateNetBalances(
            group(listOf("charlie@example.com", "bob@example.com")),
            currentUserName = "Alice"
        )
        val longer = useCase.calculateNetBalances(
            group(listOf("bob@example.com", "charlie@example.com", "alice@example.com", "invite@example.com")),
            currentUserName = "Alice"
        )
        assertEquals(noEmails, reversed)
        assertEquals(noEmails, longer)
        assertEquals(20.0, noEmails["Alice"]!!, 0.01)
        assertEquals(-10.0, noEmails["Bob"]!!, 0.01)
        assertEquals(-10.0, noEmails["Charlie"]!!, 0.01)
    }

    @Test
    fun aRenamedUserResolvesToTheirOwnRowNotAnotherMembers() {
        // Reversed lists: index 0 in memberEmails belongs to Bob, not Alice.
        // The old positional lookup named Alice as the signed-in user.
        val g = group(listOf("bob@example.com", "alice@example.com", "charlie@example.com"))
        val self = useCase.canonicalSelfName(g, "Bob Smith", "bob@example.com")
        assertEquals("Bob", self)

        val nets = useCase.calculateNetBalances(g, currentUserName = "Bob Smith", currentUserEmail = "bob@example.com")
        assertEquals(-10.0, nets["Bob"]!!, 0.01)
        assertEquals(20.0, nets["Alice"]!!, 0.01)
    }

    @Test
    fun myBalanceIsMineWhenTheEmailListIsLongerThanTheMemberList() {
        // Saturday Plan shape: 3 members, a 4th stale invite email.
        val g = Group(
            id = "sat",
            name = "Saturday Plan",
            members = listOf("Sreejith", "Akshay", "Geetika"),
            memberEmails = listOf("akshay@example.com", "geetika@example.com", "sreejith@example.com", "test.invite.2026@example.com"),
            expenses = listOf(
                GroupExpense(id = "a", title = "Parking", amount = 9.0, paidBy = "Sreejith",
                    splitAmong = listOf("Sreejith", "Akshay", "Geetika"))
            )
        )
        val nets = useCase.calculateNetBalances(g, currentUserName = "Sreejith", currentUserEmail = "sreejith@example.com")
        assertEquals(6.0, nets["Sreejith"]!!, 0.01)
        assertEquals(3, nets.size)
        // The stale invite email must not become a balance row.
        assertEquals(null, nets["test.invite.2026@example.com"])
    }
}
