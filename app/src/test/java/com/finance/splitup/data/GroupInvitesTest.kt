package com.finance.splitup.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom

/**
 * The invite token, the preview and the join request. The preview must carry
 * no email, no amount and no expense, and a token must work once, for 7 days.
 */
class GroupInvitesTest {

    private val now = 1_700_000_000_000L

    private fun group() = Group(
        id = "g1",
        name = "Saturday Plan",
        type = "Trip",
        members = listOf("Sreejith", "Pooja"),
        memberEmails = listOf("sree@x.com", "pooja@x.com"),
        createdBy = "Sreejith",
        ownerEmail = "sree@x.com",
        expenses = listOf(
            GroupExpense(id = "e1", title = "Dinner", amount = 42.0, paidBy = "Sreejith")
        )
    )

    @Test
    fun aTokenIsLongRandomAndUrlSafe() {
        val first = GroupInvites.newToken(SecureRandom())
        val second = GroupInvites.newToken(SecureRandom())

        assertEquals(43, first.length)
        assertTrue(GroupInvites.isWellFormed(first))
        assertNotEquals(first, second)
    }

    @Test
    fun aShortOrUnsafeTokenIsRefused() {
        assertFalse(GroupInvites.isWellFormed("short"))
        assertFalse(GroupInvites.isWellFormed("x".repeat(43) + "!"))
    }

    @Test
    fun thePreviewHoldsNoEmailAmountOrExpense() {
        val preview = GroupInvites.previewOf(group(), "t".repeat(43), now)

        assertEquals("g1", preview.groupId)
        assertEquals("Saturday Plan", preview.groupName)
        assertEquals("Sreejith", preview.ownerName)
        assertEquals(2, preview.memberCount)
        assertEquals(now + GroupInvites.VALIDITY_MS, preview.expiresAt)

        // Nothing in the preview may carry an address or an amount.
        val text = listOf(preview.groupName, preview.ownerName, preview.groupId).joinToString(" ")
        assertFalse(text.contains("@"))
        assertFalse(text.contains("42"))
    }

    @Test
    fun aTokenIsValidForSevenDaysAndOnlyOnce() {
        val preview = GroupInvites.previewOf(group(), "t".repeat(43), now)

        assertTrue(preview.isValid(now))
        assertTrue(preview.isValid(now + GroupInvites.VALIDITY_MS - 1))
        assertFalse(preview.isValid(now + GroupInvites.VALIDITY_MS))
        assertFalse(preview.copy(used = true).isValid(now))
    }

    @Test
    fun theLinkCarriesTheTokenAndParsesBack() {
        val token = "a".repeat(43)
        val link = GroupInvites.link("g1", token)

        assertTrue(link.contains("groupId=g1"))
        assertTrue(link.contains("token=$token"))
        assertEquals("g1" to token, GroupInvites.parseLink(link))
    }

    @Test
    fun anOldLinkWithoutATokenCannotOpenAGroup() {
        assertNull(GroupInvites.parseLink("https://splitupfin.vercel.app/invite?groupId=g1"))
        assertNull(GroupInvites.parseLink("https://splitupfin.vercel.app/invite?token=${"a".repeat(43)}"))
        assertNull(GroupInvites.parseLink(null))
    }

    @Test
    fun theOwnerCanApplyARequestOnlyWhileTheInviteIsValid() {
        val preview = GroupInvites.previewOf(group(), "t".repeat(43), now)
        val request = JoinRequest("g1", "uid-2", "pooja@x.com", "Pooja", now)

        assertTrue(GroupInvites.canApply(preview, request, now))
        assertFalse(GroupInvites.canApply(preview, request, now + GroupInvites.VALIDITY_MS))
        assertFalse(GroupInvites.canApply(preview.copy(used = true), request, now))
        assertFalse(GroupInvites.canApply(preview, request.copy(groupId = "g2"), now))
        assertFalse(GroupInvites.canApply(null, request, now))
    }

    @Test
    fun applyingARequestAddsTheMemberOnce() {
        val request = JoinRequest("g1", "uid-3", "ravi@x.com", "Ravi", now)

        val once = GroupInvites.membersAfterJoin(group(), request)
        val twice = GroupInvites.membersAfterJoin(group().copy(members = once), request)

        assertEquals(listOf("Sreejith", "Pooja", "Ravi"), once)
        assertEquals(once, twice)
    }

    @Test
    fun aRequestFromAnExistingMemberAddsNoDuplicateRow() {
        val request = JoinRequest("g1", "uid-2", "pooja@x.com", "Pooja", now)
        assertEquals(listOf("Sreejith", "Pooja"), GroupInvites.membersAfterJoin(group(), request))
    }

    @Test
    fun aSameNameAccountWithANewEmailJoinsItsOwnRow() {
        // Same display name as Sreejith, different account email: must join.
        val request = JoinRequest("g1", "uid-new", "other@x.com", "Sreejith", now)
        val after = GroupInvites.membersAfterJoin(group(), request)
        assertEquals(listOf("Sreejith", "Pooja", "Sreejith"), after)

        // Adding the same account again (same email) does not duplicate.
        val twice = GroupInvites.membersAfterJoin(
            group().copy(members = after, memberEmails = group().memberEmails + "other@x.com"),
            request
        )
        assertEquals(after, twice)
    }
}
