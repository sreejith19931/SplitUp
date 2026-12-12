package com.finance.splitup.data

import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/**
 * A write refused by the rules must not show the connection message.
 */
class InviteFailureTest {

    private fun firestore(code: FirebaseFirestoreException.Code) =
        FirebaseFirestoreException("refused", code)

    @Test
    fun aRefusedWriteIsAPermissionProblem() {
        assertEquals(
            InviteFailure.Permission,
            InviteFailures.of(firestore(FirebaseFirestoreException.Code.PERMISSION_DENIED))
        )
        assertEquals(
            InviteFailure.Permission,
            InviteFailures.of(firestore(FirebaseFirestoreException.Code.UNAUTHENTICATED))
        )
    }

    @Test
    fun anUnreachableServerIsAConnectionProblem() {
        assertEquals(
            InviteFailure.Network,
            InviteFailures.of(firestore(FirebaseFirestoreException.Code.UNAVAILABLE))
        )
        assertEquals(
            InviteFailure.Network,
            InviteFailures.of(firestore(FirebaseFirestoreException.Code.DEADLINE_EXCEEDED))
        )
    }

    @Test
    fun anOfflineErrorIsAConnectionProblem() {
        assertEquals(InviteFailure.Network, InviteFailures.of(IOException("offline")))
    }

    @Test
    fun aTimeoutIsAConnectionProblem() = runTest {
        val error = try {
            withTimeout(1) { delay(1_000) }
            null
        } catch (e: TimeoutCancellationException) {
            e
        }
        assertTrue(error is TimeoutCancellationException)
        assertEquals(InviteFailure.Network, InviteFailures.of(error))
    }

    @Test
    fun anythingElseIsOther() {
        assertEquals(InviteFailure.Other, InviteFailures.of(IllegalStateException("odd")))
        assertEquals(InviteFailure.Other, InviteFailures.of(null))
    }

    @Test
    fun aNullPreviewWithoutAFailureIsADeadToken() {
        assertTrue(InviteOpen(null, InviteFailure.None).isDeadToken)
        assertFalse(InviteOpen(null, InviteFailure.Permission).isDeadToken)
    }
}
