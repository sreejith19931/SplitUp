package com.finance.splitup.data

import com.finance.splitup.viewmodel.shouldRenameGroupCreator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Safety tests for the two guards that stop the app from deleting groups and
 * shared expenses by accident:
 *
 *  - [CloudSyncManager.hasNoOtherMembers] decides if a group may be treated as
 *    personal (and therefore removed). A blank member array must never count as
 *    "no other members".
 *  - [CloudSyncManager.mergeGroupForPushCore] builds the document that a push
 *    writes. A stale or empty local copy must never remove cloud data.
 */
class GroupSafetyTest {

    private fun exp(id: String, title: String = "E", updatedAt: Long = 0L) =
        GroupExpense(id = id, title = title, amount = 10.0, paidBy = "A", date = "Today", updatedAt = updatedAt)

    private fun group(
        id: String = "g1",
        members: List<String> = emptyList(),
        pending: List<String> = emptyList(),
        uids: List<String> = emptyList(),
        emails: List<String> = emptyList(),
        expenses: List<GroupExpense> = emptyList(),
        tombstones: List<String> = emptyList()
    ) = Group(
        id = id,
        name = "Saturday Plan",
        members = members,
        pendingMembers = pending,
        memberUids = uids,
        memberEmails = emails,
        expenses = expenses,
        createdBy = "Sreejith",
        deletedExpenseIds = tombstones
    )

    // ---------- removed members must lose cloud and local access ----------

    @Test
    fun `a permission-denied group read means the member was removed`() {
        val denied = com.google.firebase.firestore.FirebaseFirestoreException(
            "refused",
            com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED
        )
        assertTrue(CloudSyncManager.isAccessRevoked(denied))
    }

    @Test
    fun `a network error is not a removed member`() {
        val offline = com.google.firebase.firestore.FirebaseFirestoreException(
            "offline",
            com.google.firebase.firestore.FirebaseFirestoreException.Code.UNAVAILABLE
        )
        assertFalse(CloudSyncManager.isAccessRevoked(offline))
        assertFalse(CloudSyncManager.isAccessRevoked(RuntimeException("boom")))
        assertFalse(CloudSyncManager.isAccessRevoked(null))
    }

    // ---------- removed members must stay removed ----------

    private val invite = "test.invite.2026@example.com"

    @Test
    fun `removing the last pending invite survives the push merge`() {
        // The local pending list is empty after the removal, so the merge used to
        // fall back to the cloud list and bring the invite straight back.
        val local = Group(
            id = "g1",
            name = "Saturday Plan",
            members = listOf("Sreejith", "Akshay", "Geetika"),
            pendingMembers = emptyList(),
            removedMemberKeys = listOf(invite)
        )
        val cloud = Group(
            id = "g1",
            name = "Saturday Plan",
            members = listOf("Sreejith", "Akshay", "Geetika"),
            pendingMembers = listOf(invite),
            memberEmails = listOf(invite)
        )
        val merged = CloudSyncManager.mergeGroupForPushCore(local, cloud, "Sreejith", null)
        assertTrue(merged.pendingMembers.isEmpty())
        assertFalse(merged.memberEmails.contains(invite))
        assertTrue(merged.removedMemberKeys.contains(invite))
    }

    @Test
    fun `a stale device cannot push a removed invite back`() {
        val stale = Group(
            id = "g1",
            name = "Saturday Plan",
            members = listOf("Sreejith", "Akshay", "Geetika"),
            pendingMembers = listOf(invite)
        )
        val cloud = Group(
            id = "g1",
            name = "Saturday Plan",
            members = listOf("Sreejith", "Akshay", "Geetika"),
            pendingMembers = emptyList(),
            removedMemberKeys = listOf(invite)
        )
        val merged = CloudSyncManager.mergeGroupForPushCore(stale, cloud, "Akshay", null)
        assertTrue(merged.pendingMembers.isEmpty())
    }

    @Test
    fun `an invite that was not removed is kept`() {
        val local = Group(id = "g1", members = listOf("Sreejith"), removedMemberKeys = listOf(invite))
        val cloud = Group(
            id = "g1",
            members = listOf("Sreejith"),
            pendingMembers = listOf(invite, "new.friend@example.com")
        )
        val merged = CloudSyncManager.mergeGroupForPushCore(local, cloud, "Sreejith", null)
        assertEquals(listOf("new.friend@example.com"), merged.pendingMembers)
    }

    @Test
    fun `a removed member leaves the member list and the email list`() {
        val g = Group(
            id = "g1",
            members = listOf("Sreejith", "Akshay"),
            pendingMembers = listOf(invite),
            memberEmails = listOf("akshay@example.com", invite),
            removedMemberKeys = listOf("akshay", "akshay@example.com", invite)
        )
        val pruned = g.prunedRemovedMembers()
        assertEquals(listOf("Sreejith"), pruned.members)
        assertTrue(pruned.pendingMembers.isEmpty())
        assertTrue(pruned.memberEmails.isEmpty())
    }

    @Test
    fun `a removed member is also dropped from memberAccounts`() {
        val g = Group(
            id = "g1",
            members = listOf("Sreejith", "Akshay"),
            memberEmails = listOf("sreejith@x.com", "akshay@x.com"),
            memberUids = listOf("uid-self", "uid-akshay"),
            memberAccounts = listOf(
                GroupMember("uid-self", "Sreejith", "sreejith@x.com"),
                GroupMember("uid-akshay", "Akshay", "akshay@x.com")
            ),
            removedMemberKeys = listOf("akshay@x.com", "akshay")
        )
        val pruned = g.prunedRemovedMembers()
        assertEquals(listOf("Sreejith"), pruned.members)
        assertEquals(listOf("uid-self"), pruned.memberAccounts.map { it.uid })
        assertEquals(listOf("uid-self"), GroupMembers.of(pruned).map { it.uid })
    }

    // ---------- hasNoOtherMembers ----------

    @Test
    fun `blank member arrays with only self counts as personal group`() {
        val g = group(members = listOf("Sreejith"), uids = emptyList(), emails = emptyList())
        assertTrue(CloudSyncManager.hasNoOtherMembers(g, "uid-self", "self@x.com", listOf("Sreejith")))
    }

    @Test
    fun `blank arrays but another member name keeps the group alive`() {
        val g = group(members = listOf("Sreejith", "Akshay"), uids = emptyList(), emails = emptyList())
        assertFalse(CloudSyncManager.hasNoOtherMembers(g, "uid-self", "self@x.com", listOf("Sreejith")))
    }

    @Test
    fun `another uid keeps the group alive`() {
        val g = group(members = listOf("Sreejith"), uids = listOf("uid-self", "uid-other"))
        assertFalse(CloudSyncManager.hasNoOtherMembers(g, "uid-self", "self@x.com", listOf("Sreejith")))
    }

    @Test
    fun `another email keeps the group alive when uid list is blank`() {
        val g = group(members = listOf("Sreejith"), uids = emptyList(), emails = listOf("other@x.com"))
        assertFalse(CloudSyncManager.hasNoOtherMembers(g, "uid-self", "self@x.com", listOf("Sreejith")))
    }

    @Test
    fun `blank email entries do not count as other members`() {
        val g = group(members = listOf("Sreejith"), emails = listOf("", "  ", "self@x.com"))
        assertTrue(CloudSyncManager.hasNoOtherMembers(g, "uid-self", "self@x.com", listOf("Sreejith")))
    }

    @Test
    fun `own name, email and You are ignored in any letter case`() {
        val g = group(members = listOf("You", "SREEJITH"), emails = listOf("SELF@X.COM"))
        assertTrue(CloudSyncManager.hasNoOtherMembers(g, "uid-self", "self@x.com", listOf("Sreejith")))
    }

    @Test
    fun `email local part is treated as self when no name matches`() {
        val g = group(members = listOf("sreejith"))
        assertTrue(CloudSyncManager.hasNoOtherMembers(g, "uid-self", "sreejith@x.com", emptyList()))
    }

    @Test
    fun `unknown email still sees other members`() {
        val g = group(members = listOf("Sreejith", "Punar"), uids = emptyList(), emails = emptyList())
        assertFalse(CloudSyncManager.hasNoOtherMembers(g, "uid-self", null, emptyList()))
    }

    // ---------- mergeGroupForPushCore ----------

    @Test
    fun `empty local expense list never erases cloud expenses`() {
        val local = group(expenses = emptyList())
        val cloud = group(expenses = listOf(exp("e1"), exp("e2")))
        val merged = CloudSyncManager.mergeGroupForPushCore(local, cloud)
        assertEquals(setOf("e1", "e2"), merged.expenses.map { it.id }.toSet())
    }

    @Test
    fun `stale local expense copy does not remove the newer cloud copy`() {
        val local = group(expenses = listOf(exp("e1", "Old", updatedAt = 1L)))
        val cloud = group(expenses = listOf(exp("e1", "New", updatedAt = 9L)))
        val merged = CloudSyncManager.mergeGroupForPushCore(local, cloud)
        assertEquals("New", merged.expenses.single().title)
    }

    @Test
    fun `newer local expense wins over older cloud copy`() {
        val local = group(expenses = listOf(exp("e1", "New", updatedAt = 9L)))
        val cloud = group(expenses = listOf(exp("e1", "Old", updatedAt = 1L)))
        val merged = CloudSyncManager.mergeGroupForPushCore(local, cloud)
        assertEquals("New", merged.expenses.single().title)
    }

    @Test
    fun `blank local emails adopt the cloud emails`() {
        val local = group(members = listOf("Sreejith"), emails = emptyList())
        val cloud = group(emails = listOf("a@x.com", "b@x.com"))
        val merged = CloudSyncManager.mergeGroupForPushCore(local, cloud)
        assertEquals(listOf("a@x.com", "b@x.com"), merged.memberEmails)
    }

    @Test
    fun `blank local uids adopt the cloud uids`() {
        val local = group(members = listOf("Sreejith"), uids = emptyList())
        val cloud = group(uids = listOf("uid-self", "uid-other"))
        val merged = CloudSyncManager.mergeGroupForPushCore(local, cloud)
        assertEquals(listOf("uid-self", "uid-other"), merged.memberUids)
    }

    @Test
    fun `blank local member list adopts the cloud member list`() {
        val local = group(members = emptyList(), pending = emptyList())
        val cloud = group(members = listOf("Sreejith", "Akshay"), pending = listOf("Gopan"))
        val merged = CloudSyncManager.mergeGroupForPushCore(local, cloud)
        assertEquals(listOf("Sreejith", "Akshay"), merged.members)
        assertEquals(listOf("Gopan"), merged.pendingMembers)
    }

    @Test
    fun `deliberate member removal is not undone by the cloud copy`() {
        val local = group(members = listOf("Sreejith"), emails = listOf("sreejith@x.com"), uids = listOf("uid-self"))
            .copy(removedMemberKeys = listOf("akshay", "akshay@x.com"))
        val cloud = group(
            members = listOf("Sreejith", "Akshay"),
            emails = listOf("sreejith@x.com", "akshay@x.com"),
            uids = listOf("uid-self", "uid-akshay")
        )
        val merged = CloudSyncManager.mergeGroupForPushCore(local, cloud)
        assertEquals(listOf("Sreejith"), merged.members)
        assertEquals(listOf("sreejith@x.com"), merged.memberEmails)
        assertEquals(listOf("uid-self"), merged.memberUids)
    }

    @Test
    fun `a removed namesake invite stays gone after the push merge`() {
        // The invite is a display NAME, and its address is the only safe key (the
        // name is shared with the creator). The cloud copy still holds the row.
        val local = group(
            members = listOf("Sreejith Rajagopalan"),
            pending = emptyList(),
            emails = listOf("owner@x.com")
        ).copy(removedMemberKeys = listOf("guest@x.com"))
        val cloud = group(
            members = listOf("Sreejith Rajagopalan"),
            pending = listOf("Sreejith rajagopalan"),
            emails = listOf("owner@x.com", "guest@x.com")
        )
        val merged = CloudSyncManager.mergeGroupForPushCore(local, cloud, "Sreejith Rajagopalan", "owner@x.com")
        assertTrue(merged.pendingMembers.isEmpty())
        assertFalse(merged.memberEmails.contains("guest@x.com"))
        assertEquals(listOf("Sreejith Rajagopalan"), merged.members)
    }

    @Test
    fun `a removed normal invite stays gone after the push merge`() {
        val local = group(members = listOf("Sreejith"), emails = listOf("owner@x.com"))
            .copy(removedMemberKeys = listOf("akshay", "akshay@x.com"))
        val cloud = group(
            members = listOf("Sreejith"),
            pending = listOf("Akshay"),
            emails = listOf("owner@x.com", "akshay@x.com")
        )
        val merged = CloudSyncManager.mergeGroupForPushCore(local, cloud)
        assertTrue(merged.pendingMembers.isEmpty())
        assertFalse(merged.memberEmails.contains("akshay@x.com"))
    }

    @Test
    fun `a pull keeps the invite removed on this phone`() {
        // The cloud document is newer but still holds the removed invite.
        val local = group(members = listOf("Sreejith Rajagopalan"))
            .copy(removedMemberKeys = listOf("guest@x.com"))
        val cloud = group(
            members = listOf("Sreejith Rajagopalan"),
            pending = listOf("Sreejith rajagopalan"),
            emails = listOf("owner@x.com", "guest@x.com")
        )
        val kept = CloudSyncManager.keepLocalRemovals(cloud, local)
        assertTrue(kept.pendingMembers.isEmpty())
        assertEquals(listOf("Sreejith Rajagopalan"), kept.members)
    }

    @Test
    fun `an old invite link cannot add a removed member`() {
        val cloud = group(members = listOf("Sreejith")).copy(removedMemberKeys = listOf("guest@x.com"))
        assertTrue(CloudSyncManager.isRemovedMember(cloud, "guest@x.com"))
        assertTrue(CloudSyncManager.isRemovedMember(cloud, "Guest@X.com"))
        assertFalse(CloudSyncManager.isRemovedMember(cloud, "other@x.com"))
        assertFalse(CloudSyncManager.isRemovedMember(cloud, ""))
    }

    @Test
    fun `a stale push keeps a member who joined on the other phone`() {
        // The owner's phone had not pulled yet, so it knew only itself. Its push
        // used to write that single-member list and delete the join.
        val local = group(members = listOf("Sreejith Rajagopalan"), emails = listOf("owner@x.com"))
        val cloud = group(
            members = listOf("Sreejith Rajagopalan", "Sreejith rajagopalan"),
            emails = listOf("owner@x.com", "guest@x.com"),
            pending = emptyList()
        )
        val merged = CloudSyncManager.mergeGroupForPushCore(local, cloud)
        assertEquals(listOf("Sreejith Rajagopalan", "Sreejith rajagopalan"), merged.members)
        assertTrue(merged.memberEmails.contains("guest@x.com"))
    }

    @Test
    fun `an invited address does not count as joined`() {
        // The invited account's address sits in memberEmails, but it is not a
        // member yet: it must still see the Accept Invitation banner.
        val g = group(
            members = listOf("Sreejith Rajagopalan"),
            emails = listOf("owner@x.com", "guest@x.com"),
            pending = listOf("Sreejith rajagopalan")
        )
        assertFalse(GroupIdentity.isJoinedMember(g, "Sreejith rajagopalan", "guest@x.com"))
        assertTrue(GroupIdentity.isJoinedMember(g, "Sreejith Rajagopalan", "owner@x.com"))
    }

    @Test
    fun `removed member keys survive a database round trip`() {
        // They had no column, so every save dropped them and the push merge
        // brought the removed invite back.
        val g = group(members = listOf("Sreejith"))
            .copy(removedMemberKeys = listOf("sreejith rajagopalan", "guest@x.com"))
        val back = com.finance.splitup.data.db.GroupEntity.fromDomain(g).toDomain()
        assertEquals(listOf("sreejith rajagopalan", "guest@x.com"), back.removedMemberKeys)
    }

    @Test
    fun `a pending row that matches a member word for word is not an invite`() {
        val g = group(
            members = listOf("Sreejith Rajagopalan", "Sreejith rajagopalan"),
            pending = listOf("Sreejith rajagopalan")
        )
        assertTrue(g.invitedMembers.isEmpty())
    }

    @Test
    fun `an invite for a namesake account is kept`() {
        // Same display name differing only in one letter's case: a different
        // account, so the invite must stay.
        val g = group(
            members = listOf("Sreejith Rajagopalan"),
            pending = listOf("Sreejith rajagopalan")
        )
        assertEquals(listOf("Sreejith rajagopalan"), g.invitedMembers)
    }

    @Test
    fun `expense tombstones from both sides are kept and never resurrect`() {
        val local = group(expenses = listOf(exp("e1"), exp("e2")), tombstones = listOf("e2"))
        val cloud = group(expenses = listOf(exp("e1"), exp("e2")), tombstones = listOf("e3"))
        val merged = CloudSyncManager.mergeGroupForPushCore(local, cloud)
        assertEquals(setOf("e2", "e3"), merged.deletedExpenseIds.toSet())
        assertEquals(listOf("e1"), merged.expenses.map { it.id })
    }

    @Test
    fun `tombstone list stays bounded`() {
        val local = group(tombstones = (1..250).map { "t$it" })
        val merged = CloudSyncManager.mergeGroupForPushCore(local, null)
        assertEquals(200, merged.deletedExpenseIds.size)
        assertTrue(merged.deletedExpenseIds.contains("t250"))
    }

    @Test
    fun `missing cloud copy keeps the local group unchanged`() {
        val local = group(
            members = listOf("Sreejith"),
            uids = listOf("uid-self"),
            emails = listOf("self@x.com"),
            expenses = listOf(exp("e1")),
            tombstones = listOf("e2")
        )
        val merged = CloudSyncManager.mergeGroupForPushCore(local, null)
        assertEquals(local.members, merged.members)
        assertEquals(local.memberUids, merged.memberUids)
        assertEquals(local.memberEmails, merged.memberEmails)
        assertEquals(listOf("e1"), merged.expenses.map { it.id })
        assertEquals(listOf("e2"), merged.deletedExpenseIds)
    }

    @Test
    fun `emails are normalised to lower case and de-duplicated`() {
        val local = group(emails = listOf(" A@X.com", "a@x.com ", "b@x.com"))
        val merged = CloudSyncManager.mergeGroupForPushCore(local, null)
        assertEquals(listOf("a@x.com", "b@x.com"), merged.memberEmails)
    }

    // ---------- shouldRepushMissingCloudGroup ----------

    @Test
    fun `group missing from cloud is re-pushed`() {
        val g = group(members = listOf("Sreejith"))
        assertTrue(CloudSyncManager.shouldRepushMissingCloudGroup(g, emptySet()))
    }

    @Test
    fun `user tombstone is never resurrected by a re-push`() {
        val g = group(members = listOf("Sreejith"))
        assertFalse(CloudSyncManager.shouldRepushMissingCloudGroup(g, setOf("g1")))
    }

    @Test
    fun `unnamed group is left to the normal push`() {
        val g = group().copy(name = "")
        assertFalse(CloudSyncManager.shouldRepushMissingCloudGroup(g, emptySet()))
    }

    // ---------- invite: pending member becomes a member (QA #3) ----------

    @Test
    fun `accepting by name adds the member and clears the pending row`() {
        val (members, pending) = CloudSyncManager.promotePendingMemberCore(
            listOf("Pooja"), listOf("Sreejith"), "Sreejith", "sreejith@x.com"
        )
        assertEquals(listOf("Pooja", "Sreejith"), members)
        assertTrue(pending.isEmpty())
    }

    @Test
    fun `accepting a pending row stored as the email clears it`() {
        val (members, pending) = CloudSyncManager.promotePendingMemberCore(
            emptyList(), listOf("SREEJITH@X.COM"), "Sreejith", "sreejith@x.com"
        )
        assertEquals(listOf("Sreejith"), members)
        assertTrue(pending.isEmpty())
    }

    @Test
    fun `accepting a pending row stored as the email local part clears it`() {
        val (_, pending) = CloudSyncManager.promotePendingMemberCore(
            emptyList(), listOf("sreejith"), "Sreejith", "sreejith@x.com"
        )
        assertTrue(pending.isEmpty())
    }

    @Test
    fun `another persons pending row is kept`() {
        val (members, pending) = CloudSyncManager.promotePendingMemberCore(
            listOf("Sreejith"), listOf("Gopan"), "Sreejith", "sreejith@x.com"
        )
        assertEquals(listOf("Sreejith"), members)
        assertEquals(listOf("Gopan"), pending)
    }

    @Test
    fun `joining twice does not duplicate the member`() {
        val (members, _) = CloudSyncManager.promotePendingMemberCore(
            listOf("You", "Sreejith"), listOf("Sreejith"), "Sreejith", "sreejith@x.com"
        )
        assertEquals(listOf("Sreejith"), members)
    }

    @Test
    fun `push merge does not resurrect my own accepted pending row`() {
        // Local pending is empty after the join; the cloud copy still has it
        // stored as my email address.
        val local = group(members = listOf("Pooja", "Sreejith"), pending = emptyList(), emails = listOf("pooja@x.com", "sreejith@x.com"))
        val cloud = group(members = listOf("Pooja", "Sreejith"), pending = listOf("sreejith@x.com"), emails = local.memberEmails)
        val merged = CloudSyncManager.mergeGroupForPushCore(local, cloud, "Sreejith", "sreejith@x.com")
        assertTrue(merged.pendingMembers.isEmpty())
        assertEquals(listOf("Pooja", "Sreejith"), merged.members)
    }

    @Test
    fun `push merge keeps a same-named invitees pending row`() {
        // Two accounts are called "Sreejith". A name match must not delete the
        // other person's invitation from the cloud document.
        val local = group(members = listOf("Sreejith"), pending = emptyList(), emails = listOf("a@x.com"))
        val cloud = group(
            members = listOf("Sreejith"),
            pending = listOf("Sreejith"),
            emails = listOf("a@x.com", "b@x.com")
        )
        val merged = CloudSyncManager.mergeGroupForPushCore(local, cloud, "Sreejith", "a@x.com")
        assertEquals(listOf("Sreejith"), merged.pendingMembers)
    }

    @Test
    fun `push merge keeps another persons pending row`() {
        val local = group(members = listOf("Sreejith"), pending = listOf("Gopan"))
        val cloud = group(members = listOf("Sreejith"), pending = listOf("Gopan", "Meera"))
        val merged = CloudSyncManager.mergeGroupForPushCore(local, cloud, "Sreejith", "sreejith@x.com")
        assertEquals(listOf("Gopan"), merged.pendingMembers)
    }

    // ---------- rename must not rewrite another owner's group (QA #2) ----------

    @Test
    fun `single account group follows the rename`() {
        assertTrue(shouldRenameGroupCreator("Sreejith", "Sreejith", listOf("sreejith@x.com"), "Sreejith@x.com"))
    }

    @Test
    fun `shared group keeps its createdBy on rename`() {
        assertFalse(shouldRenameGroupCreator("Sreejith", "Sreejith", listOf("sreejith@x.com", "other@x.com"), "sreejith@x.com"))
    }

    @Test
    fun `group with no stored emails is left alone`() {
        assertFalse(shouldRenameGroupCreator("Sreejith", "Sreejith", emptyList(), "sreejith@x.com"))
    }

    @Test
    fun `creator that is not me is never rewritten`() {
        assertFalse(shouldRenameGroupCreator("Gopan", "Sreejith", listOf("sreejith@x.com"), "sreejith@x.com"))
    }

    @Test
    fun `rename guard needs a signed-in email`() {
        assertFalse(shouldRenameGroupCreator("Sreejith", "Sreejith", listOf("sreejith@x.com"), null))
    }

    // ---- Gap #45: the push decides membership without a live Firestore ----

    @Test
    fun `push membership follows the email and the legacy name`() {
        val group = Group(
            members = listOf("Pooja", "sreejith"),
            memberEmails = listOf("pooja@x.com", "sreejith@x.com"),
            pendingMembers = listOf("Gopan")
        )
        assertTrue(CloudSyncManager.isUserMemberOrPending(group, "u1", "sreejith@x.com", "Sreejith"))
        assertTrue(CloudSyncManager.isUserMemberOrPending(group, "u2", "pooja@x.com", "Pooja"))
        // A pending invite counts as belonging to the group.
        assertTrue(CloudSyncManager.isUserMemberOrPending(group, "u3", "gopan@x.com", "Gopan"))
        // A stranger is not a member, so their uid is not kept in the document.
        assertFalse(CloudSyncManager.isUserMemberOrPending(group, "u9", "stranger@x.com", "Stranger"))
    }

    @Test
    fun `push membership accepts the local You marker and the creator`() {
        val selfGroup = Group(members = listOf("You"), createdBy = "You")
        assertTrue(CloudSyncManager.isUserMemberOrPending(selfGroup, "u1", "a@x.com", "A"))
        val legacyCreator = Group(members = listOf("Pooja"), createdBy = "Sreejith", memberEmails = listOf("pooja@x.com"))
        assertTrue(CloudSyncManager.isUserMemberOrPending(legacyCreator, "u2", "sreejith@x.com", "Sreejith"))
    }

    // ---- Gap #21/#22: conflicts and clock skew ----

    @Test
    fun `two edits of one expense are reported as a conflict`() {
        val mine = GroupExpense(id = "e1", title = "Dinner", amount = 20.0, updatedAt = 200)
        val theirs = GroupExpense(id = "e1", title = "Dinner", amount = 25.0, updatedAt = 300)
        assertEquals(listOf("Dinner"), CloudSyncManager.conflictingExpenseTitles(listOf(mine), listOf(theirs)))
        // Same timestamp means one copy was simply carried over.
        val same = theirs.copy(updatedAt = 200)
        assertTrue(CloudSyncManager.conflictingExpenseTitles(listOf(mine), listOf(same)).isEmpty())
        // Legacy rows with no stamp are not conflicts.
        val legacy = theirs.copy(updatedAt = 0)
        assertTrue(CloudSyncManager.conflictingExpenseTitles(listOf(mine.copy(updatedAt = 0)), listOf(legacy)).isEmpty())
    }

    @Test
    fun `a future clock is pulled back to now before a merge`() {
        val now = 1_000_000L
        assertEquals(now, CloudSyncManager.clampUpdatedAt(now + 60 * 60 * 1000L, now))
        assertEquals(now - 500L, CloudSyncManager.clampUpdatedAt(now - 500L, now))
        assertEquals(now + 1000L, CloudSyncManager.clampUpdatedAt(now + 1000L, now))
    }

    // ---- Gap #12/#13: ownership is an account, not a display name ----

    @Test
    fun `owner email decides ownership when two members share a name`() {
        val group = Group(
            members = listOf("Sreejith", "Sreejith"),
            memberEmails = listOf("a@x.com", "b@x.com"),
            createdBy = "Sreejith",
            ownerEmail = "a@x.com"
        )
        assertTrue(GroupOwnership.isOwner(group, "uidA", "A@x.com", "Sreejith"))
        assertFalse(GroupOwnership.isOwner(group, "uidB", "b@x.com", "Sreejith"))
    }

    @Test
    fun `owner email wins even when createdBy names someone else`() {
        val group = Group(
            members = listOf("Pooja", "Sreejith"),
            createdBy = "Pooja",
            ownerEmail = "sreejith@x.com"
        )
        assertTrue(GroupOwnership.isOwner(group, "u2", "sreejith@x.com", "Sreejith"))
        assertFalse(GroupOwnership.isOwner(group, "u1", "pooja@x.com", "Pooja"))
    }

    @Test
    fun `blank creator never owns the group`() {
        val group = Group(members = listOf("Sreejith", "Pooja"), createdBy = "")
        assertFalse(GroupOwnership.isOwner(group, "u1", "sreejith@x.com", "Sreejith"))
        assertFalse(GroupOwnership.isOwner(group, null, null, null))
    }

    @Test
    fun `legacy name value owns only while that name is unique`() {
        val unique = Group(members = listOf("Sreejith", "Pooja"), createdBy = "Sreejith")
        assertTrue(GroupOwnership.isOwner(unique, "u1", "sreejith@x.com", "Sreejith"))

        val duplicate = Group(members = listOf("Sreejith", "Sreejith"), createdBy = "Sreejith")
        assertFalse(GroupOwnership.isOwner(duplicate, "u1", "sreejith@x.com", "Sreejith"))
        assertFalse(GroupOwnership.isOwner(duplicate, "u2", "other@x.com", "Sreejith"))
    }

    @Test
    fun `uid and the local You marker still own older groups`() {
        val byUid = Group(members = listOf("Pooja"), createdBy = "uid-123")
        assertTrue(GroupOwnership.isOwner(byUid, "uid-123", "x@x.com", "Someone"))
        val byYou = Group(members = listOf("You"), createdBy = "You")
        assertTrue(GroupOwnership.isOwner(byYou, "u9", "x@x.com", "Someone"))
    }
}
