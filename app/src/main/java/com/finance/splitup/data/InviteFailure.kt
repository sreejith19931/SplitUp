package com.finance.splitup.data

import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.TimeoutCancellationException
import java.io.IOException

/**
 * Why an invite step failed, so the message can name the real cause.
 *
 * A write refused by the rules is not a connection problem. Telling the user to
 * "try again when online" would be wrong: no connection fixes a missing rule.
 */
enum class InviteFailure {
    /** It worked. */
    None,

    /** The deployed rules refuse this build. Update the app, or deploy the rules. */
    Permission,

    /** No connection, or the server did not answer in time. */
    Network,

    /** Anything else. */
    Other
}

/** The answer to "open this invite link": a preview, or why there is none. */
data class InviteOpen(
    val preview: InvitePreview?,
    val failure: InviteFailure
) {
    /** The token is unknown, used or past its 7 days. */
    val isDeadToken: Boolean get() = preview == null && failure == InviteFailure.None
}

object InviteFailures {

    /** Maps a thrown error to the message the user should see. */
    fun of(error: Throwable?): InviteFailure = when {
        error == null -> InviteFailure.Other
        error is FirebaseFirestoreException -> when (error.code) {
            FirebaseFirestoreException.Code.PERMISSION_DENIED,
            FirebaseFirestoreException.Code.UNAUTHENTICATED -> InviteFailure.Permission

            FirebaseFirestoreException.Code.UNAVAILABLE,
            FirebaseFirestoreException.Code.DEADLINE_EXCEEDED,
            FirebaseFirestoreException.Code.CANCELLED,
            FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED -> InviteFailure.Network

            else -> InviteFailure.Other
        }
        error is TimeoutCancellationException -> InviteFailure.Network
        error is IOException -> InviteFailure.Network
        else -> InviteFailure.Other
    }
}
