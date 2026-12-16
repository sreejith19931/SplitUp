package com.finance.splitup.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit tests for core fixes R11, R14-R23 and R28. */
class CoreFixesTest {

    // R11 / R14
    @Test
    fun personalDeleteTombstonesRoundTrip() {
        val key = PersonalDeletePolicy.keyFor("expense", "e1")
        assertEquals("expense/e1", key)
        assertEquals("expense__e1", PersonalDeletePolicy.docId(key))
        assertFalse("doc id must not contain a slash", PersonalDeletePolicy.docId(key).contains('/'))
        assertEquals("expense" to "e1", PersonalDeletePolicy.parse(key))
        assertEquals("recurring" to "r1", PersonalDeletePolicy.parse("recurring/r1"))
        assertEquals(null, PersonalDeletePolicy.parse("bogus/x"))
        val pending = PersonalDeletePolicy.nextPending(emptySet(), key)
        assertTrue(PersonalDeletePolicy.skipSet(pending, setOf("income/i1")).containsAll(listOf("expense/e1", "income/i1")))
    }

    @Test
    fun deletedPersonalRowIsNotRestoredFromBackup() {
        val snapshot = RestoreCloudSnapshot(deleted = setOf(RestoreKeys.expense("e1")))
        assertEquals(
            RestoreDecision.SKIP_DELETED,
            BackupRestorePolicy.decide(RestoreKeys.expense("e1"), Long.MAX_VALUE, null, snapshot)
        )
    }

    // R15
    @Test
    fun clearingDataRemovesSelfFromSharedGroupByAccount() {
        val group = Group(
            id = "g1",
            name = "Trip",
            members = listOf("You", "Sam"),
            memberEmails = listOf("me@x.com", "sam@x.com"),
            memberUids = listOf("uid-me", "uid-sam"),
            memberAccounts = listOf(
                GroupMember("uid-me", "You", "me@x.com"),
                GroupMember("uid-sam", "Sam", "sam@x.com")
            )
        )
        val cleaned = GroupSelfRemoval.withoutSelf(group, "uid-me", "me@x.com")
        assertEquals(listOf("Sam"), cleaned.members)
        assertEquals(listOf("sam@x.com"), cleaned.memberEmails)
        assertEquals(listOf("uid-sam"), cleaned.memberUids)
        assertEquals(listOf("uid-sam"), cleaned.memberAccounts.map { it.uid })
    }

    // R16
    @Test
    fun budgetPullLastWriterWins() {
        assertTrue(BudgetPullPolicy.shouldApply(0L, 10L))
        assertTrue(BudgetPullPolicy.shouldApply(100L, 100L))
        assertFalse(BudgetPullPolicy.shouldApply(300L, 200L))
        assertTrue(BudgetPullPolicy.shouldApply(200L, 300L))
    }

    // R17
    @Test
    fun anotherAccountsYouRowGrantsNoMembership() {
        val realGroup = Group(
            ownerEmail = "owner@x.com",
            memberEmails = listOf("owner@x.com"),
            memberUids = listOf("uid-owner"),
            memberAccounts = listOf(GroupMember("uid-owner", "You", "owner@x.com")),
            members = listOf("You", "Friend")
        )
        assertFalse(CloudSyncManager.isUserMemberOrPending(realGroup, "uid-other", "other@x.com", "Other"))
        val legacy = Group(members = listOf("You"))
        assertTrue(CloudSyncManager.isUserMemberOrPending(legacy, "uid-other", "other@x.com", "Other"))
    }

    @Test
    fun approvalOwnerFilterMatchesOnlyAddressedOwner() {
        assertTrue(ApprovalOwnerFilter.matches("owner@x.com", "OWNER@x.com"))
        assertFalse(ApprovalOwnerFilter.matches("other@x.com", "owner@x.com"))
        assertTrue(ApprovalOwnerFilter.matches("anything", ""))
    }

    // R18
    @Test
    fun mergeMemberAccountsDropsRemovedAccounts() {
        val local = listOf(GroupMember("uid-a", "Sam", "a@x.com"))
        val cloud = listOf(
            GroupMember("uid-a", "Sam", "a@x.com"),
            GroupMember("uid-b", "Sam", "b@x.com")
        )
        val merged = CloudSyncManager.mergeMemberAccounts(local, cloud, listOf("b@x.com"))
        assertEquals(listOf("uid-a"), merged.map { it.uid })
    }

    @Test
    fun prunedRemovedMembersDropsAccountsToo() {
        val group = Group(
            members = listOf("You", "Bob"),
            memberAccounts = listOf(
                GroupMember("uid-me", "You", "me@x.com"),
                GroupMember("uid-bob", "Bob", "bob@x.com")
            ),
            removedMemberKeys = listOf("bob@x.com", "bob")
        )
        val pruned = group.prunedRemovedMembers()
        assertEquals(listOf("You"), pruned.members)
        assertEquals(listOf("uid-me"), pruned.memberAccounts.map { it.uid })
    }

    // R19
    @Test
    fun joinedAccountCanTakeOwnership() {
        val owner = GroupMember("uid-owner", "Owner", "owner@x.com")
        val base = Group(
            name = "Trip",
            members = listOf("Owner", "Friend"),
            memberEmails = listOf("owner@x.com", "friend@x.com"),
            createdBy = "Owner",
            ownerEmail = "owner@x.com",
            memberAccounts = listOf(owner)
        )
        val joined = GroupMembers.withSelfAccount(base, "uid-friend", "Friend", "friend@x.com")
        val decision = OwnershipTransfer.decide(joined, "owner@x.com", "uid-owner")
        assertTrue(decision is TransferDecision.Transfer)
        assertEquals("uid-friend", (decision as TransferDecision.Transfer).target.uid)
    }

    // R20
    @Test
    fun fullWipeCoversPerUserKeys() {
        listOf(
            "recent_friends", "dismissed_notifications", "pending_personal_deletes",
            "default_currency", "theme_mode", "biometrics_enabled", "biometric_timeout_mins",
            "guest_mode", "notified_joined_abc", "has_completed_onboarding_uid1"
        ).forEach { key ->
            assertTrue("must wipe $key", LocalDataWipe.shouldRemovePrefKey(key))
        }
        assertFalse(LocalDataWipe.shouldRemovePrefKey("some_other_key"))
    }

    // R22
    @Test
    fun processDeathNeverRestoresUnlockedState() {
        assertFalse(AppLockPolicy.unlockedAfterFreshProcess(lockEnabled = true))
        assertTrue(AppLockPolicy.unlockedAfterFreshProcess(lockEnabled = false))
    }

    // R23
    @Test
    fun renameChangesOnlyOwnNamesakeRowAndAccount() {
        val group = Group(
            name = "Namesake",
            members = listOf("Sreejith", "Sreejith"),
            memberEmails = listOf("a@x.com", "b@x.com"),
            memberAccounts = listOf(
                GroupMember("uid-a", "Sreejith", "a@x.com"),
                GroupMember("uid-b", "Sreejith", "b@x.com")
            ),
            createdBy = "Sreejith",
            ownerEmail = "a@x.com",
            expenses = listOf(
                GroupExpense(id = "e1", title = "Dinner", amount = 20.0, paidBy = "Sreejith", splitAmong = listOf("Sreejith"))
            )
        )
        val renamed = GroupRename.renameSelf(group, "Sreejith", "Alex", "b@x.com", "uid-b")!!
        assertEquals(listOf("Sreejith", "Alex"), renamed.members)
        assertEquals(
            listOf("uid-a" to "Sreejith", "uid-b" to "Alex"),
            renamed.memberAccounts.map { it.uid to it.name }
        )
        // With a namesake the text attribution stays untouched: it cannot tell the two apart.
        assertEquals("Sreejith", renamed.expenses.first().paidBy)
        assertEquals("Sreejith", renamed.createdBy)
    }

    // R28
    @Test
    fun memberEmailsAlignWithSelfNotFirst() {
        val aligned = GroupEmailAlignment.align(
            finalMembers = listOf("Alice", "You", "Bob"),
            finalPending = listOf("Rahul", "Rahul"),
            selfName = "You",
            selfEmail = "you@x.com",
            providedEmails = listOf("alice@x.com", "bob@x.com", "rahul1@x.com", "rahul2@x.com")
        )
        assertEquals(
            listOf("alice@x.com", "you@x.com", "bob@x.com", "rahul1@x.com", "rahul2@x.com"),
            aligned
        )
    }
}
