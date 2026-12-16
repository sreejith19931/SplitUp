package com.finance.splitup.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * R54: registered-user discovery and "friend joined" notes must use exact
 * per-email lookups for addresses the phone already knows. They must never
 * scan the user_lookup or users collections.
 */
class ContactDiscoveryPolicyTest {

    private fun contact(name: String, email: String) = AppContact(name = name, email = email)

    @Test
    fun `candidate emails come from contacts, groups and recent friends`() {
        val contacts = listOf(
            contact("Friend One", "Friend.One@Example.com "),
            contact("Phone Only", "+491234567")
        )
        val recent = listOf(contact("Recent", "recent@example.com"))
        val group = Group(
            id = "g1",
            name = "Trip",
            members = listOf("Me", "Group Member", "member@example.com"),
            pendingMembers = listOf("Pending@Example.com", "Guest Name"),
            memberEmails = listOf("pending@example.com", "extra@example.com"),
            memberAccounts = listOf(
                GroupMember(uid = "u1", name = "Account", email = "account@example.com")
            )
        )

        val emails = ContactDiscoveryPolicy.candidateEmails(
            contacts = contacts,
            groups = listOf(group),
            recentFriends = recent,
            selfEmail = "ME@example.com"
        )

        assertEquals(
            listOf(
                "friend.one@example.com",
                "recent@example.com",
                "pending@example.com",
                "extra@example.com",
                "member@example.com",
                "account@example.com"
            ),
            emails
        )
        assertTrue("self email must not be looked up", "me@example.com" !in emails)
        assertTrue("phone numbers must not be looked up", emails.none { it.contains('+') })
    }

    @Test
    fun `candidate emails are unique and capped`() {
        val contacts = (0 until 260).map { contact("C$it", "USER$it@example.com") } +
            contact("Dup", "user1@example.com")

        val emails = ContactDiscoveryPolicy.candidateEmails(contacts = contacts)

        assertEquals(ContactDiscoveryPolicy.MAX_EMAIL_LOOKUPS, emails.size)
        assertEquals(emails.size, emails.toSet().size)
        assertTrue(emails.all { it == it.lowercase() })
        assertTrue("self address is skipped", "me@example.com" !in ContactDiscoveryPolicy.candidateEmails(
            contacts = contacts + contact("Me", "me@example.com"),
            selfEmail = "ME@example.com"
        ))
    }

    @Test
    fun `joined checks skip self, phone numbers, duplicates and notified contacts`() {
        val contacts = listOf(
            contact("Me", "me@example.com"),
            contact("Phone", "+491234567"),
            contact("Bad", "not-an-email"),
            contact("Alice", "Alice@Example.com"),
            contact("Alice Again", "alice@example.com"),
            contact("Bob", "bob@example.com"),
            contact("Already", "already@example.com")
        )

        val pending = ContactDiscoveryPolicy.pendingChecks(
            contacts = contacts,
            selfEmail = "ME@example.com",
            alreadyNotified = { it == "already@example.com" }
        )

        assertEquals(listOf("Alice", "Bob"), pending.map { it.name })
        assertEquals(listOf("alice@example.com", "bob@example.com"), pending.map { it.email.lowercase() })
    }

    @Test
    fun `only registered pending contacts get a joined note, once`() {
        val pending = listOf(
            contact("Alice", "Alice@Example.com"),
            contact("Bob", "bob@example.com"),
            contact("Carol", "carol@example.com")
        )
        val registered = setOf("alice@example.com", "carol@example.com")
        val notified = setOf("carol@example.com")

        val toNotify = ContactDiscoveryPolicy.contactsToNotify(
            pending = pending,
            registeredEmails = registered,
            alreadyNotified = { it in notified }
        )

        assertEquals(listOf("Alice"), toNotify.map { it.name })
    }
}
