package com.finance.splitup.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * How an old group's member list becomes a list keyed by account id.
 */
class GroupMembersTest {

    @Test
    fun aStoredAccountListIsKeptAsItIs() {
        val accounts = listOf(
            GroupMember("uid-a", "Sreejith", "a@x.com"),
            GroupMember("uid-b", "Sreejith", "b@x.com")
        )
        val group = Group(
            members = listOf("Sreejith", "Sreejith"),
            memberEmails = listOf("a@x.com", "b@x.com"),
            memberAccounts = accounts
        )
        assertEquals(accounts, GroupMembers.of(group))
    }

    @Test
    fun aMemberMissingFromTheStoredListIsAddedWithoutAnId() {
        val group = Group(
            members = listOf("Owner", "Pooja"),
            memberEmails = listOf("owner@x.com", "pooja@x.com"),
            memberAccounts = listOf(GroupMember("uid-owner", "Owner", "owner@x.com"))
        )
        val members = GroupMembers.of(group)
        assertEquals(2, members.size)
        assertEquals("uid-owner", members[0].uid)
        // A name alone cannot prove an account: the id stays empty.
        assertEquals("", members[1].uid)
        assertEquals("pooja@x.com", members[1].email)
    }

    @Test
    fun anOldGroupWithOneMemberAndOneIdIsMapped() {
        val group = Group(members = listOf("Owner"), memberUids = listOf("uid-owner"))
        assertEquals("uid-owner", GroupMembers.of(group).single().uid)
    }

    @Test
    fun anOldGroupWithMoreIdsThanProofIsNotMapped() {
        // Two ids for two names: nothing says which is which. No guess.
        val group = Group(
            members = listOf("Sreejith", "Sreejith"),
            memberUids = listOf("uid-a", "uid-b")
        )
        assertTrue(GroupMembers.of(group).all { it.uid.isBlank() })
        assertEquals(2, GroupMembers.unmapped(GroupMembers.of(group)).size)
    }

    @Test
    fun theNextOwnerMustHaveAnIdAndAnEmail() {
        val members = listOf(
            GroupMember("uid-me", "Me", "me@x.com"),
            GroupMember("", "No Id", "no-id@x.com"),
            GroupMember("uid-no-email", "No Email", ""),
            GroupMember("uid-ok", "Ok", "ok@x.com")
        )
        assertEquals("uid-ok", GroupMembers.nextOwner(members, "uid-me")?.uid)
        assertNull(GroupMembers.nextOwner(listOf(members[0], members[1]), "uid-me"))
    }

    @Test
    fun aPushKeepsTheAccountIdsOfBothCopies() {
        val local = listOf(
            GroupMember("uid-a", "A", "a@x.com"),
            GroupMember("", "B", "b@x.com")
        )
        val cloud = listOf(GroupMember("uid-b", "B", "b@x.com"))
        val merged = CloudSyncManager.mergeMemberAccounts(local, cloud)
        assertEquals(2, merged.size)
        assertEquals("uid-b", merged.first { it.name == "B" }.uid)
    }

    @Test
    fun withAccountsWritesOnlyWhenTheListChanges() {
        val stored = listOf(GroupMember("uid-a", "A", "a@x.com"))
        val group = Group(members = listOf("A"), memberAccounts = stored)
        assertSame(group, GroupMembers.withAccounts(group))

        val old = Group(members = listOf("A"), memberUids = listOf("uid-a"))
        val upgraded = GroupMembers.withAccounts(old)
        assertEquals("uid-a", upgraded.memberAccounts.single().uid)
    }
}
