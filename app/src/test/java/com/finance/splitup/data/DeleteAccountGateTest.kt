package com.finance.splitup.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Nothing may be erased before the app knows it is the account holder. These
 * cases are checked before any cloud record is touched.
 */
class DeleteAccountGateTest {

    @Test
    fun aPasswordAccountMustTypeItsPassword() {
        val message = DeleteAccountGate.check(
            hasPasswordSignIn = true,
            password = null,
            minutesSinceSignIn = 1
        )

        assertEquals(DeleteAccountGate.PASSWORD_REQUIRED, message)
    }

    @Test
    fun aBlankPasswordIsRefused() {
        val message = DeleteAccountGate.check(
            hasPasswordSignIn = true,
            password = "",
            minutesSinceSignIn = 1
        )

        assertEquals(DeleteAccountGate.PASSWORD_REQUIRED, message)
    }

    @Test
    fun aPasswordAccountWithAPasswordMayStart() {
        assertNull(
            DeleteAccountGate.check(
                hasPasswordSignIn = true,
                password = "secret",
                minutesSinceSignIn = 60
            )
        )
    }

    @Test
    fun aGoogleAccountWithAFreshSignInMayStart() {
        assertNull(
            DeleteAccountGate.check(
                hasPasswordSignIn = false,
                password = null,
                minutesSinceSignIn = 2
            )
        )
    }

    @Test
    fun aGoogleAccountWithAnOldSignInMustSignInAgain() {
        assertEquals(
            DeleteAccountGate.FRESH_SIGN_IN_REQUIRED,
            DeleteAccountGate.check(
                hasPasswordSignIn = false,
                password = null,
                minutesSinceSignIn = 120
            )
        )
    }

    @Test
    fun aGoogleAccountWithNoKnownSignInTimeMustSignInAgain() {
        assertEquals(
            DeleteAccountGate.FRESH_SIGN_IN_REQUIRED,
            DeleteAccountGate.check(
                hasPasswordSignIn = false,
                password = null,
                minutesSinceSignIn = null
            )
        )
    }

    @Test
    fun theMessageSaysNothingWasDeleted() {
        assertEquals(
            true,
            DeleteAccountGate.PASSWORD_REQUIRED.contains("not been deleted")
        )
    }
}
