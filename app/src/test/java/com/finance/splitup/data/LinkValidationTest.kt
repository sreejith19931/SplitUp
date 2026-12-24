package com.finance.splitup.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkValidationTest {

    @Test
    fun acceptsOrdinaryEmailAddresses() {
        assertTrue(LinkValidation.isValidFriendEmail("friend@example.com"))
        assertTrue(LinkValidation.isValidFriendEmail("  friend.name+tag@sub.example.co.uk  "))
        assertTrue(LinkValidation.isValidFriendEmail("a_b-c%d@my-domain.org"))
    }

    @Test
    fun rejectsMalformedOrInjectedAddresses() {
        assertFalse(LinkValidation.isValidFriendEmail(null))
        assertFalse(LinkValidation.isValidFriendEmail(""))
        assertFalse(LinkValidation.isValidFriendEmail("   "))
        assertFalse(LinkValidation.isValidFriendEmail("not-an-email"))
        assertFalse(LinkValidation.isValidFriendEmail("@example.com"))
        assertFalse(LinkValidation.isValidFriendEmail("friend@"))
        assertFalse(LinkValidation.isValidFriendEmail("friend@example"))
        assertFalse(LinkValidation.isValidFriendEmail("friend@example..com"))
        assertFalse(LinkValidation.isValidFriendEmail("friend@example.com\nspoof@evil.com"))
        assertFalse(LinkValidation.isValidFriendEmail("friend\u0000@example.com"))
        assertFalse(LinkValidation.isValidFriendEmail("friend name@example.com"))
        assertFalse(LinkValidation.isValidFriendEmail("a".repeat(250) + "@example.com"))
    }

    @Test
    fun displayNameIsCleanedAndFallsBackToEmailLocalPart() {
        assertEquals("Pooja", LinkValidation.friendDisplayName("  Pooja  ", "pooja@example.com"))
        assertEquals("pooja", LinkValidation.friendDisplayName(null, "pooja@example.com"))
        assertEquals("pooja", LinkValidation.friendDisplayName("   ", "pooja@example.com"))
        assertEquals("Poja", LinkValidation.friendDisplayName("Po\u0000ja\n", "pooja@example.com"))
        assertEquals(80, LinkValidation.friendDisplayName("x".repeat(200), "pooja@example.com").length)
    }
}
