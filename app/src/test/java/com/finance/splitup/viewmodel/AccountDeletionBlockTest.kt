package com.finance.splitup.viewmodel

import com.finance.splitup.data.Group
import com.finance.splitup.data.GroupMember
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Delete Account must not remove the auth user while a group this account
 * owns still has no next owner.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AccountDeletionBlockTest {

    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // The group stores each member's account id: the transfer is picked by id.
    private fun ownedGroup(members: List<String>, emails: List<String>) = Group(
        id = "g1",
        name = "Saturday Plan",
        type = "Trip",
        members = members,
        memberEmails = emails,
        memberUids = emails.map { "uid-" + it.substringBefore('@') },
        memberAccounts = members.zip(emails) { name, email ->
            GroupMember("uid-" + email.substringBefore('@'), name, email)
        },
        createdBy = "Sreejith",
        ownerEmail = "me@x.com"
    )

    @Test
    fun theDeleteIsBlockedWhenTheOwnerHasNoOtherMemberWithAnEmail() = runTest {
        val viewModel = FinanceViewModel()
        viewModel._groupsFallback.value = listOf(ownedGroup(listOf("Sreejith"), listOf("me@x.com")))

        val blocked = viewModel.prepareAccountDeletion("me@x.com")

        assertEquals(1, blocked.size)
        assertTrue(blocked.first(), blocked.first().contains("Saturday Plan"))
        assertTrue(blocked.first(), blocked.first().contains("no other member has an email address"))
    }

    @Test
    fun theDeleteIsNotBlockedWhenTheGroupIsHandedOver() = runTest {
        val viewModel = FinanceViewModel()
        viewModel._groupsFallback.value = listOf(
            ownedGroup(listOf("Sreejith", "Pooja"), listOf("me@x.com", "pooja@x.com"))
        )

        val blocked = viewModel.prepareAccountDeletion("me@x.com")

        assertTrue(blocked.toString(), blocked.isEmpty())
        val group = viewModel.groups.value.first { it.id == "g1" }
        assertEquals("pooja@x.com", group.ownerEmail)
        assertEquals("Pooja", group.createdBy)
    }

    @Test
    fun aGroupOwnedBySomeoneElseIsNotTouched() = runTest {
        val viewModel = FinanceViewModel()
        viewModel._groupsFallback.value = listOf(
            ownedGroup(listOf("Sreejith", "Pooja"), listOf("me@x.com", "pooja@x.com"))
                .copy(ownerEmail = "pooja@x.com", createdBy = "Pooja")
        )

        val blocked = viewModel.prepareAccountDeletion("me@x.com")

        assertTrue(blocked.isEmpty())
        assertEquals("pooja@x.com", viewModel.groups.value.first().ownerEmail)
    }
}
