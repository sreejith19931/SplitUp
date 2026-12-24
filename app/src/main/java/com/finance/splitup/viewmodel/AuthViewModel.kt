package com.finance.splitup.viewmodel

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.userProfileChangeRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

sealed interface AuthState {
    data object Loading : AuthState
    data object Unauthenticated : AuthState
    data object LocalDemo : AuthState
    data class EmailVerificationPending(val user: FirebaseUser) : AuthState
    data class Authenticated(val user: FirebaseUser) : AuthState
    data class Error(val message: String) : AuthState
}

class AuthViewModel(application: Application) : AndroidViewModel(application) {
    private val auth: FirebaseAuth? = try {
        if (FirebaseApp.getApps(application).isNotEmpty()) {
            FirebaseAuth.getInstance()
        } else {
            null
        }
    } catch (_: Exception) {
        null
    }

    private val currentUser: FirebaseUser?
        get() = try { auth?.currentUser } catch (_: Exception) { null }

    companion object {
        // R21: FinanceViewModel fires this when another device signed this phone out.
        private val _remoteSignOutEvents = MutableStateFlow(0)
        val remoteSignOutEvents: StateFlow<Int> = _remoteSignOutEvents.asStateFlow()
        fun notifyRemoteSignOut() {
            _remoteSignOutEvents.value = _remoteSignOutEvents.value + 1
        }
    }

    // Finding #16: a guest session survives the app being killed. Without this
    // flag a returning guest landed on the sign-in screen and lost the way back
    // to their local data.
    private val prefs by lazy {
        com.finance.splitup.data.EncryptedPrefs.getPreferences(getApplication(), "splitup_prefs")
    }

    private fun hasSavedGuestSession(): Boolean = try {
        prefs.getBoolean("guest_mode", false)
    } catch (_: Exception) {
        false
    }

    private fun rememberGuestSession(saved: Boolean) {
        try {
            prefs.edit().putBoolean("guest_mode", saved).apply()
        } catch (_: Exception) {}
    }

    private fun syncOneSignalUser(user: FirebaseUser?) {
        if (user == null) return
        try {
            com.onesignal.OneSignal.login(user.uid)
            user.email?.let { email ->
                if (email.isNotBlank()) {
                    com.onesignal.OneSignal.User.addEmail(email)
                }
            }
        } catch (e: Exception) {
            com.finance.splitup.data.AppLog.e("AuthViewModel", "Failed syncing OneSignal user identity", e)
        }
    }

    private val _authState = MutableStateFlow<AuthState>(
        try {
            val user = currentUser
            if (user != null) {
                if (user.isEmailVerified) {
                    syncOneSignalUser(user)
                    AuthState.Authenticated(user)
                } else {
                    AuthState.EmailVerificationPending(user)
                }
            } else if (hasSavedGuestSession()) {
                AuthState.LocalDemo
            } else {
                AuthState.Unauthenticated
            }
        } catch (_: Exception) {
            AuthState.Unauthenticated
        }
    )
    val authState: StateFlow<AuthState> = _authState.asStateFlow()

    init {
        viewModelScope.launch {
            remoteSignOutEvents.collect { event ->
                if (event > 0) {
                    try { stopEmailVerificationPolling() } catch (_: Exception) {}
                    rememberGuestSession(false)
                    try { com.onesignal.OneSignal.logout() } catch (_: Exception) {}
                    _authState.value = AuthState.Unauthenticated
                }
            }
        }
    }

    var errorMessage by mutableStateOf<String?>(
        if (auth == null) "Firebase is not configured." else null
    )
        private set

    var verificationMessage by mutableStateOf<String?>(null)
        private set

    var isResendingEmail by mutableStateOf(false)
        private set

    private var emailPollingJob: kotlinx.coroutines.Job? = null

    fun clearError() {
        errorMessage = null
    }

    fun setCustomError(msg: String) {
        errorMessage = msg
    }

    fun enterGuestMode() {
        errorMessage = null
        rememberGuestSession(true)
        _authState.value = AuthState.LocalDemo
    }

    /**
     * Finding #48 / #54: leave guest mode from Settings without deleting the
     * local data (signOut() clears the database). The local rows stay for a
     * later sign-in transfer.
     */
    fun exitGuestMode() {
        errorMessage = null
        rememberGuestSession(false)
        _authState.value = AuthState.Unauthenticated
    }

    fun isValidEmail(email: String): Boolean {
        return android.util.Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()
    }

    fun startEmailVerificationPolling() {
        emailPollingJob?.cancel()
        emailPollingJob = viewModelScope.launch {
            while (_authState.value is AuthState.EmailVerificationPending) {
                kotlinx.coroutines.delay(4000L)
                try {
                    val user = currentUser
                    user?.reload()?.await()
                    if (user != null && user.isEmailVerified) {
                        _authState.value = AuthState.Authenticated(user)
                        break
                    }
                } catch (_: Exception) {}
            }
        }
    }

    fun stopEmailVerificationPolling() {
        emailPollingJob?.cancel()
        emailPollingJob = null
    }

    fun signInWithGoogleToken(idToken: String) {
        rememberGuestSession(false)
        val firebaseAuth = auth
        if (firebaseAuth == null) {
            errorMessage = "Firebase is not configured."
            return
        }
        viewModelScope.launch {
            _authState.value = AuthState.Loading
            try {
                val credential = com.google.firebase.auth.GoogleAuthProvider.getCredential(idToken, null)
                val result = firebaseAuth.signInWithCredential(credential).await()
                val user = result.user
                if (user != null) {
                    try {
                        val db = com.google.firebase.firestore.FirebaseFirestore.getInstance()
                        val userMap = mutableMapOf<String, Any>("lastActive" to java.util.Date())
                        user.email?.let { userMap["email"] = it }
                        user.displayName?.let { userMap["name"] = it }
                        db.collection("users").document(user.uid).set(userMap, com.google.firebase.firestore.SetOptions.merge()).await()
                    } catch (_: Exception) {}
                    syncOneSignalUser(user)
                    _authState.value = AuthState.Authenticated(user)
                } else {
                    _authState.value = AuthState.Unauthenticated
                }
            } catch (e: Exception) {
                errorMessage = e.localizedMessage ?: "Google sign in failed"
                _authState.value = AuthState.Unauthenticated
            }
        }
    }

    fun signInWithEmail(email: String, pass: String) {
        rememberGuestSession(false)
        if (email.isBlank() || pass.isBlank()) {
            errorMessage = "Please fill in all fields"
            return
        }
        if (!isValidEmail(email)) {
            errorMessage = "Please enter a valid email address"
            return
        }
        val firebaseAuth = auth
        if (firebaseAuth == null) {
            errorMessage = "Firebase is not configured."
            return
        }
        viewModelScope.launch {
            _authState.value = AuthState.Loading
            try {
                val result = firebaseAuth.signInWithEmailAndPassword(email.trim(), pass).await()
                val user = result.user
                if (user != null) {
                    try {
                        val db = com.google.firebase.firestore.FirebaseFirestore.getInstance()
                        val userMap = mutableMapOf<String, Any>("lastActive" to java.util.Date())
                        user.email?.let { userMap["email"] = it }
                        user.displayName?.let { userMap["name"] = it } ?: run {
                            user.email?.substringBefore("@")?.let { userMap["name"] = it }
                        }
                        db.collection("users").document(user.uid).set(userMap, com.google.firebase.firestore.SetOptions.merge()).await()
                        try { com.finance.splitup.data.CloudSyncManager.updateUserLookup(userMap["name"] as? String, user.email) } catch (_: Exception) {}
                    } catch (_: Exception) {}
                    if (user.isEmailVerified) {
                        syncOneSignalUser(user)
                        _authState.value = AuthState.Authenticated(user)
                    } else {
                        _authState.value = AuthState.EmailVerificationPending(user)
                    }
                } else {
                    _authState.value = AuthState.Unauthenticated
                }
            } catch (e: Exception) {
                errorMessage = e.localizedMessage ?: "Sign in failed"
                _authState.value = AuthState.Unauthenticated
            }
        }
    }

    fun signUpWithEmail(email: String, pass: String, displayName: String = "") {
        rememberGuestSession(false)
        if (email.isBlank() || pass.isBlank()) {
            errorMessage = "Please fill in all fields"
            return
        }
        if (!isValidEmail(email)) {
            errorMessage = "Please enter a valid email address"
            return
        }
        val firebaseAuth = auth
        if (firebaseAuth == null) {
            errorMessage = "Firebase is not configured."
            return
        }
        viewModelScope.launch {
            _authState.value = AuthState.Loading
            try {
                val result = firebaseAuth.createUserWithEmailAndPassword(email.trim(), pass).await()
                val user = result.user
                if (user != null) {
                    val nameToSave = if (displayName.isNotBlank()) displayName else email.substringBefore("@")
                    if (displayName.isNotBlank()) {
                        val profileUpdates = userProfileChangeRequest {
                            this.displayName = displayName
                        }
                        user.updateProfile(profileUpdates).await()
                    }
                    try {
                        val db = com.google.firebase.firestore.FirebaseFirestore.getInstance()
                        val userMap = mutableMapOf<String, Any>(
                            "lastActive" to java.util.Date(),
                            "createdAt" to java.util.Date(),
                            "defaultCurrency" to "EUR"
                        )
                        user.email?.let { userMap["email"] = it }
                        userMap["name"] = nameToSave
                        db.collection("users").document(user.uid).set(userMap, com.google.firebase.firestore.SetOptions.merge()).await()
                    } catch (_: Exception) {}
                    user.sendEmailVerification().await()
                    _authState.value = AuthState.EmailVerificationPending(user)
                } else {
                    _authState.value = AuthState.Unauthenticated
                }
            } catch (e: FirebaseAuthUserCollisionException) {
                errorMessage = "An account already exists with $email. If you previously signed in using Google, please tap 'Sign in with Google'."
                _authState.value = AuthState.Unauthenticated
            } catch (e: Exception) {
                val msg = e.localizedMessage ?: "Sign up failed"
                if (msg.contains("already in use", ignoreCase = true) || msg.contains("collision", ignoreCase = true) || msg.contains("exists", ignoreCase = true)) {
                    errorMessage = "An account already exists with $email. If you signed up using Google, please tap 'Sign in with Google'."
                } else {
                    errorMessage = msg
                }
                _authState.value = AuthState.Unauthenticated
            }
        }
    }

    fun resendEmailVerification() {
        val user = currentUser
        if (user == null) {
            verificationMessage = "No user logged in."
            return
        }
        viewModelScope.launch {
            isResendingEmail = true
            verificationMessage = null
            try {
                user.reload().await()
                user.sendEmailVerification().await()
                verificationMessage = "Verification email sent! Check your inbox (and spam folder)."
            } catch (e: com.google.firebase.FirebaseTooManyRequestsException) {
                verificationMessage = "Please wait a moment before requesting another email (rate-limited by Firebase)."
            } catch (e: Exception) {
                verificationMessage = e.localizedMessage ?: "Failed to resend email."
            } finally {
                isResendingEmail = false
            }
        }
    }

    fun checkEmailVerificationStatus() {
        viewModelScope.launch {
            verificationMessage = null
            try {
                val user = currentUser
                user?.reload()?.await()
                if (user != null && user.isEmailVerified) {
                    _authState.value = AuthState.Authenticated(user)
                } else if (user != null) {
                    verificationMessage = "Email not verified yet. Please check your inbox and click the verification link."
                    _authState.value = AuthState.EmailVerificationPending(user)
                }
            } catch (e: Exception) {
                verificationMessage = e.localizedMessage ?: "Failed to check verification status"
            }
        }
    }

    fun signInWithCredential(credential: com.google.firebase.auth.AuthCredential) {
        rememberGuestSession(false)
        val firebaseAuth = auth
        if (firebaseAuth == null) {
            errorMessage = "Firebase is not configured."
            return
        }
        viewModelScope.launch {
            _authState.value = AuthState.Loading
            try {
                val result = firebaseAuth.signInWithCredential(credential).await()
                val user = result.user
                if (user != null) {
                    _authState.value = AuthState.Authenticated(user)
                } else {
                    _authState.value = AuthState.Unauthenticated
                }
            } catch (e: Exception) {
                errorMessage = e.localizedMessage ?: "Google sign in failed"
                _authState.value = AuthState.Unauthenticated
            }
        }
    }

    /**
     * Step 1 of account deletion: prove it is the account holder.
     *
     * Runs the password / fresh-sign-in gate and re-authenticates BEFORE any
     * cloud record (including shared group ownership) is touched. Only when
     * this succeeds should the caller transfer groups and then call
     * [deleteAccount] with `alreadyVerified = true`.
     */
    fun verifyAccountDeletion(
        password: String?,
        onVerified: () -> Unit,
        onError: (String) -> Unit
    ) {
        val user = currentUser
        if (user == null) {
            onError("No logged in user found.")
            return
        }
        val hasPasswordSignIn = try {
            user.providerData.any { it.providerId == "password" }
        } catch (_: Exception) {
            true
        }
        val minutesSinceSignIn = try {
            val last = user.metadata?.lastSignInTimestamp ?: 0L
            if (last <= 0L) null else (System.currentTimeMillis() - last) / 60_000L
        } catch (_: Exception) {
            null
        }
        com.finance.splitup.data.DeleteAccountGate
            .check(hasPasswordSignIn, password, minutesSinceSignIn)
            ?.let { message ->
                onError(message)
                return
            }
        if (!hasPasswordSignIn) {
            onVerified()
            return
        }
        viewModelScope.launch {
            try {
                val credential = com.google.firebase.auth.EmailAuthProvider.getCredential(
                    user.email.orEmpty(),
                    password.orEmpty()
                )
                user.reauthenticate(credential).await()
                onVerified()
            } catch (e: com.google.firebase.auth.FirebaseAuthInvalidCredentialsException) {
                onError("That password is not correct. Your account was not deleted.")
            } catch (e: Exception) {
                onError("SplitUp could not confirm your password. Your account was not deleted. Check your internet connection and try again.")
            }
        }
    }

    fun deleteAccount(
        password: String? = null,
        alreadyVerified: Boolean = false,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        val user = currentUser
        if (user == null) {
            onError("No logged in user found.")
            return
        }
        // 0. Confirm it is the account holder BEFORE any cloud record goes.
        //    A stolen unlocked phone must not be able to erase the account.
        val hasPasswordSignIn = try {
            user.providerData.any { it.providerId == "password" }
        } catch (_: Exception) {
            true
        }
        if (!alreadyVerified) {
            val minutesSinceSignIn = try {
                val last = user.metadata?.lastSignInTimestamp ?: 0L
                if (last <= 0L) null else (System.currentTimeMillis() - last) / 60_000L
            } catch (_: Exception) {
                null
            }
            com.finance.splitup.data.DeleteAccountGate
                .check(hasPasswordSignIn, password, minutesSinceSignIn)
                ?.let { message ->
                    onError(message)
                    return
                }
        }
        viewModelScope.launch {
            _authState.value = AuthState.Loading
            try {
                if (!alreadyVerified && hasPasswordSignIn) {
                    // A wrong password stops here: nothing has been removed yet.
                    try {
                        val credential = com.google.firebase.auth.EmailAuthProvider.getCredential(
                            user.email.orEmpty(),
                            password.orEmpty()
                        )
                        user.reauthenticate(credential).await()
                    } catch (e: com.google.firebase.auth.FirebaseAuthInvalidCredentialsException) {
                        _authState.value = AuthState.Authenticated(user)
                        onError("That password is not correct. Your account was not deleted.")
                        return@launch
                    } catch (e: Exception) {
                        _authState.value = AuthState.Authenticated(user)
                        onError("SplitUp could not confirm your password. Your account was not deleted. Check your internet connection and try again.")
                        return@launch
                    }
                }
                val uid = user.uid
                // 1. Wipe cloud data FIRST, while the session is still valid.
                //    Deleting the auth user revokes the token and every Firestore
                //    call below would then be denied by the rules — permanently
                //    orphaning the user's data (a Play review failure and a
                //    privacy-policy violation).
                val cloudWipe = com.finance.splitup.data.CloudSyncManager.deleteUserCloudData(uid)
                if (!cloudWipe.ok) {
                    // Item 3: the auth user stays while cloud records remain.
                    // Deleting it would revoke the token and strand that data
                    // with no way for the user to remove it.
                    _authState.value = AuthState.Authenticated(user)
                    onError(com.finance.splitup.data.AccountDeletion.notDeletedMessage(cloudWipe))
                    return@launch
                }
                com.finance.splitup.data.CloudSyncManager.stopListeningForIncomingNotifications()

                // 2. Delete the Firebase Auth account. Some providers require a
                //    recent sign-in; the data is already gone at this point, so
                //    tell the user exactly that and how to finish.
                try {
                    user.delete().await()
                } catch (e: com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException) {
                    try { com.onesignal.OneSignal.logout() } catch (_: Exception) {}
                    try { auth?.signOut() } catch (_: Exception) {}
                    try {
                        val app = getApplication<Application>()
                        val database = com.finance.splitup.data.db.AppDatabase.getDatabase(app)
                        database.financeDao().clearAllLocalData()
                    } catch (_: Exception) {}
                    _authState.value = AuthState.Unauthenticated
                    onError("Your data has been deleted. Sign back in and tap Delete Account once more to remove the account itself (security re-verification required).")
                    return@launch
                }

                // 3. Clear local DB and all per-user files/prefs.
                try {
                    val app = getApplication<Application>()
                    com.finance.splitup.data.LocalDataWipe.wipe(app)
                    val database = com.finance.splitup.data.db.AppDatabase.getDatabase(app)
                    database.financeDao().clearAllLocalData()
                } catch (e: Exception) {
                    com.finance.splitup.data.AppLog.e("AuthViewModel", "Failed to clear local DB on account deletion", e)
                }
                try { com.onesignal.OneSignal.logout() } catch (_: Exception) {}
                _authState.value = AuthState.Unauthenticated
                onSuccess()
            } catch (e: Exception) {
                onError(e.localizedMessage ?: "Account deletion failed. Please try again.")
                _authState.value = AuthState.Authenticated(user)
            }
        }
    }

    fun updateDisplayName(newName: String, onSuccess: () -> Unit, onError: (String) -> Unit) {
        val user = currentUser
        if (user == null) {
            onError("No user logged in")
            return
        }
        viewModelScope.launch {
            try {
                val profileUpdates = userProfileChangeRequest {
                    this.displayName = newName
                }
                user.updateProfile(profileUpdates).await()
                onSuccess()
            } catch (e: Exception) {
                onError(e.localizedMessage ?: "Failed to update display name")
            }
        }
    }

    fun sendPasswordResetEmail(
        email: String,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        if (email.isBlank()) {
            onError("Please enter your email address above first")
            return
        }
        viewModelScope.launch {
            try {
                auth?.sendPasswordResetEmail(email)?.await()
                onSuccess("Password reset email sent to $email. Please check your inbox.")
            } catch (e: Exception) {
                onError(e.localizedMessage ?: "Failed to send password reset email")
            }
        }
    }

    fun updatePassword(
        newPassword: String,
        sendEmailNotification: Boolean = true,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        val user = currentUser
        if (user == null) {
            onError("No user logged in")
            return
        }
        viewModelScope.launch {
            try {
                user.updatePassword(newPassword).await()
                val userEmail = user.email
                if (sendEmailNotification && !userEmail.isNullOrBlank()) {
                    try {
                        auth?.sendPasswordResetEmail(userEmail)?.await()
                    } catch (_: Exception) {}
                }
                onSuccess()
            } catch (e: com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException) {
                onError("Recent login required. Please sign out and sign back in before changing password.")
            } catch (e: Exception) {
                onError(e.localizedMessage ?: "Failed to update password")
            }
        }
    }

    /**
     * Signs out after one final cloud sync.
     *
     * If the sync fails while unsynced edits or pending deletes are still
     * waiting, the sign-out is aborted and [onSyncFailed] runs instead of
     * wiping the local data (see [com.finance.splitup.data.SignOutPolicy]).
     */
    fun signOut(
        onSyncFailed: () -> Unit = {},
        onComplete: () -> Unit = {}
    ) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            var syncOk = false
            var repository: com.finance.splitup.data.repository.FinanceRepository? = null
            try {
                val database = com.finance.splitup.data.db.AppDatabase.getDatabase(app)
                repository = com.finance.splitup.data.repository.OfflineFirstFinanceRepository(database.financeDao())
                syncOk = com.finance.splitup.data.CloudSyncManager.performCloudSync(repository, app)
            } catch (e: Exception) {
                com.finance.splitup.data.AppLog.e("AuthViewModel", "Failed final sync on sign out", e)
            }
            val unsynced = com.finance.splitup.data.CloudSyncManager.hasUnsyncedLocalData(repository, app)
            if (!com.finance.splitup.data.SignOutPolicy.canWipeLocalData(syncOk, unsynced)) {
                com.finance.splitup.data.AppLog.w(
                    "AuthViewModel",
                    "Sign-out stopped: unsynced data could not be uploaded"
                )
                onSyncFailed()
                return@launch
            }
            rememberGuestSession(false)
            try {
                stopEmailVerificationPolling()
                com.finance.splitup.data.CloudSyncManager.stopListeningForIncomingNotifications()
            } catch (_: Exception) {}
            try {
                com.finance.splitup.data.LocalDataWipe.wipe(app)
                val database = com.finance.splitup.data.db.AppDatabase.getDatabase(app)
                database.financeDao().clearAllLocalData()
            } catch (e: Exception) {
                com.finance.splitup.data.AppLog.e("AuthViewModel", "Failed to clear local DB on sign out", e)
            }
            try {
                auth?.signOut()
            } catch (_: Exception) {}
            try {
                com.onesignal.OneSignal.logout()
            } catch (_: Exception) {}
            _authState.value = AuthState.Unauthenticated
            onComplete()
        }
    }
}
