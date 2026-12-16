package com.finance.splitup.data

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The delete path: every cloud area is cleared, and one failed area is
 * reported so the caller can stop before the auth user is deleted.
 */
class AccountDeletionTest {

    private class FakeEraser(
        private val failing: Set<String> = emptySet(),
        private val throwing: String? = null
    ) : AccountEraser {
        val calls = mutableListOf<String>()
        var emailSeen: String? = null

        override suspend fun deletePrivateData(uid: String, email: String?): List<String> {
            calls += AccountDeletion.PRIVATE_DATA
            emailSeen = email
            if (throwing == AccountDeletion.PRIVATE_DATA) error("network down")
            return if (AccountDeletion.PRIVATE_DATA in failing) listOf("users/$uid/expenses") else emptyList()
        }

        override suspend fun deleteReceiptImages(uid: String, email: String?): List<String> {
            calls += AccountDeletion.RECEIPTS
            return if (AccountDeletion.RECEIPTS in failing) listOf("receipts") else emptyList()
        }

        override suspend fun deleteLookup(uid: String, email: String?): List<String> {
            calls += AccountDeletion.LOOKUP
            return if (AccountDeletion.LOOKUP in failing) listOf("user_lookup") else emptyList()
        }

        override suspend fun deleteApprovalRequests(uid: String, email: String?): List<String> {
            calls += AccountDeletion.APPROVALS
            return if (AccountDeletion.APPROVALS in failing) listOf("approval_requests") else emptyList()
        }

        override suspend fun leaveGroupsAndCleanup(uid: String, email: String?): List<String> {
            calls += AccountDeletion.GROUPS
            return if (AccountDeletion.GROUPS in failing) listOf("groups") else emptyList()
        }
    }

    @Test
    fun everyCloudAreaIsCleared() = runTest {
        val fake = FakeEraser()
        val result = AccountDeletion.run("uid-1", "me@x.com", fake)

        assertTrue(result.ok)
        assertEquals(
            listOf(
                AccountDeletion.PRIVATE_DATA,
                AccountDeletion.RECEIPTS,
                AccountDeletion.LOOKUP,
                AccountDeletion.APPROVALS,
                AccountDeletion.GROUPS
            ),
            fake.calls
        )
        // The lookup and the approval requests are found by the account email.
        assertEquals("me@x.com", fake.emailSeen)
    }

    @Test
    fun oneFailedAreaIsReportedAndTheOtherAreasStillRun() = runTest {
        val fake = FakeEraser(failing = setOf(AccountDeletion.LOOKUP))
        val result = AccountDeletion.run("uid-1", "me@x.com", fake)

        assertFalse(result.ok)
        assertEquals(listOf(AccountDeletion.LOOKUP), result.failedSteps)
        assertEquals(5, fake.calls.size)
    }

    @Test
    fun anExceptionIsReportedInsteadOfCrashingTheDelete() = runTest {
        val fake = FakeEraser(throwing = AccountDeletion.PRIVATE_DATA)
        val result = AccountDeletion.run("uid-1", "me@x.com", fake)

        assertFalse(result.ok)
        assertEquals(listOf(AccountDeletion.PRIVATE_DATA), result.failedSteps)
        assertEquals("network down", result.firstProblem)
        // The rest was still attempted.
        assertEquals(5, fake.calls.size)
    }

    @Test
    fun theStoppedDeleteSaysTheAccountWasNotDeleted() = runTest {
        val fake = FakeEraser(failing = setOf(AccountDeletion.GROUPS))
        val result = AccountDeletion.run("uid-1", "me@x.com", fake)

        val message = AccountDeletion.notDeletedMessage(result)
        assertTrue(message, message.contains("was not deleted"))
        assertTrue(message, message.contains(AccountDeletion.GROUPS))
        assertTrue(message, message.contains("try again"))
        // It must not claim that anything was removed, and must not lie that
        // nothing was removed either: earlier steps may already have run.
        assertFalse(message, message.contains("deleted successfully"))
        assertFalse(message, message.contains("Nothing was removed"))
        assertTrue(message, message.contains("may already have been removed"))
    }

    @Test
    fun theReceiptPhotosAreClearedAndAFailureThereStopsTheDelete() = runTest {
        val fake = FakeEraser(failing = setOf(AccountDeletion.RECEIPTS))
        val result = AccountDeletion.run("uid-1", "me@x.com", fake)

        assertFalse(result.ok)
        assertEquals(listOf(AccountDeletion.RECEIPTS), result.failedSteps)
        assertTrue(result.failedSteps.first().contains("receipt"))
    }

    @Test
    fun lookupDeleteReadsAndDeletesTheExactEmailDocument() = runTest {
        val ops = mutableListOf<String>()

        val deleted = CloudSyncManager.deleteExactLookupDocument(
            email = "  Me@Example.com ",
            documentExists = { id -> ops += "read:$id"; true },
            deleteDocument = { id -> ops += "delete:$id" }
        )

        assertTrue(deleted)
        assertEquals(listOf("read:me@example.com", "delete:me@example.com"), ops)
    }

    @Test
    fun lookupDeleteDoesNothingWhenTheExactDocumentIsMissing() = runTest {
        val ops = mutableListOf<String>()

        val deleted = CloudSyncManager.deleteExactLookupDocument(
            email = "missing@example.com",
            documentExists = { id -> ops += "read:$id"; false },
            deleteDocument = { id -> ops += "delete:$id" }
        )

        assertFalse(deleted)
        assertEquals(listOf("read:missing@example.com"), ops)
    }

    @Test
    fun lookupDeleteIgnoresABlankEmail() = runTest {
        val ops = mutableListOf<String>()

        val deleted = CloudSyncManager.deleteExactLookupDocument(
            email = "  ",
            documentExists = { id -> ops += "read:$id"; true },
            deleteDocument = { id -> ops += "delete:$id" }
        )

        assertFalse(deleted)
        assertTrue(ops.isEmpty())
    }

    @Test
    fun aBlankEmailStillClearsPrivateDataAndGroups() = runTest {
        val fake = FakeEraser()
        val result = AccountDeletion.run("uid-1", null, fake)

        assertTrue(result.ok)
        assertTrue(fake.calls.contains(AccountDeletion.PRIVATE_DATA))
        assertTrue(fake.calls.contains(AccountDeletion.GROUPS))
    }
}
