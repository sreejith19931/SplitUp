package com.finance.splitup.data

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The member → email pairing must come from the name only. `members` and
 * `memberEmails` are two separate lists that differ in length and order, so
 * an index lookup paired the wrong address with a member.
 */
class GroupMemberEmailsTest {

    private fun group(members: List<String>, emails: List<String>) =
        Group(name = "Saturday Plan", members = members, memberEmails = emails)

    @Test
    fun exactNameMatchWinsEvenWhenTheListsAreShorterAndReversed() {
        val g = group(
            members = listOf("Sreejith Rajagopalan", "Akshay Narayan Sivasubramanian", "Geetika Preman"),
            emails = listOf("geetika@example.com", "akshay@example.com") // shorter, other order
        )
        // "akshay@example.com" is a prefix of the longer display name.
        assertEquals("akshay@example.com", GroupMemberEmails.of(g, "Akshay Narayan Sivasubramanian"))
        assertEquals("geetika@example.com", GroupMemberEmails.of(g, "Geetika Preman"))
    }

    @Test
    fun aRowThatIsAnEmailIsItsOwnEmail() {
        val g = group(listOf("Akshay"), listOf("akshay@example.com", "test.invite.2026@example.com"))
        assertEquals("test.invite.2026@example.com", GroupMemberEmails.of(g, "test.invite.2026@example.com"))
    }

    @Test
    fun aLongerStoredEmailListDoesNotChangeAnyPairing() {
        val members = listOf("Sreejith", "Akshay", "Geetika")
        val short = group(members, listOf("akshay@example.com", "geetika@example.com"))
        val long = group(
            members,
            listOf("akshay@example.com", "geetika@example.com", "test.invite.2026@example.com", "gone@example.com")
        )
        assertEquals(GroupMemberEmails.byMember(short), GroupMemberEmails.byMember(long))
    }

    @Test
    fun noMatchGivesNoEmailInsteadOfAGuess() {
        val g = group(listOf("Sreejith Rajagopalan"), listOf("punartham1993@gmail.com"))
        assertEquals("", GroupMemberEmails.of(g, "Sreejith Rajagopalan"))
    }

    @Test
    fun twoPossibleEmailsAreNotPairedBlindly() {
        val g = group(listOf("Akshay"), listOf("akshay@one.com", "akshay@two.com"))
        assertEquals("", GroupMemberEmails.of(g, "Akshay"))
    }

    @Test
    fun thePairingDoesNotDependOnListPosition() {
        val members = listOf("Akshay", "Geetika")
        val forward = group(members, listOf("akshay@example.com", "geetika@example.com"))
        val reversed = group(members, listOf("geetika@example.com", "akshay@example.com"))
        assertEquals(GroupMemberEmails.byMember(forward), GroupMemberEmails.byMember(reversed))
        assertEquals(GroupMemberEmails.byMember(forward), GroupMemberEmails.byMember(forward.copy(members = members.reversed())))
    }
}
