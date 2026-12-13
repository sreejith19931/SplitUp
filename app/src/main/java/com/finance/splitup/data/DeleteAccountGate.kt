package com.finance.splitup.data

/**
 * The check that runs BEFORE an account delete touches the cloud.
 *
 * A stolen, unlocked phone must not be able to erase an account and every
 * shared group in it. The delete first proves that the person holding the phone
 * knows the account password. An account that signs in with Google has no
 * password, so it needs a fresh sign-in instead.
 *
 * The decision is a pure function so the order "confirm, then erase" can be
 * tested without Firebase.
 */
object DeleteAccountGate {

    /** An account with a password must type it. */
    const val PASSWORD_REQUIRED =
        "Enter your account password to delete your account. Your data has not been deleted."

    /** Signing in with Google just now also proves it is you. */
    const val FRESH_SIGN_IN_REQUIRED =
        "Sign out and sign in with Google again, then delete the account. SplitUp must confirm it is you before it erases anything."

    /** A sign-in newer than this counts as proof for a Google account. */
    const val FRESH_SIGN_IN_MINUTES = 5L

    /**
     * Null means the delete may start. Otherwise the text says what to do.
     *
     * @param hasPasswordSignIn true when the account signs in with an email and
     *   a password, so the password can be checked.
     * @param password what the user typed on the delete screen.
     * @param minutesSinceSignIn how long ago the account last signed in, or
     *   null when the app cannot tell.
     */
    fun check(
        hasPasswordSignIn: Boolean,
        password: String?,
        minutesSinceSignIn: Long?
    ): String? = when {
        hasPasswordSignIn && password.isNullOrEmpty() -> PASSWORD_REQUIRED
        hasPasswordSignIn -> null
        minutesSinceSignIn == null || minutesSinceSignIn > FRESH_SIGN_IN_MINUTES ->
            FRESH_SIGN_IN_REQUIRED
        else -> null
    }
}
