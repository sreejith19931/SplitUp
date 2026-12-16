package com.finance.splitup.ui

import com.finance.splitup.data.Currencies
import com.finance.splitup.data.Group
import com.finance.splitup.data.GroupMember
import com.finance.splitup.ui.screens.customMemberEmail
import com.finance.splitup.ui.screens.expenseMemberRows
import com.finance.splitup.ui.screens.filterPriceInput
import com.finance.splitup.ui.screens.memberEmailFor
import com.finance.splitup.ui.screens.parseAmount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UiFixU2Test {

    @Test
    fun parseAmountRejectsInfinityAndNaN() {
        assertEquals(0.0, "Infinity".parseAmount(), 0.0)
        assertEquals(0.0, "-Infinity".parseAmount(), 0.0)
        assertEquals(0.0, "NaN".parseAmount(), 0.0)
        assertEquals(0.0, "1e309".parseAmount(), 0.0)
        assertEquals(12.5, "12,50".parseAmount(), 0.0001)
    }

    @Test
    fun commaDecimalInputIsNotJoinedIntoWholeNumber() {
        assertEquals("12,50", filterPriceInput("12,50"))
        assertEquals("12.5", filterPriceInput("12..5"))
        assertEquals("1234,56", filterPriceInput("1234,56"))
    }

    @Test
    fun sameNameMembersGetDistinctExpenseKeys() {
        val group = Group(
            id = "g1",
            name = "Namesake",
            members = listOf("Sreejith", "Sreejith"),
            memberEmails = listOf("one@example.com", "two@example.com"),
            memberAccounts = listOf(
                GroupMember("uid1", "Sreejith", "one@example.com"),
                GroupMember("uid2", "Sreejith", "two@example.com")
            )
        )
        val rows = expenseMemberRows(group, "Sreejith", "one@example.com")
        assertEquals(2, rows.size)
        assertEquals(2, rows.map { it.key }.distinct().size)
        assertNotEquals(rows[0].key, rows[1].key)
        assertTrue(rows.any { it.isSelf })
    }

    @Test
    fun sameNameMembersResolveDifferentPairedEmails() {
        val group = Group(
            id = "g1",
            name = "Namesake",
            members = listOf("Sreejith", "Sreejith"),
            memberEmails = listOf("one@example.com", "two@example.com"),
            ownerEmail = "one@example.com"
        )
        assertEquals("one@example.com", memberEmailFor(group, "Sreejith", "Sreejith", "one@example.com"))
        // An explicit email address is always its own identity.
        assertEquals("two@example.com", memberEmailFor(group, "TWO@example.com", "Sreejith", "one@example.com"))
        assertEquals(
            "one@example.com",
            com.finance.splitup.data.GroupIdentity.emailOf(group, "Sreejith", 0)
        )
        assertEquals(
            "two@example.com",
            com.finance.splitup.data.GroupIdentity.emailOf(group, "Sreejith", 1)
        )
    }

    @Test
    fun customNameNeverInventsASplitUpAddress() {
        assertEquals("", customMemberEmail("Rahul"))
        assertEquals("rahul@example.com", customMemberEmail("rahul@example.com"))
    }

    @Test
    fun expenseKeyUsesCurrencyIndependentIdentityForUniqueNames() {
        val group = Group(
            id = "g2",
            name = "Trip",
            members = listOf("Alice", "Bob"),
            memberEmails = listOf("alice@example.com", "bob@example.com"),
            ownerEmail = "alice@example.com"
        )
        val rows = expenseMemberRows(group, "Alice", "alice@example.com")
        assertEquals(listOf("Alice", "Bob"), rows.map { it.key })
    }

    @Test
    fun cnySymbolStillMapsToCnyCode() {
        // Guard against the regression where CNY was converted as JPY.
        assertEquals("CNY", com.finance.splitup.data.FxRate.code(Currencies.CNY))
    }
}
