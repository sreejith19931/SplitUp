package com.finance.splitup.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * An approval notification must reach only the member the request is
 * addressed to — the real group owner. Resolving every group member made the
 * notification land with people who could not act on it, and the addressee
 * often saw nothing.
 */
class ApprovalNotificationTargetingTest {

    @Test
    fun approvalNotificationGoesOnlyToTheAddressedApprover() {
        val (emails, names) = notificationCandidates(
            memberEmails = listOf("bob@example.com", "alice@example.com"),
            memberNames = listOf("Bob", "Alice"),
            targetEmail = "alice@example.com",
            targetName = "Alice"
        )

        assertEquals(listOf("alice@example.com"), emails)
        assertEquals(listOf("Alice"), names)
    }

    @Test
    fun approvalNotificationDoesNotFallBackToOtherMemberNames() {
        val (emails, names) = notificationCandidates(
            memberEmails = listOf("bob@example.com"),
            memberNames = listOf("Bob"),
            targetEmail = "alice@example.com",
            targetName = null
        )

        assertEquals(listOf("alice@example.com"), emails)
        assertTrue(names.isEmpty())
    }

    @Test
    fun addressDecidesWhoARequestBelongsTo() {
        // Two accounts, one display name. The stored address must decide.
        assertTrue(
            addressMatchesMe(
                "sreejithrajagopalan@gmail.com", "Sreejith rajagopalan",
                "sreejithrajagopalan@gmail.com", "Sreejith Rajagopalan"
            )
        )
        assertFalse(
            addressMatchesMe(
                "sreejithrajagopalan@gmail.com", "Sreejith rajagopalan",
                "punartham1993@gmail.com", "Sreejith Rajagopalan"
            )
        )
        // Legacy rows without an address still fall back to the name.
        assertTrue(addressMatchesMe("", "You", "you@example.com", "You"))
    }

    @Test
    fun routineActivityStillReachesTheWholeGroup() {
        val (emails, names) = notificationCandidates(
            memberEmails = listOf("bob@example.com", "alice@example.com"),
            memberNames = listOf("Bob", "Alice"),
            targetEmail = null,
            targetName = null
        )

        assertEquals(listOf("bob@example.com", "alice@example.com"), emails)
        assertEquals(listOf("Bob", "Alice"), names)
    }
}
