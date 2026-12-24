package com.finance.splitup.viewmodel

import android.app.Application
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.finance.splitup.R
import com.finance.splitup.data.Currencies
import com.finance.splitup.data.Expense
import com.finance.splitup.data.ExpenseCategories
import com.finance.splitup.data.Group
import com.finance.splitup.data.GroupExpense
import com.finance.splitup.data.Settlement
import com.finance.splitup.data.withDocumentId
import com.finance.splitup.data.db.AppDatabase
import com.finance.splitup.data.repository.FinanceRepository
import com.finance.splitup.data.repository.OfflineFirstFinanceRepository
import com.finance.splitup.domain.CalculateGroupSettlementsUseCase
import com.finance.splitup.domain.DetectCategoryUseCase
import com.finance.splitup.domain.CalculateGroupMetricsUseCase
import com.finance.splitup.ui.state.DashboardUiState
import com.finance.splitup.ui.state.GroupDetailUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json

class FinanceViewModel @JvmOverloads constructor(
    application: Application? = null,
    repositoryOverride: FinanceRepository? = null,
    /** Cloud copy timestamps for a restore. Null keeps the restore local-only. */
    private val restoreCloudSnapshot: (suspend (List<String>) -> com.finance.splitup.data.RestoreCloudSnapshot?)? =
        if (application != null) {
            { groupIds -> com.finance.splitup.data.CloudSyncManager.fetchRestoreSnapshot(groupIds) }
        } else null
) : AndroidViewModel(application ?: DummyApplication()) {

    private class DummyApplication : Application()

    internal val repository: FinanceRepository? = repositoryOverride ?: application?.let {
        OfflineFirstFinanceRepository(AppDatabase.getDatabase(it).financeDao())
    }

    val calculateGroupSettlementsUseCase = CalculateGroupSettlementsUseCase()
    val detectCategoryUseCase = DetectCategoryUseCase()
    val calculateGroupMetricsUseCase = CalculateGroupMetricsUseCase()

    private val prefs = application?.let { com.finance.splitup.data.EncryptedPrefs.getPreferences(it, "splitup_prefs") }

    private val _dismissedNotifications = MutableStateFlow<Set<String>>(
        prefs?.getStringSet("dismissed_notifications", emptySet()) ?: emptySet()
    )
    val dismissedNotifications: StateFlow<Set<String>> = _dismissedNotifications.asStateFlow()

    // Payment-detector inbox: detected payments awaiting review. The service
    // writes through PendingPaymentStore; this flow mirrors it for the UI.
    private val _pendingPayments = MutableStateFlow<List<com.finance.splitup.data.PendingPayment>>(
        application?.let { com.finance.splitup.data.PendingPaymentStore.load(it) } ?: emptyList()
    )
    val pendingPayments: StateFlow<List<com.finance.splitup.data.PendingPayment>> = _pendingPayments.asStateFlow()

    fun refreshPendingPayments() {
        _pendingPayments.value = com.finance.splitup.data.PendingPaymentStore.load(getApplication())
    }

    fun removePendingPayment(id: String) {
        _pendingPayments.value = com.finance.splitup.data.PendingPaymentStore.remove(getApplication(), id)
    }

    fun dismissNotifications(keys: Collection<String>) {
        _dismissedNotifications.update { current ->
            val updated = current + keys
            prefs?.edit()?.putStringSet("dismissed_notifications", updated)?.apply()
            updated
        }
    }

    fun clearDismissedNotifications() {
        _dismissedNotifications.value = emptySet()
        prefs?.edit()?.remove("dismissed_notifications")?.apply()
    }

    var currentExtractedReceipt: com.finance.splitup.data.ExtractedReceipt? = null
    /** Gap #29: path of the scanned image that belongs to the next saved expense. */
    var currentReceiptImagePath: String? = null
    var targetGroupIdForReceipt: String? = null
    var budgetWarningMessage by mutableStateOf<String?>(null)
    var themeMode by mutableStateOf(
        try {
            val saved = prefs?.getString("theme_mode", "SYSTEM") ?: "SYSTEM"
            com.finance.splitup.ui.theme.ThemeMode.valueOf(saved)
        } catch (_: Exception) {
            com.finance.splitup.ui.theme.ThemeMode.SYSTEM
        }
    )
    var isBiometricLockEnabled by mutableStateOf(prefs?.getBoolean("biometrics_enabled", false) ?: false)
    var biometricLockTimeoutMins by androidx.compose.runtime.mutableIntStateOf(prefs?.getInt("biometric_timeout_mins", 0) ?: 0)
    var defaultCurrency by mutableStateOf(prefs?.getString("default_currency", Currencies.EUR) ?: Currencies.EUR)

    private val _registeredUserEmails = MutableStateFlow<Set<String>>(emptySet())
    val registeredUserEmails: StateFlow<Set<String>> = _registeredUserEmails.asStateFlow()

    private val _registeredUsers = MutableStateFlow<List<com.finance.splitup.data.AppContact>>(emptyList())
    val registeredUsers: StateFlow<List<com.finance.splitup.data.AppContact>> = _registeredUsers.asStateFlow()

    /** A payment portal (PayPal/Venmo/Revolut/UPI) was opened but the user has
     *  not confirmed the payment yet. Held in the VIEWMODEL so it survives the
     *  activity being destroyed while the portal app is in the foreground.
     *  Recording happens ONLY via confirmPendingPortalPayment(). */
    data class PendingPortalPayment(
        val portal: String,
        val groupId: String,
        val groupName: String,
        val payer: String,
        val payee: String,
        val amount: Double,
        val currency: String
    )
    private val _pendingPortalPayment = MutableStateFlow<PendingPortalPayment?>(null)
    val pendingPortalPayment: StateFlow<PendingPortalPayment?> = _pendingPortalPayment.asStateFlow()

    fun markPendingPortalPayment(payment: PendingPortalPayment) {
        _pendingPortalPayment.value = payment
    }

    fun clearPendingPortalPayment() {
        _pendingPortalPayment.value = null
    }

    fun confirmPendingPortalPayment() {
        val p = _pendingPortalPayment.value ?: return
        _pendingPortalPayment.value = null
        val g = groups.value.find { it.id == p.groupId } ?: run {
            com.finance.splitup.data.UiMessage.show("${p.groupName} is no longer available — payment not recorded.")
            return
        }
        recordSettlementPayment(
            group = g,
            payer = p.payer,
            payee = p.payee,
            amount = p.amount,
            currency = p.currency,
            onResult = { isPending ->
                if (isPending) {
                    com.finance.splitup.data.UiMessage.showLong("Settlement payment request sent to ${p.payee} for approval!")
                } else {
                    com.finance.splitup.data.UiMessage.show("Payment of ${Currencies.getSymbol(p.currency)}${com.finance.splitup.data.LocaleFormats.fixed2(p.amount)} from ${p.payer} to ${p.payee} recorded!")
                }
            }
        )
    }

    private val _recentFriends = MutableStateFlow<List<com.finance.splitup.data.AppContact>>(emptyList())
    val recentFriends: StateFlow<List<com.finance.splitup.data.AppContact>> = _recentFriends.asStateFlow()

    init {
        loadRecentFriends()
    }

    private var deferredLaunchWorkStarted = false
    /** Account the auth-dependent launch work (cloud sync, listeners, lookups)
     *  last ran for; a guest session is keyed as "local". */
    private var authWorkKey: String? = null
    private var pendingApprovalsJob: kotlinx.coroutines.Job? = null

    /** Firestore lookups, sync and listeners start after the launch animation. */
    fun startDeferredLaunchWork() {
        if (!deferredLaunchWorkStarted) {
            deferredLaunchWorkStarted = true
            try {
                com.finance.splitup.data.CategoryDetector.init(getApplication())
            } catch (_: Exception) {}
            viewModelScope.launch {
                try {
                    com.finance.splitup.data.CurrencyApiService.updateLiveRates()
                } catch (e: Exception) {
                    com.finance.splitup.data.AppLog.e("FinanceViewModel", "Failed to update live currency rates", e)
                }
            }
            try {
                val connectivityObserver = com.finance.splitup.data.NetworkConnectivityObserver(getApplication())
                viewModelScope.launch {
                    var initial = true
                    connectivityObserver.isOnline.collect { online ->
                        if (initial) {
                            initial = false
                            return@collect
                        }
                        if (online) {
                            triggerImmediateSync()
                            if (repository != null) {
                                com.finance.splitup.data.CloudSyncManager.performCloudSync(repository, getApplication())
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                com.finance.splitup.data.AppLog.w("FinanceViewModel", "Connectivity observer setup failed", e)
            }
        }
        // Everything below depends on WHO is signed in. A guest who signs in, or
        // a user who signs out and back in, keeps the same ViewModel, so a
        // process-wide one-time flag skipped the cloud pull forever and the
        // account's data never came back. Re-run whenever the account changes.
        if (!claimAccountWork(currentUid)) return
        fetchRegisteredUsers()
        loadPendingApprovalRequests()
        viewModelScope.launch {
            if (repository != null) {
                try {
                    com.finance.splitup.data.CloudSyncManager.performCloudSync(repository, getApplication())
                } catch (e: Exception) {
                    com.finance.splitup.data.AppLog.e("FinanceViewModel", "Failed to perform cloud sync", e)
                }
                // After the initial sync completes, drop receipt image files no
                // longer referenced by any expense.
                cleanupOrphanedReceipts()
            }
        }
        startRealtimeGroupListeners()
        checkContactJoinedNotifications()
    }

    /**
     * Returns true when the account-scoped launch work (cloud pull, listeners,
     * lookups) must start for [uid]. A blank uid is a guest session ("local").
     * Repeat calls for the same account return false; a different account —
     * or the same one after sign-out reset — returns true.
     */
    internal fun claimAccountWork(uid: String): Boolean {
        val key = uid.ifBlank { "local" }
        if (authWorkKey == key) return false
        authWorkKey = key
        return true
    }

    /** Sign-out / clear-data: the next sign-in must redo the account work. */
    internal fun resetAccountWork() {
        authWorkKey = null
        // M5: a later sign-in in the same process must re-check the remote
        // sign-out marker, and the in-flight guard must not stick.
        remoteSignOutChecked = false
        remoteSignOutCheckInFlight = false
    }

    private fun loadPendingApprovalRequests() {
        pendingApprovalsJob?.cancel()
        pendingApprovalsJob = viewModelScope.launch {
            if (repository != null) {
                try {
                    repository.getPendingApprovalRequestsForOwner(currentUserEmail).collect { list ->
                        _pendingApprovalRequestsFallback.value = list.filter { req ->
                            isApprovalActionableByMe(req)
                        }
                    }
                } catch (_: Exception) {}
            }
        }
    }

    private fun loadRecentFriends() {
        val saved = prefs?.getStringSet("recent_friends", emptySet()) ?: emptySet()
        val list = saved.mapNotNull { item ->
            val parts = item.split("|")
            if (parts.size >= 2) {
                com.finance.splitup.data.AppContact(name = parts[0], email = parts[1], isSplitUpMember = true)
            } else if (parts.size == 1) {
                com.finance.splitup.data.AppContact(name = parts[0], email = parts[0], isSplitUpMember = true)
            } else null
        }
        _recentFriends.value = list
    }

    fun addRecentFriend(name: String, email: String) {
        if (name.isBlank() || email.isBlank()) return
        viewModelScope.launch {
            val current = _recentFriends.value.toMutableList()
            current.removeAll { it.email.equals(email, ignoreCase = true) }
            current.add(0, com.finance.splitup.data.AppContact(name = name, email = email, isSplitUpMember = true))
            if (current.size > 10) current.removeAt(current.size - 1)
            _recentFriends.value = current
            val serialized = current.map { "${it.name}|${it.email}" }.toSet()
            prefs?.edit()?.putStringSet("recent_friends", serialized)?.apply()
        }
    }

    suspend fun searchCloudUserByEmail(emailQuery: String): com.finance.splitup.data.AppContact? {
        return try {
            val db = com.google.firebase.firestore.FirebaseFirestore.getInstance()

            // Fast path: exact email doc in the bounded user_lookup collection.
            val lookupDoc = try {
                db.collection("user_lookup").document(emailQuery.trim().lowercase()).get().await()
            } catch (_: Exception) { null }
            if (lookupDoc != null && lookupDoc.exists()) {
                val email = lookupDoc.getString("email") ?: emailQuery.trim().lowercase()
                return toAppContact(lookupDoc.getString("name"), email, lookupDoc)
            }

            // R54: no directory scan. Unknown emails simply have no lookup doc yet.
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun toAppContact(
        rawName: String?,
        email: String,
        doc: com.google.firebase.firestore.DocumentSnapshot
    ): com.finance.splitup.data.AppContact {
        val name = if (!rawName.isNullOrBlank() && rawName != email) {
            rawName
        } else {
            val prefix = email.substringBefore("@")
            prefix.replace(".", " ").replace("_", " ").split(" ").joinToString(" ") {
                if (it.isNotEmpty()) it.replaceFirstChar { c -> c.uppercase() } else ""
            }
        }
        return com.finance.splitup.data.AppContact(
            name = name,
            email = email,
            isSplitUpMember = true,
            upiVpa = doc.getString("upiVpa") ?: "",
            paypalHandle = doc.getString("paypalHandle") ?: "",
            venmoHandle = doc.getString("venmoHandle") ?: "",
            revolutHandle = doc.getString("revolutHandle") ?: ""
        )
    }

    /** R54: bounded lookup by exact email document id (allowed by rules). */
    fun lookupUsersByEmails(emails: Collection<String>) {
        val wanted = emails.map { it.trim().lowercase() }
            .filter { it.contains('@') }.distinct().take(200)
        if (wanted.isEmpty()) return
        viewModelScope.launch {
            val found = mutableListOf<com.finance.splitup.data.AppContact>()
            for (email in wanted) {
                try {
                    val db = try { com.google.firebase.firestore.FirebaseFirestore.getInstance() } catch (_: Exception) { null } ?: return@launch
                    val doc = db.collection("user_lookup").document(email).get().await()
                    if (doc.exists()) {
                        found += toAppContact(doc.getString("name"), doc.getString("email") ?: email, doc)
                    }
                } catch (_: Exception) {}
            }
            if (found.isNotEmpty()) {
                _registeredUsers.value = (found + _registeredUsers.value).distinctBy { it.email.lowercase() }
                _registeredUserEmails.value = _registeredUserEmails.value + found.map { it.email.lowercase() }
            }
        }
    }

    /**
     * R54: no directory scan. Build the registered-users list from the small
     * set of addresses this phone already knows (device contacts, existing
     * group members, recent friends), one exact user_lookup/{email} read each.
     */
    fun fetchRegisteredUsers() {
        viewModelScope.launch {
            try {
                val db = try { com.google.firebase.firestore.FirebaseFirestore.getInstance() } catch (_: Exception) { null } ?: return@launch
                val app = getApplication<Application>()
                val contacts = if (app is DummyApplication) emptyList() else {
                    com.finance.splitup.data.SampleContacts.loadDeviceContacts(app)
                }
                val groups = try {
                    repository?.getAllGroups()?.firstOrNull() ?: _groupsFallback.value
                } catch (_: Exception) {
                    _groupsFallback.value
                }
                val candidates = com.finance.splitup.data.ContactDiscoveryPolicy.candidateEmails(
                    contacts = contacts,
                    groups = groups,
                    recentFriends = _recentFriends.value,
                    selfEmail = currentUserEmail
                )
                if (candidates.isEmpty()) return@launch

                val found = mutableListOf<com.finance.splitup.data.AppContact>()
                for (email in candidates) {
                    try {
                        val doc = db.collection("user_lookup").document(email).get().await()
                        if (doc.exists()) {
                            found += toAppContact(doc.getString("name"), doc.getString("email") ?: email, doc)
                        }
                    } catch (_: Exception) {}
                }
                if (found.isNotEmpty()) {
                    _registeredUsers.value = (found + _registeredUsers.value)
                        .distinctBy { it.email.lowercase() }
                    _registeredUserEmails.value = _registeredUserEmails.value + found.map { it.email.lowercase() }
                }
            } catch (_: Exception) {}
        }
    }

    val isDarkTheme: Boolean
        get() = themeMode == com.finance.splitup.ui.theme.ThemeMode.DARK

    fun updateThemeMode(mode: com.finance.splitup.ui.theme.ThemeMode) {
        themeMode = mode
        prefs?.edit()?.putString("theme_mode", mode.name)?.apply()
    }

    fun toggleBiometricLock(enabled: Boolean) {
        isBiometricLockEnabled = enabled
        prefs?.edit()?.putBoolean("biometrics_enabled", enabled)?.apply()
    }

    fun updateBiometricLockTimeout(mins: Int) {
        biometricLockTimeoutMins = mins
        prefs?.edit()?.putInt("biometric_timeout_mins", mins)?.apply()
    }

    fun syncUserDisplayNameChange(oldName: String, newName: String) {
        if (oldName.isBlank() || newName.isBlank() || oldName.equals(newName, ignoreCase = true)) return
        viewModelScope.launch {
            val myEmail = try {
                com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.email?.lowercase()
            } catch (_: Exception) { null } ?: currentUserEmail.lowercase()
            val myUid = try {
                com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid
            } catch (_: Exception) { null } ?: currentUid
            val currentGroups = groups.value
            for (group in currentGroups) {
                // R23: identify self by paired account/email, never by name.
                val updatedGroup = com.finance.splitup.data.GroupRename.renameSelf(
                    group = group,
                    oldName = oldName,
                    newName = newName,
                    myEmail = myEmail,
                    myUid = myUid
                )
                if (updatedGroup != null) {
                    persistAndSyncGroup(group.id, updatedGroup)
                }
            }
        }
    }

    fun updateDefaultCurrency(currency: String) {
        updateDefaultCurrencyAndConvert(currency)
    }

    fun updateDefaultCurrencyAndConvert(newCurrency: String) {
        val oldCurrency = defaultCurrency
        if (oldCurrency == newCurrency) return
        defaultCurrency = newCurrency
        prefs?.edit()?.putString("default_currency", newCurrency)?.apply()
        // R3: budgets are stored in the old default currency. Convert the
        // limits so an unchanged budget does not jump to a wrong scale.
        val convertLimit: (Double) -> Double = { limit ->
            if (limit > 0.0) {
                com.finance.splitup.domain.MoneyMath.round2(
                    Currencies.convert(limit, oldCurrency, newCurrency)
                )
            } else limit
        }
        _budgetsFallback.update { budgets ->
            budgets.mapValues { (_, limit) -> convertLimit(limit) }
        }
        val repo = repository
        if (repo != null) {
            viewModelScope.launch {
                try {
                    val current = repo.getAllBudgets().first()
                    current.forEach { (category, limit) ->
                        if (limit > 0.0) repo.upsertBudget(category, convertLimit(limit))
                    }
                } catch (e: Exception) {
                    com.finance.splitup.data.AppLog.w("FinanceViewModel", "Budget currency conversion failed", e)
                }
            }
        }
        val currentUser = try { com.google.firebase.auth.FirebaseAuth.getInstance().currentUser } catch (_: Exception) { null }
        if (currentUser != null) {
            viewModelScope.launch {
                try {
                    val db = com.google.firebase.firestore.FirebaseFirestore.getInstance()
                    db.collection("users").document(currentUser.uid)
                        .set(mapOf("defaultCurrency" to newCurrency), com.google.firebase.firestore.SetOptions.merge())
                        .await()
                } catch (e: Exception) {
                    com.finance.splitup.data.AppLog.w("FinanceViewModel", "Cloud default-currency write failed", e)
                }
            }
        }
    }

    suspend fun hasUnsyncedChanges(): Boolean {
        return repository?.hasUnsyncedChanges() ?: false
    }

    fun clearLocalDataOnSignOut() {
        // The next sign-in (even with the same account) must redo the
        // account-scoped sync after the local wipe.
        resetAccountWork()
        pendingApprovalsJob?.cancel()
        pendingApprovalsJob = null
        realtimeGroupListenerRegistration?.remove()
        realtimeGroupListenerRegistration = null
        realtimeEmailGroupListenerRegistration?.remove()
        realtimeEmailGroupListenerRegistration = null
        notifiedGroupIds.clear()
        notifiedExpenseIds.clear()
        _expensesFallback.value = emptyList()
        _groupsFallback.value = emptyList()
        _budgetsFallback.value = emptyMap()
        _incomesFallback.value = emptyList()
        _recurringExpensesFallback.value = emptyList()
        _userProfileFallback.value = com.finance.splitup.data.db.UserProfileEntity()
        budgetWarningMessage = null
        currentExtractedReceipt = null
        currentReceiptImagePath = null
        targetGroupIdForReceipt = null
        _pendingPayments.value = emptyList()
        _pendingApprovalRequestsFallback.value = emptyList()
        _registeredUsers.value = emptyList()
        _registeredUserEmails.value = emptySet()
        _recentFriends.value = emptyList()
        clearDismissedNotifications()
        try {
            // R20: full wipe of pending payments, receipts and per-user prefs.
            com.finance.splitup.data.LocalDataWipe.wipe(getApplication())
            resetUiPrefsAfterWipe()
        } catch (e: Exception) {
            com.finance.splitup.data.AppLog.w("FinanceViewModel", "Local wipe failed", e)
            try {
                val app = getApplication<Application>()
                com.finance.splitup.data.SyncPrefs.clear(com.finance.splitup.data.SyncPrefs.get(app))
            } catch (_: Exception) {}
        }
        if (repository != null) {
            viewModelScope.launch {
                try {
                    repository.clearAllLocalData()
                } catch (e: Exception) {
                    com.finance.splitup.data.AppLog.e("FinanceViewModel", "Failed to clear local data on sign out", e)
                }
            }
        }
    }

    private fun resetUiPrefsAfterWipe() {
        defaultCurrency = Currencies.EUR
        themeMode = com.finance.splitup.ui.theme.ThemeMode.SYSTEM
        isBiometricLockEnabled = false
        biometricLockTimeoutMins = 0
        _pendingPortalPayment.value = null
    }

    suspend fun clearAllData() {
        resetAccountWork()
        pendingApprovalsJob?.cancel()
        pendingApprovalsJob = null
        realtimeGroupListenerRegistration?.remove()
        realtimeGroupListenerRegistration = null
        realtimeEmailGroupListenerRegistration?.remove()
        realtimeEmailGroupListenerRegistration = null
        notifiedGroupIds.clear()
        notifiedExpenseIds.clear()
        _expensesFallback.value = emptyList()
        _groupsFallback.value = emptyList()
        _budgetsFallback.value = emptyMap()
        _incomesFallback.value = emptyList()
        _recurringExpensesFallback.value = emptyList()
        _userProfileFallback.value = com.finance.splitup.data.db.UserProfileEntity()
        budgetWarningMessage = null
        currentExtractedReceipt = null
        targetGroupIdForReceipt = null
        clearDismissedNotifications()

        try {
            val app = getApplication<Application>()
            com.finance.splitup.data.SyncPrefs.clear(com.finance.splitup.data.SyncPrefs.get(app))
            prefs?.edit()?.clear()?.apply()
            // A full wipe must also drop detected payments awaiting review and
            // receipt images — both survive Room's clearAllLocalData otherwise.
            com.finance.splitup.data.PendingPaymentStore.clearAll(app)
            java.io.File(app.filesDir, "receipts").listFiles()?.forEach { it.delete() }
        } catch (_: Exception) {}
        refreshPendingPayments()

        val currentUser = try { com.google.firebase.auth.FirebaseAuth.getInstance().currentUser } catch (_: Exception) { null }
        if (currentUser != null) {
            try {
                com.finance.splitup.data.CloudSyncManager.clearCloudDataPreservingSharedGroups(currentUser.uid, currentUser.email)
            } catch (e: Exception) {
                com.finance.splitup.data.AppLog.e("FinanceViewModel", "Failed clearing cloud data on clearAllData", e)
            }
        }

        if (repository != null) {
            try {
                repository.clearAllLocalData()
            } catch (e: Exception) {
                com.finance.splitup.data.AppLog.e("FinanceViewModel", "Failed to clear local data on clearAllData", e)
            }
        }
    }

    private fun triggerImmediateSync() {
        try {
            val context = getApplication<Application>()
            val constraints = androidx.work.Constraints.Builder()
                .setRequiredNetworkType(androidx.work.NetworkType.CONNECTED)
                .build()
            val workRequest = androidx.work.OneTimeWorkRequestBuilder<com.finance.splitup.data.CloudSyncWorker>()
                .setConstraints(constraints)
                .build()
            androidx.work.WorkManager.getInstance(context).enqueue(workRequest)
        } catch (_: Exception) {}
    }

    // Fallback in-memory states
    private val _expensesFallback = MutableStateFlow<List<Expense>>(emptyList())
    private val _budgetsFallback = MutableStateFlow<Map<String, Double>>(emptyMap())
    internal val _groupsFallback = MutableStateFlow<List<Group>>(emptyList())
    private val _userProfileFallback = MutableStateFlow(com.finance.splitup.data.db.UserProfileEntity())

    val userProfile: StateFlow<com.finance.splitup.data.db.UserProfileEntity> = if (repository != null) {
        repository.getUserProfile()
            .map { it ?: com.finance.splitup.data.db.UserProfileEntity() }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), com.finance.splitup.data.db.UserProfileEntity())
    } else {
        _userProfileFallback.asStateFlow()
    }

    fun updateUserProfile(upiVpa: String, paypalHandle: String, venmoHandle: String, revolutHandle: String) {
        val cleanUpi = upiVpa.trim()
        val cleanPaypal = paypalHandle.trim().removePrefix("@")
        val cleanVenmo = venmoHandle.trim().removePrefix("@")
        val cleanRevolut = revolutHandle.trim().removePrefix("@")
        val updated = com.finance.splitup.data.db.UserProfileEntity(
            id = "current_user",
            upiVpa = cleanUpi,
            paypalHandle = cleanPaypal,
            venmoHandle = cleanVenmo,
            revolutHandle = cleanRevolut
        )
        if (repository != null) {
            viewModelScope.launch {
                repository.upsertUserProfile(updated)
            }
        } else {
            _userProfileFallback.value = updated
        }

        val currentUser = try { com.google.firebase.auth.FirebaseAuth.getInstance().currentUser } catch (_: Exception) { null }
        if (currentUser != null) {
            viewModelScope.launch {
                try {
                    val db = com.google.firebase.firestore.FirebaseFirestore.getInstance()
                    val profileData = mapOf(
                        "upiVpa" to cleanUpi,
                        "paypalHandle" to cleanPaypal,
                        "venmoHandle" to cleanVenmo,
                        "revolutHandle" to cleanRevolut,
                        "isOnboardingCompleted" to true,
                        "has_completed_onboarding" to true
                    )
                    db.collection("users").document(currentUser.uid)
                        .set(profileData, com.google.firebase.firestore.SetOptions.merge())
                        .await()
                    // Mirror payment handles into the public lookup doc.
                    com.finance.splitup.data.CloudSyncManager.updateUserLookup(
                        name = currentUser.displayName,
                        email = currentUser.email,
                        handles = mapOf(
                            "upiVpa" to cleanUpi,
                            "paypalHandle" to cleanPaypal,
                            "venmoHandle" to cleanVenmo,
                            "revolutHandle" to cleanRevolut
                        )
                    )
                } catch (e: Exception) {
                    com.finance.splitup.data.AppLog.w("FinanceViewModel", "Cloud payment-handles write failed", e)
                }
            }
        }
    }

    fun setOnboardingCompleted(completed: Boolean = true) {
        val currentUser = try { com.google.firebase.auth.FirebaseAuth.getInstance().currentUser } catch (_: Exception) { null }
        if (currentUser != null) {
            viewModelScope.launch {
                try {
                    val db = com.google.firebase.firestore.FirebaseFirestore.getInstance()
                    db.collection("users").document(currentUser.uid)
                        .set(
                            mapOf(
                                "isOnboardingCompleted" to completed,
                                "has_completed_onboarding" to completed,
                                "updatedAt" to System.currentTimeMillis()
                            ),
                            com.google.firebase.firestore.SetOptions.merge()
                        )
                        .await()
                } catch (e: Exception) {
                    com.finance.splitup.data.AppLog.e("FinanceViewModel", "Failed to set onboarding status in cloud", e)
                }
            }
        }
    }

    fun logActivity(
        groupId: String,
        actorName: String,
        actionType: String,
        description: String,
        referenceId: String = "",
        payloadJson: String = ""
    ) {
        val log = com.finance.splitup.data.db.ActivityLogEntity(
            groupId = groupId,
            actorName = actorName,
            actionType = actionType,
            description = description,
            referenceId = referenceId,
            payloadJson = payloadJson
        )
        if (repository != null) {
            viewModelScope.launch {
                repository.insertActivityLog(log)
                // Mirror the log into the shared per-group subcollection so the
                // feed survives reinstalls and shows other members' actions.
                // Idempotent (doc id = log id); best-effort — the local row is
                // already inserted, a failed write just skips the cloud copy.
                if (groupId.isNotBlank()) {
                    try {
                        val userAuth = try { com.google.firebase.auth.FirebaseAuth.getInstance().currentUser } catch (_: Exception) { null }
                        if (userAuth != null) {
                            val db = com.google.firebase.firestore.FirebaseFirestore.getInstance()
                            db.collection("groups").document(groupId)
                                .collection("activityLogs").document(log.id)
                                .set(
                                    mapOf(
                                        "id" to log.id,
                                        "groupId" to groupId,
                                        "timestamp" to log.timestamp,
                                        "actorName" to log.actorName,
                                        "actionType" to log.actionType,
                                        "description" to log.description,
                                        "referenceId" to log.referenceId,
                                        "payloadJson" to log.payloadJson,
                                        "isUndone" to log.isUndone
                                    )
                                )
                                .await()
                        }
                    } catch (e: Exception) {
                        com.finance.splitup.data.AppLog.w("FinanceViewModel", "Activity log cloud mirror failed (local copy kept)", e)
                    }
                }
            }
        } else {
            _activityLogsFallback.update { listOf(log) + it }
        }
    }

    /** Catch-up fetch of the group's shared activity log when its page opens. */
    fun refreshGroupActivityLogs(groupId: String) {
        val repo = repository ?: return
        if (groupId.isBlank()) return
        viewModelScope.launch {
            try {
                com.google.firebase.auth.FirebaseAuth.getInstance().currentUser ?: return@launch
            } catch (_: Exception) {
                return@launch
            }
            com.finance.splitup.data.CloudSyncApprovals.fetchGroupActivityLogsFromCloud(groupId, repo)
        }
    }

    private val _activityLogsFallback = MutableStateFlow<List<com.finance.splitup.data.db.ActivityLogEntity>>(emptyList())

    fun getActivityLogs(groupId: String): kotlinx.coroutines.flow.Flow<List<com.finance.splitup.data.db.ActivityLogEntity>> {
        return repository?.getActivityLogsForGroup(groupId)
            ?: kotlinx.coroutines.flow.flowOf(_activityLogsFallback.value.filter { it.groupId == groupId })
    }

    val allActivityLogs: StateFlow<List<com.finance.splitup.data.db.ActivityLogEntity>> = if (repository != null) {
        repository.getAllActivityLogs()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    } else {
        _activityLogsFallback.asStateFlow()
    }

    internal val _pendingApprovalRequestsFallback = MutableStateFlow<List<com.finance.splitup.data.db.GroupApprovalRequestEntity>>(emptyList())
    val pendingApprovalRequests: StateFlow<List<com.finance.splitup.data.db.GroupApprovalRequestEntity>> = if (repository != null) {
        repository.getPendingApprovalRequestsForOwner(currentUserEmail)
            .map { list ->
                list.filter { req ->
                    isApprovalActionableByMe(req)
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), _pendingApprovalRequestsFallback.value)
    } else {
        _pendingApprovalRequestsFallback.asStateFlow()
    }

    /** The signed-in user's OWN pending requests — powers the "approval
     *  pending" badge so a requester can see why their change hasn't applied. */
    val myPendingApprovalRequests: StateFlow<List<com.finance.splitup.data.db.GroupApprovalRequestEntity>> = if (repository != null) {
        repository.getPendingApprovalRequestsForOwner(currentUserEmail)
            .map { list ->
                list.filter { req ->
                    req.status == "PENDING" && isApprovalSenderMe(req)
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), _pendingApprovalRequestsFallback.value)
    } else {
        _pendingApprovalRequestsFallback.asStateFlow()
    }

    private val _incomesFallback = MutableStateFlow<List<com.finance.splitup.data.db.IncomeEntity>>(emptyList())
    private val _investmentsFallback = MutableStateFlow<List<com.finance.splitup.data.db.InvestmentEntity>>(emptyList())
    private val _recurringExpensesFallback = MutableStateFlow<List<com.finance.splitup.data.db.RecurringExpenseEntity>>(emptyList())

    val incomes: StateFlow<List<com.finance.splitup.data.db.IncomeEntity>> = if (repository != null) {
        repository.getAllIncomes()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    } else {
        _incomesFallback.asStateFlow()
    }

    val investments: StateFlow<List<com.finance.splitup.data.db.InvestmentEntity>> = if (repository != null) {
        repository.getAllInvestments()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    } else {
        _investmentsFallback.asStateFlow()
    }

    val recurringExpenses: StateFlow<List<com.finance.splitup.data.db.RecurringExpenseEntity>> = if (repository != null) {
        repository.getAllRecurringExpenses()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    } else {
        _recurringExpensesFallback.asStateFlow()
    }

    val totalIncome: Double
        get() {
            val fromIncomes = incomes.value.sumOf { Currencies.convertToEUR(it.amount, it.currency) }
            val fromExpenseIncomes = expenses.value
                .filter { it.category == ExpenseCategories.INCOME }
                .sumOf { Currencies.convertToEUR(it.amount, it.currency) }
            return fromIncomes + fromExpenseIncomes
        }

    val netCashFlow: Double
        get() = totalIncome - totalSpent

    fun addIncome(title: String, amount: Double, source: String, currency: String = defaultCurrency, date: String = "Today") {
        val normalizedIncomeDate = com.finance.splitup.data.DateUtils.normalizeExpenseDate(date)
        if (normalizedIncomeDate == null) {
            com.finance.splitup.data.UiMessage.show(
                com.finance.splitup.data.DateUtils.unreadableDateMessage(date)
            )
            return
        }
        val income = com.finance.splitup.data.db.IncomeEntity(
            title = title.ifBlank { "Income" },
            amount = amount,
            source = source.ifBlank { "Salary" },
            date = normalizedIncomeDate,
            currency = currency
        )
        val eurAmount = Currencies.convertToEUR(amount, currency)
        if (eurAmount >= INCOME_ALERT_EUR_THRESHOLD) {
            postSystemNotification(
                appString(R.string.notify_high_income_title, fallback = "High Income Recorded"),
                appString(
                    R.string.notify_high_income_body,
                    income.title, Currencies.getSymbol(currency),
                    com.finance.splitup.data.LocaleFormats.fixed2(amount),
                    fallback = "You logged income '%1\$s' of %2\$s%3\$s."
                ),
                CHANNEL_FINANCIAL_ALERTS
            )
        }
        if (repository != null) {
            viewModelScope.launch {
                repository.insertIncome(income)
                com.finance.splitup.data.CloudSyncManager.syncIncomeToCloud(income)
                triggerImmediateSync()
            }
        } else {
            _incomesFallback.update { current -> listOf(income) + current }
        }
    }

    fun deleteIncome(id: String) {
        if (repository != null) {
            viewModelScope.launch {
                val context = try { getApplication<Application>() } catch (_: Exception) { null }
                com.finance.splitup.data.CloudSyncManager.recordPendingDelete(context, com.finance.splitup.data.PersonalDeletePolicy.keyFor("income", id))
                repository.deleteIncome(id)
                com.finance.splitup.data.CloudSyncManager.deleteIncomeFromCloud(id, context)
                triggerImmediateSync()
            }
        } else {
            _incomesFallback.update { current -> current.filter { it.id != id } }
        }
    }

    fun addInvestment(title: String, amount: Double, category: String, brokerOrPlatform: String = "", transactionType: String = "BUY", currency: String = defaultCurrency, date: String = "Today", description: String = "") {
        val normalizedInvestmentDate = com.finance.splitup.data.DateUtils.normalizeExpenseDate(date)
        if (normalizedInvestmentDate == null) {
            com.finance.splitup.data.UiMessage.show(
                com.finance.splitup.data.DateUtils.unreadableDateMessage(date)
            )
            return
        }
        val investment = com.finance.splitup.data.db.InvestmentEntity(
            title = title.ifBlank { "Investment" },
            amount = amount,
            category = category.ifBlank { "Stocks & Equities" },
            brokerOrPlatform = brokerOrPlatform,
            transactionType = transactionType,
            description = description,
            date = normalizedInvestmentDate,
            currency = currency
        )
        val eurAmount = Currencies.convertToEUR(amount, currency)
        if (eurAmount >= INVESTMENT_ALERT_EUR_THRESHOLD) {
            postSystemNotification(
                appString(R.string.notify_investment_title, fallback = "Investment Recorded"),
                appString(
                    R.string.notify_investment_body,
                    investment.title, Currencies.getSymbol(currency),
                    com.finance.splitup.data.LocaleFormats.fixed2(amount),
                    fallback = "You logged investment '%1\$s' of %2\$s%3\$s."
                ),
                CHANNEL_FINANCIAL_ALERTS
            )
        }
        if (repository != null) {
            viewModelScope.launch {
                repository.insertInvestment(investment)
                com.finance.splitup.data.CloudSyncManager.syncInvestmentToCloud(investment)
                triggerImmediateSync()
            }
        } else {
            _investmentsFallback.update { current -> listOf(investment) + current }
        }
    }

    fun deleteInvestment(id: String) {
        if (repository != null) {
            viewModelScope.launch {
                val context = try { getApplication<Application>() } catch (_: Exception) { null }
                com.finance.splitup.data.CloudSyncManager.recordPendingDelete(context, com.finance.splitup.data.PersonalDeletePolicy.keyFor("investment", id))
                repository.deleteInvestment(id)
                com.finance.splitup.data.CloudSyncManager.deleteInvestmentFromCloud(id, context)
                triggerImmediateSync()
            }
        } else {
            _investmentsFallback.update { current -> current.filter { it.id != id } }
        }
    }

    fun updateInvestment(investment: com.finance.splitup.data.db.InvestmentEntity) {
        val investmentDate = com.finance.splitup.data.DateUtils.normalizeExpenseDate(investment.date)
        if (investmentDate == null) {
            com.finance.splitup.data.UiMessage.show(
                com.finance.splitup.data.DateUtils.unreadableDateMessage(investment.date)
            )
            return
        }
        val normalized = investment.copy(
            date = investmentDate,
            updatedAt = System.currentTimeMillis(),
            isDirty = true
        )
        if (repository != null) {
            viewModelScope.launch {
                repository.insertInvestment(normalized)
                com.finance.splitup.data.CloudSyncManager.syncInvestmentToCloud(normalized)
                triggerImmediateSync()
            }
        } else {
            _investmentsFallback.update { current ->
                current.map { if (it.id == normalized.id) normalized else it }
            }
        }
    }

    fun upsertRecurringExpense(
        id: String? = null,
        title: String,
        amount: Double,
        category: String,
        frequency: String,
        nextDueDate: String,
        currency: String = defaultCurrency,
        isIncome: Boolean = false,
        autoAdd: Boolean = false
    ) {
        val recurring = com.finance.splitup.data.db.RecurringExpenseEntity(
            id = id ?: java.util.UUID.randomUUID().toString(),
            title = title.ifBlank { "Subscription" },
            amount = amount,
            category = category,
            frequency = frequency,
            nextDueDate = nextDueDate.ifBlank { "Next Month" },
            currency = currency,
            isIncome = isIncome,
            autoAdd = autoAdd
        )
        if (repository != null) {
            viewModelScope.launch {
                repository.upsertRecurringExpense(recurring)
                com.finance.splitup.data.CloudSyncManager.syncRecurringExpenseToCloud(recurring)
                triggerImmediateSync()
            }
        } else {
            _recurringExpensesFallback.update { current -> listOf(recurring) + current.filter { it.id != recurring.id } }
        }
    }

    fun addRecurringExpense(title: String, amount: Double, category: String, frequency: String, nextDueDate: String, currency: String = defaultCurrency, isIncome: Boolean = false, autoAdd: Boolean = false) {
        upsertRecurringExpense(null, title, amount, category, frequency, nextDueDate, currency, isIncome, autoAdd)
    }

    /**
     * Logs a subscription payment and advances its due date so a paid bill stops
     * reminding immediately (previously only the auto-add worker advanced dates).
     */
    fun markSubscriptionPaid(item: com.finance.splitup.data.db.RecurringExpenseEntity) {
        // R27: validate amount and due date before logging anything.
        if (!item.amount.isFinite() || item.amount <= 0.0) {
            com.finance.splitup.data.UiMessage.show("Enter an amount greater than zero before marking this item paid.")
            return
        }
        if (com.finance.splitup.data.DateUtils.normalizeExpenseDate(item.nextDueDate) == null) {
            com.finance.splitup.data.UiMessage.show(
                com.finance.splitup.data.DateUtils.unreadableDateMessage(item.nextDueDate)
            )
            return
        }
        addExpense(
            title = item.title,
            amount = item.amount,
            category = item.category.ifBlank { ExpenseCategories.BILLS },
            date = "Today",
            description = "Recurring Subscription (${item.frequency})",
            paidBy = "You",
            currency = item.currency,
            paymentMethod = "Debit Card"
        )
        val frequency = item.frequency.lowercase(java.util.Locale.US)
        var next = com.finance.splitup.data.DateUtils.parseExpenseDate(item.nextDueDate)
        var advanced = when (frequency) {
            "weekly" -> next.plusWeeks(1)
            "yearly" -> next.plusYears(1)
            else -> next.plusMonths(1)
        }
        val today = java.time.LocalDate.now()
        // Skip missed cycles so a long-overdue item doesn't keep firing reminders.
        while (advanced.isBefore(today)) {
            advanced = when (frequency) {
                "weekly" -> advanced.plusWeeks(1)
                "yearly" -> advanced.plusYears(1)
                else -> advanced.plusMonths(1)
            }
        }
        val formatted = advanced.format(java.time.format.DateTimeFormatter.ofPattern("MMM dd, yyyy", java.util.Locale.US))
        upsertRecurringExpense(
            id = item.id,
            title = item.title,
            amount = item.amount,
            category = item.category,
            frequency = item.frequency,
            nextDueDate = formatted,
            currency = item.currency,
            isIncome = item.isIncome,
            autoAdd = item.autoAdd
        )
    }

    fun deleteRecurringExpense(id: String) {
        if (repository != null) {
            viewModelScope.launch {
                val context = try { getApplication<Application>() } catch (_: Exception) { null }
                com.finance.splitup.data.CloudSyncManager.recordPendingDelete(context, com.finance.splitup.data.PersonalDeletePolicy.keyFor("recurring", id))
                repository.deleteRecurringExpense(id)
                com.finance.splitup.data.CloudSyncManager.deleteRecurringExpenseFromCloud(id, context)
                triggerImmediateSync()
            }
        } else {
            _recurringExpensesFallback.update { current -> current.filter { it.id != id } }
        }
    }


    private var realtimeGroupListenerRegistration: com.google.firebase.firestore.ListenerRegistration? = null
    private var realtimeEmailGroupListenerRegistration: com.google.firebase.firestore.ListenerRegistration? = null

    private val notifiedGroupIds = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    private val notifiedExpenseIds = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    private var lastSnapshot1: com.google.firebase.firestore.QuerySnapshot? = null
    private var lastSnapshot2: com.google.firebase.firestore.QuerySnapshot? = null

    private fun startRealtimeGroupListeners() {
        try {
            realtimeGroupListenerRegistration?.remove()
            realtimeGroupListenerRegistration = null
            realtimeEmailGroupListenerRegistration?.remove()
            realtimeEmailGroupListenerRegistration = null

            val auth = try { com.google.firebase.auth.FirebaseAuth.getInstance() } catch (_: Exception) { null }
            val user = auth?.currentUser ?: return
            val db = try { com.google.firebase.firestore.FirebaseFirestore.getInstance() } catch (_: Exception) { null } ?: return

            val handleSnapshotUpdates = {
                viewModelScope.launch {
                    try {
                        // Cap the seen-id sets so long sessions don't grow them unbounded.
                        if (notifiedGroupIds.size > 1000) notifiedGroupIds.clear()
                        if (notifiedExpenseIds.size > 1000) notifiedExpenseIds.clear()

                        val snap1 = lastSnapshot1
                        val snap2 = lastSnapshot2
                        val context = getApplication<Application>()

                        // Gap #25: the tombstone list only grows. Remove our own
                        // tombstones after 90 days; the rules allow only the
                        // deleter to remove a tombstone.
                        val staleTombstoneCutoff = System.currentTimeMillis() - 90L * 24L * 60L * 60L * 1000L
                        val deletedGroupIds = try {
                            val tombstoneDocs = db.collection("deleted_groups").get().await().documents
                            tombstoneDocs.forEach { doc ->
                                val deletedAt = doc.getLong("deletedAt") ?: 0L
                                if (deletedAt in 1..staleTombstoneCutoff) {
                                    try { doc.reference.delete() } catch (_: Exception) { }
                                }
                            }
                            tombstoneDocs.map { it.id }.toSet()
                        } catch (_: Exception) { emptySet() }

                        val activeIds = mutableSetOf<String>()
                        val allDocs = (snap1?.documents.orEmpty() + snap2?.documents.orEmpty())

                        for (doc in allDocs) {
                            val groupId = doc.id
                            if (deletedGroupIds.contains(groupId)) {
                                // A delete that the group owner confirmed. Clean up
                                // locally only: the shared document is removed by
                                // the user-delete path, never by a listener.
                                // Deleting it here is what erased Saturday Plan.
                                com.finance.splitup.data.CloudSyncManager.markGroupLocallyTombstoned(context, groupId)
                                try { db.collection("users").document(user.uid).collection("groups").document(groupId).delete() } catch (_: Exception) {}
                                val localGrp = repository?.getGroupById(groupId) ?: _groupsFallback.value.find { it.id == groupId }
                                if (localGrp != null && notifiedGroupIds.add("deleted_$groupId")) {
                                    postSystemNotification(
                                        "Group Deleted",
                                        "The group '${localGrp.name}' has been deleted by its owner.",
                                        CHANNEL_GROUP_ACTIVITY,
                                        groupId = groupId
                                    )
                                }
                                repository?.deleteGroup(groupId)
                                continue
                            }
                            if (com.finance.splitup.data.CloudSyncManager.isGroupLocallyTombstoned(context, groupId)) {
                                // This device asked to delete the group, but the
                                // shared document still lists this account: the
                                // delete never completed. Clear the local mark and
                                // keep the group instead of destroying it.
                                com.finance.splitup.data.CloudSyncManager.clearGroupLocalTombstone(context, groupId)
                                com.finance.splitup.data.AppLog.w("FinanceViewModel", "Stale local tombstone for $groupId cleared — cloud group still exists")
                            }
                            activeIds.add(groupId)
                            try {
                                val fetched = doc.toObject(Group::class.java)?.withDocumentId(doc.id)
                                // Gap #22: a clock far in the future must not win every merge.
                                val group = fetched?.copy(
                                    updatedAt = com.finance.splitup.data.CloudSyncManager
                                        .clampUpdatedAt(fetched.updatedAt)
                                )
                                if (group != null) {
                                    val existingLocalGroup = repository?.getGroupById(group.id)
                                        ?: _groupsFallback.value.find { it.id == group.id }
                                    if (existingLocalGroup != null && existingLocalGroup.updatedAt >= group.updatedAt) {
                                        continue
                                    }

                                    val selfName = currentUserName
                                    val userEmail = user.email?.lowercase() ?: ""

                                    if (existingLocalGroup == null) {
                                        val isCreatedBySelf = group.createdBy.equals(selfName, ignoreCase = true) || group.createdBy.equals("You", ignoreCase = true)
                                        val addedBy = group.members.firstOrNull {
                                            !it.equals(selfName, ignoreCase = true) && !it.equals("You", ignoreCase = true)
                                        }
                                        if (!isCreatedBySelf && addedBy != null && notifiedGroupIds.add("new_group_${group.id}")) {
                                            postSystemNotification(
                                                "Added to New Group",
                                                "You were added to '${group.name}' by $addedBy!",
                                                CHANNEL_GROUP_ACTIVITY,
                                                groupId = group.id
                                            )
                                        }
                                    } else {
                                        val existingExpenseIds = existingLocalGroup.expenses.map { it.id }.toSet()
                                        val newExpenses = group.expenses.filter { exp ->
                                            !existingExpenseIds.contains(exp.id) &&
                                                    !exp.paidBy.equals(selfName, ignoreCase = true) &&
                                                    !exp.paidBy.equals("You", ignoreCase = true)
                                        }
                                        for (newExp in newExpenses) {
                                            if (notifiedExpenseIds.add(newExp.id)) {
                                                val symbol = Currencies.getSymbol(newExp.currency)
                                                val amountStr = com.finance.splitup.data.LocaleFormats.fixed2(newExp.amount)
                                                postSystemNotification(
                                                    "New Group Expense Logged",
                                                    "${newExp.paidBy} added '${newExp.title}' ($symbol$amountStr) in '${group.name}'",
                                                    CHANNEL_GROUP_ACTIVITY,
                                                    groupId = group.id
                                                )
                                            }
                                        }

                                        val existingMembersLower = existingLocalGroup.members.map { it.lowercase() }.toSet()
                                        val newMembers = group.members.filter { m ->
                                            !existingMembersLower.contains(m.lowercase()) &&
                                                    !m.equals(selfName, ignoreCase = true) &&
                                                    !m.equals("You", ignoreCase = true)
                                        }
                                        for (newMember in newMembers) {
                                            if (notifiedGroupIds.add("member_${group.id}_$newMember")) {
                                                postSystemNotification(
                                                    "Group Member Joined",
                                                    "$newMember has joined ${group.name}!",
                                                    CHANNEL_GROUP_ACTIVITY,
                                                    groupId = group.id
                                                )
                                            }
                                        }
                                    }

                                    val isUserMemberOrPending = group.members.any { it.equals("You", ignoreCase = true) || it.equals(selfName, ignoreCase = true) || (userEmail.isNotBlank() && it.equals(userEmail, ignoreCase = true)) } ||
                                            group.pendingMembers.any { it.equals("You", ignoreCase = true) || it.equals(selfName, ignoreCase = true) || (userEmail.isNotBlank() && it.equals(userEmail, ignoreCase = true)) } ||
                                            (group.createdBy.isNotBlank() && (group.createdBy.equals(selfName, ignoreCase = true) || group.createdBy.equals("You", ignoreCase = true)))

                                    val needsUidUpdate = isUserMemberOrPending && !group.memberUids.contains(user.uid)
                                    val needsEmailUpdate = isUserMemberOrPending && userEmail.isNotBlank() && !group.memberEmails.map { it.lowercase() }.contains(userEmail)
                                    val updatedGroup = if (needsUidUpdate || needsEmailUpdate) {
                                        val uids = if (needsUidUpdate) group.memberUids + user.uid else group.memberUids
                                        val emails = if (needsEmailUpdate) group.memberEmails + userEmail else group.memberEmails
                                        group.copy(memberUids = uids.distinct(), memberEmails = emails.map { it.lowercase() }.distinct())
                                    } else group

                                    if (needsUidUpdate || needsEmailUpdate) {
                                        com.finance.splitup.data.CloudSyncManager.syncGroupToCloud(updatedGroup)
                                    }

                                    // The name/email heuristic can fail (renamed display name,
                                    // case change), so also require that this device's uid is not
                                    // listed on the group before dropping the local copy.
                                    val stillLinkedByUid = group.memberUids.contains(user.uid)
                                    if (!isUserMemberOrPending && !stillLinkedByUid && repository != null) {
                                        repository.deleteGroup(group.id)
                                    } else if (repository != null) {
                                        // QA defect #19: mirroring a cloud copy is not a
                                        // local change. Marking it dirty here flipped the
                                        // badge back to "Unsynced changes pending" after
                                        // every quiet sync. Only uid/email repairs need a
                                        // push.
                                        if (needsUidUpdate || needsEmailUpdate) {
                                            repository.insertGroup(updatedGroup)
                                        } else {
                                            repository.insertGroupClean(updatedGroup)
                                        }
                                        // QA defect #5, live path: when the owner decides on
                                        // another device, the decision reaches this device with
                                        // the group update. Reconcile my own requests here so
                                        // the "awaiting approval" badge clears without a restart.
                                        if (pendingApprovalRequests.value.any { it.groupId == updatedGroup.id }) {
                                            viewModelScope.launch {
                                                reconcileMyDecidedRequestsInGroup(updatedGroup.id)
                                            }
                                        }
                                    } else {
                                        _groupsFallback.update { current ->
                                            if (isUserMemberOrPending) {
                                                current.map { if (it.id == updatedGroup.id) updatedGroup else it } +
                                                        if (current.none { it.id == updatedGroup.id }) listOf(updatedGroup) else emptyList()
                                            } else {
                                                current.filter { it.id != group.id }
                                            }
                                        }
                                    }
                                }
                            } catch (e: Exception) {
                                com.finance.splitup.data.AppLog.e("FinanceViewModel", "Error processing realtime group doc", e)
                            }
                        }

                        // Check deleted groups & automatically delete any local groups present in tombstones
                        if (repository != null) {
                            val localGroups = repository.getAllGroups().firstOrNull() ?: emptyList()
                            for (localGroup in localGroups) {
                                if (com.finance.splitup.data.CloudSyncManager.isGroupLocallyTombstoned(context, localGroup.id) &&
                                    !deletedGroupIds.contains(localGroup.id)
                                ) {
                                    // Local mark without a shared tombstone: the
                                    // delete never reached the cloud, so keep the
                                    // group and forget the mark.
                                    com.finance.splitup.data.CloudSyncManager.clearGroupLocalTombstone(context, localGroup.id)
                                }
                                val isExplicitlyDeleted = deletedGroupIds.contains(localGroup.id)
                                if (isExplicitlyDeleted) {
                                    com.finance.splitup.data.CloudSyncManager.markGroupLocallyTombstoned(context, localGroup.id)
                                    if (notifiedGroupIds.add("deleted_${localGroup.id}")) {
                                        postSystemNotification(
                                            "Group Deleted",
                                            "The group '${localGroup.name}' has been deleted by its owner.",
                                            CHANNEL_GROUP_ACTIVITY,
                                            groupId = localGroup.id
                                        )
                                    }
                                    repository.deleteGroup(localGroup.id)
                                    try {
                                        db.collection("users").document(user.uid).collection("groups").document(localGroup.id).delete()
                                    } catch (_: Exception) {}
                                }
                            }
                        } else {
                            _groupsFallback.update { current ->
                                current.filter { !deletedGroupIds.contains(it.id) && !com.finance.splitup.data.CloudSyncManager.isGroupLocallyTombstoned(context, it.id) }
                            }
                        }
                    } catch (e: Exception) {
                        com.finance.splitup.data.AppLog.e("FinanceViewModel", "Error in handleSnapshotUpdates", e)
                    }
                }
            }

            // Listener 1: Filter by memberUids
            realtimeGroupListenerRegistration = db.collection("groups")
                .whereArrayContains("memberUids", user.uid)
                .addSnapshotListener { snapshot, error ->
                    if (error != null || snapshot == null) return@addSnapshotListener
                    lastSnapshot1 = snapshot
                    handleSnapshotUpdates()
                }

            // Listener 2: Filter by memberEmails
            val userEmail = user.email?.lowercase()
            if (!userEmail.isNullOrBlank()) {
                realtimeEmailGroupListenerRegistration = db.collection("groups")
                    .whereArrayContains("memberEmails", userEmail)
                    .addSnapshotListener { snapshot, error ->
                        if (error != null || snapshot == null) return@addSnapshotListener
                        lastSnapshot2 = snapshot
                        handleSnapshotUpdates()
                    }
            }
        } catch (e: Exception) {
            com.finance.splitup.data.AppLog.e("FinanceViewModel", "Failed startRealtimeGroupListeners", e)
        }
    }

    /** True when the local Room DB already holds user-created data (used to skip
     *  re-onboarding for a guest who just signed up and transferred their data). */
    suspend fun hasLocalData(): Boolean {
        val repo = repository ?: return false
        return try {
            repo.getExpenseCount() > 0 || repo.getGroupCount() > 0 ||
                repo.getBudgetCount() > 0 || repo.getIncomeCount() > 0
        } catch (_: Exception) {
            false
        }
    }

    fun triggerCloudSync() {
        if (repository != null) {
            viewModelScope.launch {
                com.finance.splitup.data.CloudSyncManager.performCloudSync(repository, getApplication())
            }
        }
        startRealtimeGroupListeners()
        checkContactJoinedNotifications()
    }

    private fun checkContactJoinedNotifications() {
        val app = getApplication<Application>()
        if (app is DummyApplication) return
        viewModelScope.launch {
            try {
                val db = try { com.google.firebase.firestore.FirebaseFirestore.getInstance() } catch (_: Exception) { null } ?: return@launch
                val contacts = com.finance.splitup.data.SampleContacts.loadDeviceContacts(app)
                if (contacts.isEmpty()) return@launch

                fun alreadyNotified(email: String): Boolean =
                    prefs?.getBoolean("notified_joined_$email", false) == true

                // R54: check each contact with one exact user_lookup/{email} read.
                val pending = com.finance.splitup.data.ContactDiscoveryPolicy.pendingChecks(
                    contacts = contacts,
                    selfEmail = currentUserEmail,
                    alreadyNotified = ::alreadyNotified
                )
                if (pending.isEmpty()) return@launch

                val registeredEmails = mutableSetOf<String>()
                for (contact in pending) {
                    val email = com.finance.splitup.data.ContactDiscoveryPolicy.normalizeEmail(contact.email)
                    if (email.isEmpty()) continue
                    try {
                        val doc = db.collection("user_lookup").document(email).get().await()
                        if (doc.exists()) registeredEmails += email
                    } catch (_: Exception) {}
                }

                val toNotify = com.finance.splitup.data.ContactDiscoveryPolicy.contactsToNotify(
                    pending = pending,
                    registeredEmails = registeredEmails,
                    alreadyNotified = ::alreadyNotified
                )
                for (contact in toNotify) {
                    val email = com.finance.splitup.data.ContactDiscoveryPolicy.normalizeEmail(contact.email)
                    postSystemNotification(
                        "Friend Joined SplitUp!",
                        "Your contact ${contact.name} ($email) is now on SplitUp. Start splitting expenses with them!"
                    )
                    prefs?.edit()?.putBoolean("notified_joined_$email", true)?.apply()
                }
            } catch (_: Exception) {}
        }
    }

    val expenses: StateFlow<List<Expense>> = if (repository != null) {
        repository.getAllExpenses()
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    } else {
        _expensesFallback.asStateFlow()
    }

    val budgets: StateFlow<Map<String, Double>> = if (repository != null) {
        repository.getAllBudgets()
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())
    } else {
        _budgetsFallback.asStateFlow()
    }

    private fun getLatestGroupActivityTimestamp(group: Group): Long {
        val maxExpenseTime = group.expenses.maxOfOrNull { exp ->
            try {
                val parsed = java.time.LocalDateTime.parse(exp.date, java.time.format.DateTimeFormatter.ofPattern("MMM dd, yyyy, h:mm a", java.util.Locale.US))
                parsed.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            } catch (_: Exception) {
                0L
            }
        } ?: 0L
        return maxOf(group.updatedAt, maxExpenseTime)
    }

    val groups: StateFlow<List<Group>> = if (repository != null) {
        repository.getAllGroups()
            .map { list -> list.sortedByDescending { getLatestGroupActivityTimestamp(it) } }
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    } else {
        _groupsFallback
            .map { list -> list.sortedByDescending { getLatestGroupActivityTimestamp(it) } }
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    }

    private val _selectedDashboardDateRange = MutableStateFlow("This Month")
    val selectedDashboardDateRange: StateFlow<String> = _selectedDashboardDateRange.asStateFlow()

    fun updateDashboardDateRange(range: String) {
        _selectedDashboardDateRange.value = range
    }

    val dashboardUiState: StateFlow<DashboardUiState> = combine(
        expenses,
        groups,
        budgets,
        incomes,
        recurringExpenses,
        investments,
        _selectedDashboardDateRange
    ) { flows ->
        // All the money math lives in DashboardAggregator (unit-tested); this
        // lambda only unwraps the vararg combine and feeds current identity.
        @Suppress("UNCHECKED_CAST")
        val data = dashboardAggregator.aggregate(
            allExpenses = flows[0] as List<Expense>,
            groups = flows[1] as List<Group>,
            budgets = flows[2] as Map<String, Double>,
            incomes = flows[3] as List<com.finance.splitup.data.db.IncomeEntity>,
            recurring = flows[4] as List<com.finance.splitup.data.db.RecurringExpenseEntity>,
            investments = flows[5] as List<com.finance.splitup.data.db.InvestmentEntity>,
            range = flows[6] as String,
            selfName = currentUserName,
            selfEmail = currentUserEmail,
            targetCurrency = defaultCurrency
        )
        DashboardUiState.Success(data)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DashboardUiState.Loading)

    private val dashboardAggregator = com.finance.splitup.domain.DashboardAggregator(calculateGroupMetricsUseCase)

    val totalSpent: Double
        get() = expenses.value
            .filter { it.category != ExpenseCategories.INCOME }
            .sumOf { com.finance.splitup.data.FxRate.convertExpense(it, defaultCurrency) }

    fun getSpendingForCategory(category: String): Double {
        // Budgets are monthly, so alerts compare this month's spend only.
        return expenses.value.asSequence()
            .filter { it.category == category && com.finance.splitup.data.DateUtils.matchesDateRange(it.date, it.updatedAt, "This Month") }
            .sumOf { com.finance.splitup.data.FxRate.convertExpense(it, defaultCurrency) }
    }

    fun getBudgetForCategory(category: String): Double {
        // No invented default: an unset budget must never trigger warnings.
        // Callers treat limit <= 0 as "no budget configured".
        return budgets.value[category] ?: -1.0
    }

    fun saveBitmapToInternalStorage(bitmap: android.graphics.Bitmap, filename: String = "${java.util.UUID.randomUUID()}.jpg"): String? {
        val app = getApplication<Application>()
        return try {
            val dir = java.io.File(app.filesDir, "receipts")
            if (!dir.exists()) dir.mkdirs()
            val file = java.io.File(dir, filename)
            java.io.FileOutputStream(file).use { stream ->
                bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, stream)
                stream.flush()
            }
            file.absolutePath
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Deletes receipt image files in filesDir/receipts that are no longer
     * referenced by any expense (personal or group). Expenses are deleted and
     * re-scanned over time; without this sweep the folder grows forever.
     * Safe against in-flight saves: a file is only removed when no record
     * points to it, and re-captures always create a new UUID filename.
     */
    fun cleanupOrphanedReceipts() {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val repo = repository ?: return@launch
                val referencedPaths = mutableSetOf<String>()
                repo.getAllExpenses().first().forEach { exp -> exp.receiptImagePath?.let { referencedPaths.add(it) } }
                repo.getAllGroups().first().forEach { group ->
                    group.expenses.forEach { gExp -> gExp.receiptImagePath?.let { referencedPaths.add(it) } }
                }
                val dir = java.io.File(getApplication<Application>().filesDir, "receipts")
                val files = dir.listFiles() ?: return@launch
                var deleted = 0
                for (file in files) {
                    val path = file.absolutePath
                    if (path !in referencedPaths) {
                        if (file.delete()) deleted++
                    }
                }
                if (deleted > 0) {
                    com.finance.splitup.data.AppLog.d("FinanceViewModel", "Cleaned up $deleted orphaned receipt image(s)")
                }
            } catch (e: Exception) {
                com.finance.splitup.data.AppLog.e("FinanceViewModel", "Receipt cleanup failed", e)
            }
        }
    }

    fun learnCategory(title: String, category: String) {
        com.finance.splitup.data.CategoryDetector.learnCategory(title, category, getApplication())
    }

    fun addExpense(
        title: String,
        amount: Double,
        category: String,
        date: String,
        description: String,
        paidBy: String,
        currency: String = Currencies.EUR,
        paymentMethod: String = "Cash",
        receiptImagePath: String? = null,
        lineItems: List<com.finance.splitup.data.ReceiptLineItem> = emptyList()
    ) {
        // R27: validate the date BEFORE any budget warning or notification.
        val normalizedDate = com.finance.splitup.data.DateUtils.normalizeExpenseDate(date)
        if (normalizedDate == null) {
            com.finance.splitup.data.UiMessage.show(
                com.finance.splitup.data.DateUtils.unreadableDateMessage(date)
            )
            return
        }
        if (!category.equals(ExpenseCategories.INCOME, ignoreCase = true)) {
            val limit = getBudgetForCategory(category)
            if (limit > 0) {
                val currentSpending = getSpendingForCategory(category)
                val convertedAmount = Currencies.convert(amount, currency, defaultCurrency)
                val projected = currentSpending + convertedAmount
                val symbol = Currencies.getSymbol(currency)
                val limitSymbol = Currencies.getSymbol(defaultCurrency)
                if (projected > limit) {
                    val msg = appString(
                        R.string.notify_budget_exceeded_body,
                        title, symbol, com.finance.splitup.data.LocaleFormats.fixed2(amount),
                        category, limitSymbol, com.finance.splitup.data.LocaleFormats.fixed0(limit),
                        fallback = "Warning: Adding '%1\$s' (%2\$s%3\$s) exceeds your monthly %4\$s budget limit (%5\$s%6\$s)!"
                    )
                    budgetWarningMessage = msg
                    postSystemNotification(
                        appString(R.string.notify_budget_exceeded_title, fallback = "SplitUp Budget Exceeded"),
                        msg,
                        CHANNEL_FINANCIAL_ALERTS
                    )
                } else if (projected >= limit * 0.8) {
                    val msg = appString(
                        R.string.notify_budget_alert_body,
                        category, (projected / limit * 100).toInt(), limitSymbol,
                        com.finance.splitup.data.LocaleFormats.fixed0(limit),
                        fallback = "Alert: %1\$s spending is at %2\$d%% of monthly limit (%3\$s%4\$s)."
                    )
                    budgetWarningMessage = msg
                    postSystemNotification(
                        appString(R.string.notify_budget_alert_title, fallback = "SplitUp Budget Alert"),
                        msg,
                        CHANNEL_FINANCIAL_ALERTS
                    )
                }
            }
        }

        val eurAmount = Currencies.convertToEUR(amount, currency)
        if (eurAmount >= EXPENSE_ALERT_EUR_THRESHOLD) {
            if (category.equals(ExpenseCategories.INCOME, ignoreCase = true)) {
                postSystemNotification(
                    appString(R.string.notify_high_income_title, fallback = "High Income Recorded"),
                    appString(
                        R.string.notify_high_income_body,
                        title, Currencies.getSymbol(currency),
                        com.finance.splitup.data.LocaleFormats.fixed2(amount),
                        fallback = "You logged income '%1\$s' of %2\$s%3\$s."
                    ),
                    CHANNEL_FINANCIAL_ALERTS
                )
            } else {
                postSystemNotification(
                    appString(R.string.notify_high_expense_title, fallback = "High-Value Expense Logged"),
                    appString(
                        R.string.notify_high_expense_body,
                        title, Currencies.getSymbol(currency),
                        com.finance.splitup.data.LocaleFormats.fixed2(amount), category,
                        fallback = "You logged '%1\$s' of %2\$s%3\$s under '%4\$s'."
                    ),
                    CHANNEL_FINANCIAL_ALERTS
                )
            }
        }

        // Freeze the rate of the day, as a group row does.
        val frozenRate = com.finance.splitup.data.FxRate.freeze(currency, lastRateDate())
        val newExpense = Expense(
            title = title,
            amount = amount,
            category = category,
            date = normalizedDate,
            description = description,
            paidBy = paidBy.ifBlank { "You" },
            currency = currency,
            paymentMethod = paymentMethod,
            receiptImagePath = receiptImagePath,
            lineItems = lineItems,
            fxRateToEur = frozenRate.first,
            fxRateDate = frozenRate.second
        )
        com.finance.splitup.data.CategoryDetector.learnCategory(title, category, getApplication())
        if (repository != null) {
            viewModelScope.launch {
                repository.insertExpense(newExpense)
                com.finance.splitup.data.CloudSyncManager.syncExpenseToCloud(newExpense, getApplication())
                triggerImmediateSync()
            }
        } else {
            _expensesFallback.update { current -> listOf(newExpense) + current }
        }
    }

    fun clearBudgetWarning() {
        budgetWarningMessage = null
    }

    /**
     * Bulk-imports parsed CSV expenses (Data Management → Import CSV).
     * Deliberately silent: no budget warnings, no high-value alerts, no
     * category learning — historical data shouldn't spam the user.
     */
    fun importExpensesFromCsv(expenses: List<Expense>, onDone: (imported: Int) -> Unit) {
        if (expenses.isEmpty()) {
            onDone(0)
            return
        }
        // A row with a date the app cannot read is skipped, never moved to
        // today: a bulk import must not invent dates.
        val normalized = expenses.mapNotNull { expense ->
            val date = com.finance.splitup.data.DateUtils.normalizeExpenseDate(expense.date)
            if (date == null) {
                com.finance.splitup.data.AppLog.w(
                    "FinanceViewModel",
                    "CSV row skipped, unreadable date: ${expense.date} (${expense.title})"
                )
                null
            } else {
                expense.copy(date = date)
            }
        }
        if (repository != null) {
            viewModelScope.launch {
                try {
                    normalized.forEach { expense ->
                        repository.insertExpense(expense)
                        com.finance.splitup.data.CloudSyncManager.syncExpenseToCloud(expense, getApplication())
                    }
                    triggerImmediateSync()
                } catch (e: Exception) {
                    com.finance.splitup.data.AppLog.e("FinanceViewModel", "CSV import failed", e)
                }
                onDone(normalized.size)
            }
        } else {
            _expensesFallback.update { current -> normalized.asReversed() + current }
            onDone(normalized.size)
        }
    }

    /** Gap #20: investments exported to CSV can be imported again. */
    fun importInvestmentsFromCsv(
        investments: List<com.finance.splitup.data.db.InvestmentEntity>,
        onDone: (imported: Int) -> Unit
    ) {
        if (investments.isEmpty()) {
            onDone(0)
            return
        }
        if (repository != null) {
            viewModelScope.launch {
                var imported = 0
                for (investment in investments) {
                    try {
                        repository.insertInvestment(investment)
                        imported++
                    } catch (e: Exception) {
                        com.finance.splitup.data.AppLog.e("FinanceViewModel", "Investment CSV row failed", e)
                    }
                }
                triggerImmediateSync()
                onDone(imported)
            }
        } else {
            _investmentsFallback.update { current -> investments.asReversed() + current }
            onDone(investments.size)
        }
    }

    fun deleteExpense(id: String) {
        if (repository != null) {
            viewModelScope.launch {
                val context = try { getApplication<Application>() } catch (_: Exception) { null }
                com.finance.splitup.data.CloudSyncManager.recordPendingDelete(context, com.finance.splitup.data.PersonalDeletePolicy.keyFor("expense", id))
                repository.deleteExpense(id)
                com.finance.splitup.data.CloudSyncManager.deleteExpenseFromCloud(id, context)
                triggerImmediateSync()
            }
        } else {
            _expensesFallback.update { current -> current.filter { it.id != id } }
        }
    }

    fun updateExpense(expense: Expense) {
        val expenseDate = com.finance.splitup.data.DateUtils.normalizeExpenseDate(expense.date)
        if (expenseDate == null) {
            com.finance.splitup.data.UiMessage.show(
                com.finance.splitup.data.DateUtils.unreadableDateMessage(expense.date)
            )
            return
        }
        // Keep the rate the row was entered with; a currency change needs a new one.
        val storedExpense = expenses.value.find { it.id == expense.id }
        val frozenRate = if (storedExpense != null &&
            com.finance.splitup.data.FxRate.code(storedExpense.currency) == com.finance.splitup.data.FxRate.code(expense.currency)
        ) {
            storedExpense.fxRateToEur to storedExpense.fxRateDate
        } else {
            com.finance.splitup.data.FxRate.freeze(expense.currency, lastRateDate())
        }
        val normalizedExpense = expense.copy(
            date = expenseDate,
            fxRateToEur = frozenRate.first,
            fxRateDate = frozenRate.second,
            // R12: an edit is a new version and must win the cloud LWW merge.
            updatedAt = System.currentTimeMillis()
        )
        if (repository != null) {
            viewModelScope.launch {
                repository.insertExpense(normalizedExpense)
                com.finance.splitup.data.CloudSyncManager.syncExpenseToCloud(normalizedExpense, getApplication())
                triggerImmediateSync()
            }
        } else {
            _expensesFallback.update { current ->
                current.map { if (it.id == normalizedExpense.id) normalizedExpense else it }
            }
        }
    }

    fun refreshData() {
        budgetWarningMessage = null
        adoptMissingGroupOwners()
        triggerCloudSync()
    }

    /**
     * Re-stamps the owner on a group that lost it. An older client rewrites the
     * whole group document and does not know `ownerEmail`; without it the
     * creator became a plain member and lost every owner control (two-phone
     * test, 10 Dec). Only a group whose stored creator is this exact account is
     * adopted, so a namesake cannot take over.
     */
    fun adoptMissingGroupOwners() {
        val repo = repository ?: return
        val uid = currentUid
        val email = currentUserEmail
        val name = currentUserName
        if (email.isBlank() && uid.isBlank()) return
        viewModelScope.launch {
            val groupsNow = repo.getAllGroups().firstOrNull() ?: return@launch
            groupsNow.forEach { g ->
                val adopted = com.finance.splitup.data.GroupOwnership.adoptMissingOwner(g, uid, email, name)
                if (adopted != g) {
                    // M7: stamp the owner on the shared doc with a field-level write
                    // first. The rules allow claiming a legacy group only through a
                    // one-time ownerEmail write, so a full-doc push would be refused
                    // before the claim ever landed and the group stayed ownerless.
                    try {
                        val user = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser
                        if (user != null) {
                            com.google.firebase.firestore.FirebaseFirestore.getInstance()
                                .collection("groups").document(g.id)
                                .update(
                                    "ownerEmail", adopted.ownerEmail,
                                    "updatedAt", System.currentTimeMillis()
                                )
                                .await()
                        }
                    } catch (e: Exception) {
                        com.finance.splitup.data.AppLog.w(
                            "FinanceViewModel", "Owner claim write failed for ${g.id}", e
                        )
                    }
                    persistAndSyncGroup(g.id, adopted)
                }
            }
        }
    }

    fun updateBudget(category: String, newLimit: Double) {
        if (repository != null) {
            viewModelScope.launch {
                repository.upsertBudget(category, newLimit)
                com.finance.splitup.data.CloudSyncManager.syncBudgetToCloud(category, newLimit)
                triggerImmediateSync()
            }
        } else {
            _budgetsFallback.update { current ->
                current.toMutableMap().apply {
                    this[category] = newLimit
                }
            }
        }
    }

    val currentUserName: String
        get() {
            val userAuth = try { com.google.firebase.auth.FirebaseAuth.getInstance().currentUser } catch (_: Exception) { null }
            val name = userAuth?.displayName?.ifBlank { null }
            val emailName = userAuth?.email?.substringBefore("@")?.ifBlank { null }
            return name ?: emailName ?: "You"
        }

    val currentUserEmail: String
        get() {
            val userAuth = try { com.google.firebase.auth.FirebaseAuth.getInstance().currentUser } catch (_: Exception) { null }
            return userAuth?.email ?: ""
        }

    val currentUid: String
        get() {
            val userAuth = try { com.google.firebase.auth.FirebaseAuth.getInstance().currentUser } catch (_: Exception) { null }
            return userAuth?.uid ?: ""
        }

    // Group Management
    fun addGroup(
        name: String,
        type: String,
        members: List<String>,
        memberEmails: List<String> = emptyList(),
        emoji: String = "✈️",
        colorHex: String = "#3B82F6",
        pendingMembers: List<String> = emptyList(),
        requireApproval: Boolean = true
    ): String {
        val selfName = currentUserName
        val selfEmail = currentUserEmail.lowercase()
        val cleanMembers = if (members.isEmpty()) listOf(selfName) else members
        val mappedMembers = cleanMembers.map { if (it == "You") selfName else it }
        val finalMembers = (if (mappedMembers.contains(selfName)) mappedMembers else listOf(selfName) + mappedMembers).distinct()
        // Exact text, not a case-folded name match: a second account with the
        // same display name is a real invite, and the old filter dropped it at
        // creation (two-phone QA, 11 Dec: the group had no invite row).
        val finalPending = pendingMembers.filterNot { entry ->
            val e = entry.trim()
            if (e.contains('@')) e.equals(selfEmail, ignoreCase = true) else e == selfName.trim()
        }.distinct()
        // R28: align addresses in finalMembers + finalPending order, not by
        // assuming self is the first row. Same-name contacts stay separate.
        val alignedEmails = com.finance.splitup.data.GroupEmailAlignment.align(
            finalMembers = finalMembers,
            finalPending = finalPending,
            selfName = selfName,
            selfEmail = selfEmail,
            providedEmails = memberEmails
        )

        val newGroup = Group(
            name = name.ifBlank { "New Group" },
            type = type.ifBlank { "Trip" },
            emoji = emoji,
            colorHex = colorHex,
            members = finalMembers,
            pendingMembers = finalPending,
            memberEmails = alignedEmails,
            // The identity of each member, written from the first save. The
            // creator has an account id; the others get one when they join.
            memberAccounts = (finalMembers + finalPending).mapIndexed { index, memberName ->
                if (memberName == selfName) {
                    com.finance.splitup.data.GroupMembers.entry(currentUid, selfName, selfEmail)
                } else {
                    com.finance.splitup.data.GroupMembers.entry(
                        "", memberName, alignedEmails.getOrNull(index).orEmpty()
                    )
                }
            },
            expenses = emptyList(),
            createdBy = selfName,
            ownerEmail = selfEmail,
            requireApproval = requireApproval
        )
        viewModelScope.launch {
            persistNewGroup(newGroup)
            triggerImmediateSync()
        }
        return newGroup.id
    }

    /** Persists an updated group locally and pushes it to the cloud, or
     *  updates the offline fallback list. The single funnel for every
     *  "changed the group" mutation — call after building updatedGroup. */
    internal suspend fun persistAndSyncGroup(groupId: String, updatedGroup: Group) {
        // The first save of an older group writes the member list keyed by
        // account id. Loading never forces a write; saving does.
        val groupToSave = com.finance.splitup.data.GroupMembers.withAccounts(updatedGroup)
        if (repository != null) {
            repository.insertGroup(groupToSave)
            com.finance.splitup.data.CloudSyncManager.syncGroupToCloud(groupToSave, repository, getApplication())
        } else {
            _groupsFallback.update { current ->
                current.map { if (it.id == groupId) groupToSave else it }
            }
        }
    }

    /** Persists a brand-new group locally and pushes it to the cloud, or
     *  prepends it to the offline fallback list. */
    internal suspend fun persistNewGroup(newGroup: Group) {
        if (repository != null) {
            repository.insertGroup(newGroup)
            com.finance.splitup.data.CloudSyncManager.syncGroupToCloud(newGroup, repository, getApplication())
        } else {
            _groupsFallback.update { current -> listOf(newGroup) + current }
        }
    }

    /**
     * True when an approval request is addressed to ME and I may act on it.
     *
     * A request is addressed to one member. The old list showed every PENDING
     * row the phone had synced, so a member saw an approval notification (and a
     * card) for a request the database refused to show them (firestore.rules
     * allow only the addressee), or one addressed to somebody else.
     *
     * A request I sent is never actionable by me, and a request addressed by
     * email to another member is never mine — even when my display name is
     * similar. Legacy rows without an address fall back to the name check.
     */
    internal fun isApprovalActionableByMe(
        req: com.finance.splitup.data.db.GroupApprovalRequestEntity,
        selfName: String = currentUserName,
        selfEmail: String = currentUserEmail
    ): Boolean {
        if (req.status != "PENDING") return false
        if (isApprovalSenderMe(req, selfName, selfEmail)) return false

        val myEmail = selfEmail.trim().lowercase()
        val ownerEmail = req.ownerEmail.trim().lowercase()
        if (ownerEmail.contains('@')) return myEmail.isNotBlank() && ownerEmail == myEmail

        val ownerName = req.ownerName.trim()
        if (ownerName.equals("You", ignoreCase = true)) return true
        if (selfName.isNotBlank() && nameMatches(ownerName.lowercase(), selfName.trim().lowercase())) return true
        return false
    }

    /**
     * True when I sent this request.
     *
     * A stored sender address decides on its own. Display names are not
     * unique: the owner and a member can both be "Sreejith Rajagopalan", and a
     * name match made the owner read the member's request as its own — so the
     * card stayed hidden while the notification arrived (the reported bug).
     */
    internal fun isApprovalSenderMe(
        req: com.finance.splitup.data.db.GroupApprovalRequestEntity,
        selfName: String = currentUserName,
        selfEmail: String = currentUserEmail
    ): Boolean {
        val myEmail = selfEmail.trim().lowercase()
        val senderEmail = req.requestedByEmail.trim().lowercase()
        if (senderEmail.contains('@') && myEmail.isNotBlank()) return senderEmail == myEmail
        return isUserMatch(req.requestedBy, selfName, selfEmail)
    }

    fun isUserMatch(memberName: String, selfName: String, selfEmail: String): Boolean {
        if (memberName.isBlank()) return false
        val mLower = memberName.lowercase().trim()
        val sNameLower = selfName.lowercase().trim()
        val sEmailLower = selfEmail.lowercase().trim()

        if (mLower == "you") return true
        if (sNameLower.isNotBlank()) {
            if (nameMatches(mLower, sNameLower)) return true
            if (mLower == sEmailLower) return true
            if (mLower == sEmailLower.substringBefore("@") && (sNameLower.isBlank() || sNameLower.contains(mLower))) return true
        }
        return false
    }

    /**
     * Membership check for joining a group. When the group stores member
     * emails, the email decides: display names are not unique (two accounts
     * can share a name), so a name match must never make a different account
     * look like an existing member.
     */
    fun isAlreadyMemberOfGroup(group: Group, selfName: String, selfEmail: String): Boolean {
        val email = selfEmail.trim().lowercase()
        val emails = group.memberEmails.map { it.trim().lowercase() }.filter { it.isNotBlank() }
        if (emails.isNotEmpty() && email.isNotBlank()) return emails.contains(email)
        return group.members.any { isUserMatch(it, selfName, selfEmail) }
    }

    fun isMemberMatch(memberInGroup: String, targetName: String, targetEmail: String): Boolean {
        if (memberInGroup.isBlank()) return false
        val mLower = memberInGroup.lowercase().trim()
        val tNameLower = targetName.lowercase().trim()
        val tEmailLower = targetEmail.lowercase().trim()

        if (tNameLower.isNotBlank()) {
            if (nameMatches(mLower, tNameLower)) return true
            if (mLower == tEmailLower) return true
            if (mLower == tEmailLower.substringBefore("@") && (tNameLower.isBlank() || tNameLower.contains(mLower))) return true
        }
        return false
    }

    /**
     * Name identity tolerant to shortened forms, but NOT to different people
     * who share a first name: "Anna Müller" must not match "Anna Schmidt".
     * Accepts full equality, distinct first names, one side being first-name
     * or initials-only, or matching last-name initials ("Geetika P." vs
     * "Geetika Preman").
     */
    private fun nameMatches(aFull: String, bFull: String): Boolean {
        if (aFull == bFull) return true
        val aFirst = aFull.substringBefore(" ")
        val bFirst = bFull.substringBefore(" ")
        if (aFirst != bFirst || aFirst.isBlank()) return false
        val aLast = aFull.substringAfter(" ", "")
        val bLast = bFull.substringAfter(" ", "")
        if (aLast == bLast) return true
        if (aLast.isBlank() || bLast.isBlank()) return true // "Anna" ≈ "Anna Müller"
        val aInitial = aLast.removeSuffix(".").take(1)
        val bInitial = bLast.removeSuffix(".").take(1)
        return aInitial.isNotEmpty() && aInitial == bInitial
    }

    fun acceptGroupInvitation(groupId: String) {
        viewModelScope.launch {
            val group = groups.value.find { it.id == groupId } ?: repository?.getGroupById(groupId) ?: return@launch
            val selfName = currentUserName
            val selfEmail = currentUserEmail.lowercase()
            val userAuth = try { com.google.firebase.auth.FirebaseAuth.getInstance().currentUser } catch (_: Exception) { null }
            val currentUid = userAuth?.uid ?: ""

            fun pendingIsMe(index: Int, name: String): Boolean {
                val paired = com.finance.splitup.data.GroupIdentity.emailOf(
                    group, name, group.members.size + index
                )
                if (paired.isNotBlank() && selfEmail.isNotBlank()) return paired == selfEmail
                return name.trim().equals(selfName.trim(), ignoreCase = true) && selfEmail.isBlank()
            }
            val freshInvite = group.pendingMembers.withIndex().any { (i, n) -> pendingIsMe(i, n) }
            // A removed member's invite is revoked; only a new invite can add them.
            if (com.finance.splitup.data.CloudSyncManager.isRemovedMember(group, selfEmail) && !freshInvite) {
                com.finance.splitup.data.UiMessage.show("The owner removed you from this group. Ask them for a new invite.")
                return@launch
            }

            val alreadyJoined = com.finance.splitup.data.GroupIdentity.isJoinedMember(group, selfName, selfEmail)
            val updatedMembers = if (!alreadyJoined) group.members + selfName else group.members
            val updatedPending = group.pendingMembers.filterIndexed { i, n -> !pendingIsMe(i, n) }
            val updatedUids = if (currentUid.isNotBlank() && !group.memberUids.contains(currentUid)) group.memberUids + currentUid else group.memberUids
            val updatedEmails = if (selfEmail.isNotBlank() && !group.memberEmails.map { it.lowercase() }.contains(selfEmail)) {
                group.memberEmails + selfEmail
            } else group.memberEmails
            val clearedRemoved = group.removedMemberKeys.filterNot { key ->
                val k = key.trim().lowercase()
                k == selfEmail || k == selfName.trim().lowercase() || k == currentUid.trim().lowercase()
            }

            val updatedGroup = com.finance.splitup.data.GroupMembers.withSelfAccount(
                group.copy(
                    members = updatedMembers,
                    pendingMembers = updatedPending,
                    memberUids = updatedUids,
                    memberEmails = updatedEmails,
                    removedMemberKeys = clearedRemoved
                ),
                currentUid, selfName, selfEmail
            )
            logActivity(groupId, selfName, "MEMBER_JOINED", "Accepted group invitation")
            postSystemNotification(
                appString(R.string.notify_invite_accepted_title, fallback = "Invitation Accepted!"),
                appString(
                    R.string.notify_invite_accepted_body, group.name,
                    fallback = "You joined the group '%1\$s'."
                ),
                CHANNEL_GROUP_ACTIVITY
            )

            persistAndSyncGroup(groupId, updatedGroup)
        }
    }

    fun declineGroupInvitation(groupId: String) {
        viewModelScope.launch {
            val group = groups.value.find { it.id == groupId } ?: repository?.getGroupById(groupId) ?: return@launch
            val selfName = currentUserName
            val selfEmail = currentUserEmail.lowercase()
            val userAuth = try { com.google.firebase.auth.FirebaseAuth.getInstance().currentUser } catch (_: Exception) { null }
            val currentUid = userAuth?.uid ?: ""

            // R26: remove only my own row by paired account, never a namesake.
            val updatedMembers = group.members.filterIndexed { index, name ->
                !com.finance.splitup.data.GroupIdentity.isMe(group, name, selfName, selfEmail, index)
            }
            val updatedPending = group.pendingMembers.filterIndexed { index, name ->
                val paired = com.finance.splitup.data.GroupIdentity.emailOf(group, name, group.members.size + index)
                if (paired.isNotBlank() && selfEmail.isNotBlank()) paired != selfEmail
                else !(selfEmail.isBlank() && name.trim().equals(selfName.trim(), ignoreCase = true))
            }
            val updatedEmails = group.memberEmails.filter { e ->
                val eLower = e.lowercase().trim()
                eLower != selfEmail
            }
            val updatedUids = group.memberUids.filter { it != currentUid }
            val updatedAccounts = group.memberAccounts.filterNot { acc ->
                (currentUid.isNotBlank() && acc.uid.trim() == currentUid.trim()) ||
                    (selfEmail.isNotBlank() && acc.email.trim().equals(selfEmail, ignoreCase = true))
            }
            val updatedGroup = group.copy(
                members = updatedMembers,
                pendingMembers = updatedPending,
                memberEmails = updatedEmails,
                memberUids = updatedUids,
                memberAccounts = updatedAccounts
            )

            logActivity(groupId, selfName, "MEMBER_DECLINED", "$selfName declined the invitation to join ${group.name}")
            postSystemNotification(
                appString(R.string.notify_invite_declined_title, fallback = "Invitation Declined"),
                appString(
                    R.string.notify_invite_declined_body, group.name,
                    fallback = "You declined the invitation to join '%1\$s'."
                ),
                CHANNEL_GROUP_ACTIVITY
            )

            if (repository != null) {
                com.finance.splitup.data.CloudSyncManager.syncGroupToCloud(updatedGroup, repository, getApplication())
                if (currentUid.isNotBlank()) {
                    try {
                        val db = com.google.firebase.firestore.FirebaseFirestore.getInstance()
                        db.collection("users").document(currentUid).collection("groups").document(groupId).delete().await()
                    } catch (_: Exception) {}
                }
                repository.deleteGroup(groupId)
                triggerImmediateSync()
            } else {
                _groupsFallback.update { current ->
                    current.filter { it.id != groupId }
                }
            }
        }
    }

    fun deleteGroup(groupId: String) {
        val group = groups.value.find { it.id == groupId }
        // Gap #10: only the owner may delete the group for everyone. Everyone
        // else leaves it, and no local tombstone is written — a tombstone for a
        // group that still exists in the cloud is cleared on the next pull, so
        // the group would come straight back.
        if (group != null && !isGroupOwner(group)) {
            leaveGroup(groupId)
            return
        }
        if (group != null && group.ownerEmail.isBlank() && currentUserEmail.isNotBlank()) {
            // Migrate a legacy group: stamp the owner account on the way out so
            // the next check never needs the display name again. `createdBy`
            // keeps its display name — writing the uid here made the group
            // header show a raw Firebase id.
            val stamped = group.copy(ownerEmail = currentUserEmail.lowercase())
            viewModelScope.launch { persistAndSyncGroup(groupId, stamped) }
        }
        val groupName = group?.name ?: "Group"
        postSystemNotification(
            "Group Deleted",
            "You deleted the group '$groupName'.",
            CHANNEL_GROUP_ACTIVITY,
            groupId = groupId
        )
        if (repository != null) {
            viewModelScope.launch {
                com.finance.splitup.data.CloudSyncManager.markGroupLocallyTombstoned(getApplication(), groupId)
                repository.deleteGroup(groupId)
                com.finance.splitup.data.CloudSyncManager.deleteGroupFromCloud(groupId, repository, getApplication())
                triggerImmediateSync()
            }
        } else {
            _groupsFallback.update { current -> current.filter { it.id != groupId } }
        }
    }

    /**
     * Gap #11 plus ownership transfer: a member leaves; an owner hands the
     * group to another member first, or deletes it when there is nobody to
     * hand it to.
     */
    fun leaveGroup(groupId: String) {
        val group = groups.value.find { it.id == groupId }
            ?: _groupsFallback.value.find { it.id == groupId }
        if (group != null && isGroupOwner(group)) {
            when (val decision = com.finance.splitup.data.OwnershipTransfer.decide(group, currentUserEmail, currentUid, null)) {
                is com.finance.splitup.data.TransferDecision.Transfer -> {
                    viewModelScope.launch {
                        val moved = applyOwnershipTransfer(group, decision.target)
                        if (!moved) {
                            com.finance.splitup.data.UiMessage.show(
                                getApplication<Application>().getString(com.finance.splitup.R.string.transfer_failed)
                            )
                            return@launch
                        }
                        leaveGroupAsMember(groupId)
                    }
                    return
                }
                is com.finance.splitup.data.TransferDecision.UnmappedMembers -> {
                    com.finance.splitup.data.UiMessage.show(
                        getApplication<Application>().getString(com.finance.splitup.R.string.leave_owner_unmapped)
                    )
                    return
                }
                else -> {
                    com.finance.splitup.data.UiMessage.show(
                        getApplication<Application>().getString(com.finance.splitup.R.string.leave_owner_no_member)
                    )
                    return
                }
            }
        }
        leaveGroupAsMember(groupId)
    }

    private fun leaveGroupAsMember(groupId: String) {
        viewModelScope.launch {
            try {
                repository?.deleteGroup(groupId)
                com.finance.splitup.data.CloudSyncManager.deleteGroupFromCloud(
                    groupId, repository, getApplication()
                )
                // Gap #26: membership changes belong in the group's activity feed.
                logActivity(groupId, currentUserName, "MEMBER_LEFT", "${currentUserName} left the group")
            } catch (e: Exception) {
                com.finance.splitup.data.AppLog.e("FinanceViewModel", "Leave group failed for $groupId", e)
                com.finance.splitup.data.UiMessage.show("Could not leave the group. Try again when online.")
            }
            triggerImmediateSync()
        }
    }

    // ---------- Ownership transfer ----------

    /**
     * One path for Leave group, Delete Account and the group menu. The group
     * and its history stay; only the owner fields change.
     */
    fun transferOwnership(
        groupId: String,
        newOwnerUid: String,
        onDone: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        val group = groups.value.find { it.id == groupId }
            ?: _groupsFallback.value.find { it.id == groupId }
        if (group == null) {
            onDone(false, getApplication<Application>().getString(com.finance.splitup.R.string.transfer_failed))
            return
        }
        when (val decision = com.finance.splitup.data.OwnershipTransfer.decide(group, currentUserEmail, currentUid, newOwnerUid)) {
            is com.finance.splitup.data.TransferDecision.Transfer -> viewModelScope.launch {
                val ok = applyOwnershipTransfer(group, decision.target)
                onDone(
                    ok,
                    if (ok) getApplication<Application>()
                        .getString(com.finance.splitup.R.string.transfer_done, decision.target.name)
                    else getApplication<Application>().getString(com.finance.splitup.R.string.transfer_failed)
                )
            }
            is com.finance.splitup.data.TransferDecision.UnmappedMembers -> onDone(
                false,
                getApplication<Application>().getString(com.finance.splitup.R.string.transfer_unmapped)
            )
            is com.finance.splitup.data.TransferDecision.NotAMember -> onDone(
                false,
                getApplication<Application>().getString(com.finance.splitup.R.string.transfer_not_member)
            )
            else -> onDone(
                false,
                getApplication<Application>().getString(com.finance.splitup.R.string.transfer_no_member)
            )
        }
    }

    private suspend fun applyOwnershipTransfer(
        group: Group,
        target: com.finance.splitup.data.TransferTarget
    ): Boolean {
        return try {
            // The cloud decides first, inside a transaction that checks the
            // owner this device expected. A second transfer from a stale copy
            // loses instead of overwriting this one.
            val moved = com.finance.splitup.data.CloudSyncManager.transferGroupOwner(
                groupId = group.id,
                expectedOwnerEmail = group.ownerEmail,
                newOwnerEmail = target.email,
                newOwnerName = target.name
            )
            // false = another device already owns the group; null = the cloud
            // cannot be reached, so the local transfer still runs.
            if (moved == false) return false
            val updated = group.copy(
                ownerEmail = target.email,
                createdBy = target.name,
                updatedAt = System.currentTimeMillis()
            )
            persistAndSyncGroup(group.id, updated)
            withdrawPendingRequestsForGroup(group.id)
            logActivity(
                group.id, currentUserName, "OWNER_CHANGED",
                "${currentUserName} made ${target.name} the owner"
            )
            true
        } catch (e: Exception) {
            com.finance.splitup.data.AppLog.e("FinanceViewModel", "Ownership transfer failed for ${group.id}", e)
            false
        }
    }

    /** A new owner must not approve a change that was asked of the old one. */
    private suspend fun withdrawPendingRequestsForGroup(groupId: String) {
        val repo = repository ?: return
        try {
            repo.getAllApprovalRequests()
                .filter { it.groupId == groupId && it.status == "PENDING" }
                .forEach { request ->
                    repo.updateApprovalRequestStatus(request.id, "WITHDRAWN")
                    com.finance.splitup.data.CloudSyncApprovals
                        .updateApprovalRequestStatusInCloud(request.id, "WITHDRAWN")
                }
        } catch (e: Exception) {
            com.finance.splitup.data.AppLog.w("FinanceViewModel", "Could not withdraw pending requests for $groupId", e)
        }
    }

    /**
     * Delete Account: every owned group is transferred or deleted first.
     * Returns one plain sentence per group that could not be handled.
     */
    suspend fun prepareAccountDeletion(
        ownerEmail: String = currentUserEmail,
        ownerUid: String = currentUid
    ): List<String> {
        val owned = com.finance.splitup.data.OwnershipTransfer.ownedGroups(groups.value, ownerEmail)
        val failures = mutableListOf<String>()
        for (group in owned) {
            when (val decision = com.finance.splitup.data.OwnershipTransfer.decide(group, ownerEmail, ownerUid, null)) {
                is com.finance.splitup.data.TransferDecision.Transfer -> {
                    if (!applyOwnershipTransfer(group, decision.target)) {
                        failures += com.finance.splitup.data.OwnershipTransfer
                            .deletionBlockMessage(group.name, "the owner could not be changed")
                    }
                }
                is com.finance.splitup.data.TransferDecision.UnmappedMembers -> failures +=
                    com.finance.splitup.data.OwnershipTransfer.deletionBlockMessage(
                        group.name,
                        "the members have no account id yet, so the next owner cannot be chosen"
                    )
                else -> failures += com.finance.splitup.data.OwnershipTransfer
                    .deletionBlockMessage(group.name, "no other member has an email address")
            }
        }
        return failures
    }

    // ---------- Invite preview and join requests ----------

    private val _joinRequests = MutableStateFlow<Map<String, List<com.finance.splitup.data.JoinRequest>>>(emptyMap())
    val joinRequests: StateFlow<Map<String, List<com.finance.splitup.data.JoinRequest>>> =
        _joinRequests.asStateFlow()

    /**
     * Creates a fresh single-use token and returns the link the owner shares.
     * The failure reason says whether the rules refused the write or the phone
     * is offline, so the message can tell the truth.
     */
    fun createInviteLink(
        groupId: String,
        onResult: (String?, com.finance.splitup.data.InviteFailure) -> Unit
    ) {
        val group = groups.value.find { it.id == groupId }
            ?: _groupsFallback.value.find { it.id == groupId }
        if (group == null) {
            onResult(null, com.finance.splitup.data.InviteFailure.Other)
            return
        }
        viewModelScope.launch {
            val token = com.finance.splitup.data.GroupInvites.newToken()
            val preview = com.finance.splitup.data.GroupInvites.previewOf(
                group, token, System.currentTimeMillis(), currentUserName
            )
            val failure = com.finance.splitup.data.CloudSyncManager.createInvitePreview(preview, token)
            onResult(
                if (failure == com.finance.splitup.data.InviteFailure.None) {
                    com.finance.splitup.data.GroupInvites.link(groupId, token)
                } else null,
                failure
            )
        }
    }

    /**
     * Reads the preview for a signed-in person. A null preview with
     * InviteFailure.None means the token is unknown, used or past its 7 days.
     */
    fun openInvite(
        groupId: String,
        token: String,
        onResult: (com.finance.splitup.data.InviteOpen) -> Unit
    ) {
        viewModelScope.launch {
            onResult(com.finance.splitup.data.CloudSyncManager.fetchInvitePreview(groupId, token))
        }
    }

    /** The invited person asks to join; the owner applies it. */
    fun requestToJoin(
        preview: com.finance.splitup.data.InvitePreview,
        token: String,
        onDone: (Boolean, String) -> Unit
    ) {
        val user = try { com.google.firebase.auth.FirebaseAuth.getInstance().currentUser } catch (_: Exception) { null }
        if (user == null) {
            onDone(false, getApplication<Application>().getString(com.finance.splitup.R.string.invite_sign_in_first))
            return
        }
        viewModelScope.launch {
            val request = com.finance.splitup.data.JoinRequest(
                groupId = preview.groupId,
                uid = user.uid,
                email = user.email.orEmpty().lowercase().trim(),
                name = currentUserName,
                requestedAt = System.currentTimeMillis(),
                token = token
            )
            val failure = com.finance.splitup.data.CloudSyncManager.requestToJoin(request)
            val message = when (failure) {
                com.finance.splitup.data.InviteFailure.None -> com.finance.splitup.R.string.invite_request_sent
                com.finance.splitup.data.InviteFailure.Permission -> com.finance.splitup.R.string.invite_join_blocked
                com.finance.splitup.data.InviteFailure.Network -> com.finance.splitup.R.string.invite_needs_connection
                else -> com.finance.splitup.R.string.invite_request_failed
            }
            onDone(
                failure == com.finance.splitup.data.InviteFailure.None,
                getApplication<Application>().getString(message)
            )
        }
    }

    fun loadJoinRequests(groupId: String) {
        val group = groups.value.find { it.id == groupId } ?: return
        if (!isGroupOwner(group)) return
        viewModelScope.launch {
            // Expired invites are removed when the owner opens the group.
            com.finance.splitup.data.CloudSyncManager.deleteExpiredInvites(groupId)
            val requests = com.finance.splitup.data.CloudSyncManager.fetchJoinRequests(groupId)
            _joinRequests.update { it + (groupId to requests) }
        }
    }

    /** One tap on the owner's device adds the member and uses up the token. */
    fun approveJoinRequest(request: com.finance.splitup.data.JoinRequest, onDone: (Boolean) -> Unit = {}) {
        val group = groups.value.find { it.id == request.groupId }
            ?: _groupsFallback.value.find { it.id == request.groupId }
        if (group == null || !isGroupOwner(group)) {
            onDone(false)
            return
        }
        viewModelScope.launch {
            try {
                val name = request.name.ifBlank { request.email.substringBefore("@") }
                val members = com.finance.splitup.data.GroupInvites.membersAfterJoin(group, request)
                val emails = if (group.memberEmails.none { it.equals(request.email, ignoreCase = true) }) {
                    group.memberEmails + request.email.lowercase().trim()
                } else group.memberEmails
                val uids = if (request.uid.isNotBlank() && !group.memberUids.contains(request.uid)) {
                    group.memberUids + request.uid
                } else group.memberUids
                // The member that joins gets an account id at once, so this
                // group can be handed over by id and never by name.
                val accounts = (com.finance.splitup.data.GroupMembers.of(group)
                    .filterNot { it.uid.isNotBlank() && it.uid == request.uid }) +
                    com.finance.splitup.data.GroupMembers.entry(
                        request.uid, name, request.email
                    )
                val clearedRemoved = group.removedMemberKeys.filterNot { key ->
                    val k = key.trim().lowercase()
                    k == request.email.trim().lowercase() ||
                        k == name.trim().lowercase() ||
                        (request.uid.isNotBlank() && k == request.uid.trim().lowercase())
                }
                val updated = group.copy(
                    members = members,
                    memberEmails = emails,
                    memberUids = uids,
                    memberAccounts = accounts,
                    removedMemberKeys = clearedRemoved,
                    updatedAt = System.currentTimeMillis()
                )
                persistAndSyncGroup(group.id, updated)
                com.finance.splitup.data.CloudSyncManager.deleteJoinRequest(group.id, request.uid)
                // The invite is single use: accepted means removed.
                if (request.token.isNotBlank()) {
                    com.finance.splitup.data.CloudSyncManager.deleteInvitePreview(group.id, request.token)
                }
                logActivity(group.id, currentUserName, "MEMBER_JOINED", "$name joined the group")
                _joinRequests.update { current ->
                    current + (group.id to current[group.id].orEmpty().filterNot { it.uid == request.uid })
                }
                onDone(true)
            } catch (e: Exception) {
                com.finance.splitup.data.AppLog.e("FinanceViewModel", "Could not apply the join request", e)
                onDone(false)
            }
        }
    }

    fun dismissJoinRequest(request: com.finance.splitup.data.JoinRequest) {
        viewModelScope.launch {
            com.finance.splitup.data.CloudSyncManager.deleteJoinRequest(request.groupId, request.uid)
            // A refused invite is removed too, so the link cannot be used again.
            if (request.token.isNotBlank()) {
                com.finance.splitup.data.CloudSyncManager.deleteInvitePreview(request.groupId, request.token)
            }
            _joinRequests.update { current ->
                current + (request.groupId to current[request.groupId].orEmpty().filterNot { it.uid == request.uid })
            }
        }
    }

    fun archiveGroup(groupId: String) {
        val group = groups.value.find { it.id == groupId } ?: return
        val updated = group.copy(isArchived = true, updatedAt = System.currentTimeMillis())
        viewModelScope.launch {
            if (repository != null) {
                repository.insertGroup(updated)
            } else {
                _groupsFallback.update { current -> current.map { if (it.id == groupId) updated else it } }
            }
            try {
                val db = com.google.firebase.firestore.FirebaseFirestore.getInstance()
                val currentUser = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser
                val groupMap = mapOf(
                    "id" to updated.id,
                    "name" to updated.name,
                    "type" to updated.type,
                    "members" to updated.members,
                    "pendingMembers" to updated.pendingMembers,
                    "memberUids" to updated.memberUids,
                    "memberEmails" to updated.memberEmails,
                    "expenses" to updated.expenses,
                    "createdBy" to updated.createdBy,
                    "updatedAt" to updated.updatedAt,
                    "emoji" to updated.emoji,
                    "colorHex" to updated.colorHex,
                    "isArchived" to updated.isArchived
                )
                val batch = db.batch()
                val globalRef = db.collection("groups").document(groupId)
                batch.set(globalRef, groupMap, com.google.firebase.firestore.SetOptions.merge())
                if (currentUser != null) {
                    val userGroupRef = db.collection("users").document(currentUser.uid).collection("groups").document(groupId)
                    batch.set(userGroupRef, groupMap, com.google.firebase.firestore.SetOptions.merge())
                }
                batch.commit().await()
            } catch (e: Exception) {
                com.finance.splitup.data.AppLog.e("FinanceViewModel", "Failed to sync group archive state to cloud", e)
            }
            triggerImmediateSync()
        }
        postSystemNotification(
            "Group Archived",
            "You archived the group '${group.name}'.",
            CHANNEL_GROUP_ACTIVITY,
            groupId = groupId
        )
    }

    fun unarchiveGroup(groupId: String) {
        val group = groups.value.find { it.id == groupId } ?: return
        val updated = group.copy(isArchived = false, updatedAt = System.currentTimeMillis())
        viewModelScope.launch {
            if (repository != null) {
                repository.insertGroup(updated)
            } else {
                _groupsFallback.update { current -> current.map { if (it.id == groupId) updated else it } }
            }
            try {
                val db = com.google.firebase.firestore.FirebaseFirestore.getInstance()
                val currentUser = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser
                val groupMap = mapOf(
                    "id" to updated.id,
                    "name" to updated.name,
                    "type" to updated.type,
                    "members" to updated.members,
                    "pendingMembers" to updated.pendingMembers,
                    "memberUids" to updated.memberUids,
                    "memberEmails" to updated.memberEmails,
                    "expenses" to updated.expenses,
                    "createdBy" to updated.createdBy,
                    "updatedAt" to updated.updatedAt,
                    "emoji" to updated.emoji,
                    "colorHex" to updated.colorHex,
                    "isArchived" to updated.isArchived
                )
                val batch = db.batch()
                val globalRef = db.collection("groups").document(groupId)
                batch.set(globalRef, groupMap, com.google.firebase.firestore.SetOptions.merge())
                if (currentUser != null) {
                    val userGroupRef = db.collection("users").document(currentUser.uid).collection("groups").document(groupId)
                    batch.set(userGroupRef, groupMap, com.google.firebase.firestore.SetOptions.merge())
                }
                batch.commit().await()
            } catch (e: Exception) {
                com.finance.splitup.data.AppLog.e("FinanceViewModel", "Failed to sync group unarchive state to cloud", e)
            }
            triggerImmediateSync()
        }
    }

    internal suspend fun verifyGroupActiveOrPurge(groupId: String): Boolean {
        val context = getApplication<Application>()
        // A local tombstone alone is not proof that the group is gone: it can be
        // the leftover of a delete that never reached the cloud (that is how
        // Saturday Plan was lost). Only the shared tombstone blocks work here.
        val db = try { com.google.firebase.firestore.FirebaseFirestore.getInstance() } catch (_: Exception) { return true }
        try {
            val deletedDoc = db.collection("deleted_groups").document(groupId).get().await()
            if (deletedDoc.exists()) {
                com.finance.splitup.data.CloudSyncManager.markGroupLocallyTombstoned(context, groupId)
                purgeDeletedGroupLocally(groupId)
                return false
            }
        } catch (_: Exception) {
            // Offline fallback
        }
        // No shared tombstone: the group is still alive for everyone, so drop any
        // stale local mark and let the normal flows continue.
        com.finance.splitup.data.CloudSyncManager.clearGroupLocalTombstone(context, groupId)
        return true
    }

    private fun purgeDeletedGroupLocally(groupId: String) {
        val groupName = groups.value.find { it.id == groupId }?.name ?: "Group"
        postSystemNotification(
            "Action Blocked",
            "The group '$groupName' has been deleted by its owner and can no longer be modified.",
            CHANNEL_GROUP_ACTIVITY
        )
        if (repository != null) {
            viewModelScope.launch {
                repository.deleteGroup(groupId)
                val user = try { com.google.firebase.auth.FirebaseAuth.getInstance().currentUser } catch (_: Exception) { null }
                val db = try { com.google.firebase.firestore.FirebaseFirestore.getInstance() } catch (_: Exception) { null }
                if (db != null && user != null) {
                    try {
                        db.collection("users").document(user.uid).collection("groups").document(groupId).delete().await()
                    } catch (_: Exception) {}
                }
            }
        } else {
            _groupsFallback.update { current -> current.filter { it.id != groupId } }
        }
    }

    fun addGroupMember(groupId: String, memberName: String, memberEmail: String = "", isPending: Boolean = true) {
        viewModelScope.launch {
            if (!verifyGroupActiveOrPurge(groupId)) return@launch
            if (memberName.isBlank()) return@launch
            val group = groups.value.find { it.id == groupId } ?: repository?.getGroupById(groupId) ?: return@launch
            val selfName = currentUserName
            val selfEmail = currentUserEmail.lowercase()
            val resolvedName = if (memberName == "You") selfName else memberName

            // Prevent adding oneself or duplicate existing members. A known
            // email decides on its own: two accounts can share a display name,
            // and the name check used to treat the other account as "self" and
            // drop the invite without a word (QA two-phone, 10 Dec).
            val isSelf = com.finance.splitup.data.GroupMembership.isSelf(
                resolvedName, memberEmail, selfName, selfEmail
            ) { isUserMatch(it, selfName, selfEmail) }

            val isAlreadyMember = com.finance.splitup.data.GroupMembership.isAlreadyIn(
                group, resolvedName, memberEmail
            ) { n ->
                group.members.any { isMemberMatch(it, n, memberEmail) } ||
                        group.pendingMembers.any { isMemberMatch(it, n, memberEmail) }
            }

            if (isSelf || isAlreadyMember) {
                return@launch
            }

            val updatedMembers: List<String>
            val updatedPending: List<String>

            if (isPending) {
                updatedMembers = group.members
                updatedPending = if (!group.pendingMembers.contains(resolvedName) && resolvedName != selfName && !group.members.contains(resolvedName)) {
                    group.pendingMembers + resolvedName
                } else group.pendingMembers
            } else {
                updatedMembers = if (!group.members.contains(resolvedName)) group.members + resolvedName else group.members
                updatedPending = group.pendingMembers.filter { !isMemberMatch(it, resolvedName, memberEmail) }
            }

            val updatedEmails = if (memberEmail.isNotBlank() && !group.memberEmails.map { it.lowercase() }.contains(memberEmail.lowercase())) {
                group.memberEmails + memberEmail
            } else group.memberEmails

            if (updatedMembers != group.members || updatedPending != group.pendingMembers || updatedEmails != group.memberEmails) {
                // R18: a new invite clears the old removal tombstone for this person.
                val clearedRemoved = group.removedMemberKeys.filterNot { key ->
                    val k = key.trim().lowercase()
                    (memberEmail.isNotBlank() && k == memberEmail.trim().lowercase()) ||
                        k == resolvedName.trim().lowercase()
                }
                val accountsNow = com.finance.splitup.data.GroupMembers.of(group)
                val withPendingAccount = if (memberEmail.isNotBlank() && accountsNow.none {
                        it.email.trim().equals(memberEmail.trim(), ignoreCase = true)
                    }
                ) accountsNow + com.finance.splitup.data.GroupMembers.entry("", resolvedName, memberEmail)
                else accountsNow
                val updatedGroup = group.copy(
                    members = updatedMembers,
                    pendingMembers = updatedPending,
                    memberEmails = updatedEmails,
                    memberAccounts = withPendingAccount,
                    removedMemberKeys = clearedRemoved
                )
                logActivity(groupId, selfName, "MEMBER_ADDED", "Invited member '$resolvedName'")
                if (isPending) {
                    postSystemNotification("Group Invitation Sent", "Invitation sent to $resolvedName for ${group.name}.", CHANNEL_GROUP_ACTIVITY)
                } else {
                    postSystemNotification("Group Member Joined", "$resolvedName has joined ${group.name}!", CHANNEL_GROUP_ACTIVITY)
                    // Tell the rest of the group even when their app is in the background.
                    com.finance.splitup.data.CloudSyncApprovals.sendGroupActivityNotification(
                        updatedGroup, "Group Member Joined", "$resolvedName has joined '${group.name}'."
                    )
                }
                persistAndSyncGroup(groupId, updatedGroup)
            }
        }
    }

    fun removeGroupMember(groupId: String, memberName: String, memberEmail: String = "") {
        viewModelScope.launch {
            if (!verifyGroupActiveOrPurge(groupId)) return@launch
            val group = groups.value.find { it.id == groupId } ?: repository?.getGroupById(groupId) ?: return@launch
            // Gap #11: only the owner may remove other members.
            if (!isGroupOwner(group)) {
                com.finance.splitup.data.UiMessage.show("Only the group owner can remove members.")
                return@launch
            }
            val selfName = currentUserName
            // A known email decides. When no address is known, only the exact
            // text may mark the row as mine: a namesake row must be removable,
            // and the removed name is also matched against my own row below.
            val isOwnRow = if (memberEmail.isNotBlank()) {
                com.finance.splitup.data.GroupMembership.isSelf(memberName, memberEmail, selfName, currentUserEmail)
            } else {
                memberName.trim() == selfName.trim()
            }
            if (isOwnRow) {
                com.finance.splitup.data.UiMessage.show("That row is your own account, so it cannot be removed.")
                return@launch
            }
            
            val targetNameLower = memberName.lowercase().trim()
            val targetClean = targetNameLower.replace(" ", "").replace(".", "")
            
            // R24: use the row email from the dialog/identity pairing; never guess a
            // different same-name account from the registered-users list.
            val memberIndex = group.members.indexOfFirst { it.trim().equals(memberName.trim(), ignoreCase = true) }
            val pendingIndex = group.pendingMembers.indexOfFirst { it.trim().equals(memberName.trim(), ignoreCase = true) }
            val rowIndex = when {
                memberIndex >= 0 -> memberIndex
                pendingIndex >= 0 -> group.members.size + pendingIndex
                else -> -1
            }
            val pairedEmail = if (rowIndex >= 0) {
                com.finance.splitup.data.GroupIdentity.emailOf(group, memberName, rowIndex).lowercase().trim()
            } else ""
            val resolvedEmail = if (memberEmail.isNotBlank()) {
                memberEmail.lowercase().trim()
            } else pairedEmail

            val matchedAccount = group.memberAccounts.firstOrNull { acc ->
                (resolvedEmail.isNotBlank() && acc.email.trim().equals(resolvedEmail, ignoreCase = true)) ||
                    (resolvedEmail.isBlank() && acc.name.trim().equals(memberName.trim(), ignoreCase = true) &&
                        group.memberAccounts.count { it.name.trim().equals(memberName.trim(), ignoreCase = true) } == 1)
            }
            var removedUid = matchedAccount?.uid?.trim().orEmpty()
            if (removedUid.isBlank() && resolvedEmail.isNotBlank()) {
                try {
                    val db = com.google.firebase.firestore.FirebaseFirestore.getInstance()
                    val lookup = db.collection("user_lookup").document(resolvedEmail).get().await()
                    removedUid = lookup.getString("uid")?.trim().orEmpty()
                } catch (_: Exception) {}
            }

            // Without an address two rows with the same name cannot be told
            // apart, and a name match would delete BOTH of them.
            if (resolvedEmail.isBlank() &&
                (group.members.count { it.trim().equals(memberName.trim(), ignoreCase = true) } +
                    group.pendingMembers.count { it.trim().equals(memberName.trim(), ignoreCase = true) }) > 1
            ) {
                com.finance.splitup.data.UiMessage.show("Two members share this name. Refresh the group so the app can tell them apart.")
                return@launch
            }

            // Remove the row that belongs to that account, never every row that
            // shares its name.
            fun isTargetRow(row: String, index: Int): Boolean = if (resolvedEmail.isNotBlank()) {
                com.finance.splitup.data.GroupIdentity.emailOf(group, row, index) == resolvedEmail
            } else {
                row.trim().equals(memberName.trim(), ignoreCase = true)
            }
            val updatedMembers = group.members.filterIndexed { index, row ->
                !isTargetRow(row, index) && row.trim().lowercase() != resolvedEmail
            }
            val updatedPending = group.pendingMembers.filterIndexed { index, row ->
                !isTargetRow(row, group.members.size + index) && row.trim().lowercase() != resolvedEmail
            }
            // R24: drop only the removed row's address, never every address
            // whose local part happens to match the display name.
            val emailToDrop = resolvedEmail.ifBlank { pairedEmail }
            val updatedEmails = if (emailToDrop.isBlank()) group.memberEmails
            else group.memberEmails.filterNot { it.trim().equals(emailToDrop, ignoreCase = true) }
            val updatedUids = if (removedUid.isNotBlank()) group.memberUids.filter { it != removedUid } else group.memberUids
            val updatedAccounts = group.memberAccounts.filterNot { acc ->
                (removedUid.isNotBlank() && acc.uid.trim() == removedUid) ||
                    (emailToDrop.isNotBlank() && acc.email.trim().equals(emailToDrop, ignoreCase = true)) ||
                    (emailToDrop.isBlank() && removedUid.isBlank() &&
                        acc.name.trim().equals(memberName.trim(), ignoreCase = true))
            }

            // Record the removal as a tombstone. Without it the push merge reads
            // an empty pending list as "no information" and takes the removed
            // invite back from the cloud copy. A name two rows share is NOT
            // recorded: the prune matches names without case, so it would delete
            // the other namesake too (two-phone QA, 11 Dec: Remove left the group
            // with 0 members).
            val nameIsShared = (group.members + group.pendingMembers)
                .count { it.trim().equals(memberName.trim(), ignoreCase = true) } > 1
            val removedKeys = (group.removedMemberKeys + listOfNotNull(
                emailToDrop.trim().lowercase().takeIf { it.isNotEmpty() },
                removedUid.trim().lowercase().takeIf { it.isNotEmpty() },
                memberName.trim().lowercase().takeIf { !nameIsShared }
            ))
                .filter { it.isNotEmpty() }
                .distinct()
            val updatedGroup = group.copy(
                members = updatedMembers,
                pendingMembers = updatedPending,
                memberEmails = updatedEmails,
                memberUids = updatedUids,
                memberAccounts = updatedAccounts,
                removedMemberKeys = removedKeys.takeLast(100)
            )
            // R53/R54: users/{uid}/** is owner-only, so the owner's phone cannot
            // delete another account's user-group link (the write is refused with
            // PERMISSION_DENIED). Access is revoked by removing the member from
            // memberUids and memberEmails on the group document: the removed
            // account's next sync then gets PERMISSION_DENIED on the group read
            // and drops its stale link and local copy (see fetchAllUserDataFromCloud).
            // Notify remaining members about the departure
            if (updatedMembers.isNotEmpty()) {
                postSystemNotification("Group Member Left", "$memberName has left ${group.name} group.", CHANNEL_GROUP_ACTIVITY)
                com.finance.splitup.data.CloudSyncApprovals.sendGroupActivityNotification(
                    updatedGroup, "Group Member Left", "$memberName has left '${group.name}'."
                )
            }
            // The removed member must hear about it too — without this they only
            // find out when their local copy silently changes on next sync.
            if (resolvedEmail.isNotBlank() || memberName.isNotBlank()) {
                com.finance.splitup.data.CloudSyncApprovals.sendGroupActivityNotification(
                    group, "Removed from '${group.name}'",
                    "$selfName removed you from '${group.name}'.",
                    targetEmail = resolvedEmail.ifBlank { null },
                    targetName = memberName
                )
            }
            logActivity(groupId, selfName, "MEMBER_REMOVED", "Removed member '$memberName'")
            persistAndSyncGroup(groupId, updatedGroup)
        }
    }

    fun joinGroupViaInvite(groupId: String, onJoined: () -> Unit, onError: (String) -> Unit) {
        viewModelScope.launch {
            try {
                if (!verifyGroupActiveOrPurge(groupId)) {
                    onError("This group has been deleted by its owner.")
                    return@launch
                }
                val db = try { com.google.firebase.firestore.FirebaseFirestore.getInstance() } catch (e: Exception) {
                    onError(e.localizedMessage ?: "Firebase not configured")
                    return@launch
                }
                val userAuth = try { com.google.firebase.auth.FirebaseAuth.getInstance().currentUser } catch (_: Exception) { null }
                if (userAuth == null) {
                    // Without an account the join write cannot authenticate, and the group
                    // read would be denied — surface the real cause instead of a misleading
                    // "group does not exist".
                    onError("Sign in to SplitUp first, then open the invite link again")
                    return@launch
                }

                val snapshot = db.collection("groups").document(groupId).get().await()
                if (snapshot.exists()) {
                    val group = snapshot.toObject(Group::class.java)?.withDocumentId(groupId)
                    if (group != null) {
                        val currentUserName = userAuth?.displayName ?: userAuth?.email?.substringBefore("@") ?: "Friend"
                        val currentEmail = userAuth?.email?.lowercase() ?: ""
                        val currentUid = userAuth?.uid ?: ""

                        // A removed member's link is revoked: the group records their
                        // address in removedMemberKeys, and the link must not add
                        // them back. A new invite (a fresh pending row) is the only
                        // way back in.
                        val wasRemoved = com.finance.splitup.data.CloudSyncManager.isRemovedMember(group, currentEmail)
                        if (wasRemoved) {
                            onError("The owner removed you from this group. Ask them for a new invite.")
                            return@launch
                        }
                        val alreadyMember = isAlreadyMemberOfGroup(group, currentUserName, currentEmail)
                        val updatedMembers = if (alreadyMember) group.members else group.members + currentUserName
                        val updatedPending = group.pendingMembers.filter { !isUserMatch(it, currentUserName, currentEmail) }
                        val updatedUids = if (currentUid.isNotBlank() && !group.memberUids.contains(currentUid)) group.memberUids + currentUid else group.memberUids
                        val updatedEmails = if (currentEmail.isNotBlank() && !group.memberEmails.map { it.lowercase() }.contains(currentEmail)) group.memberEmails + currentEmail else group.memberEmails

                        val joinedGroup = com.finance.splitup.data.GroupMembers.withSelfAccount(
                            group.copy(
                                members = updatedMembers,
                                pendingMembers = updatedPending,
                                memberUids = updatedUids,
                                memberEmails = updatedEmails,
                                removedMemberKeys = group.removedMemberKeys.filterNot { key ->
                                    val k = key.trim().lowercase()
                                    k == currentEmail || k == currentUserName.trim().lowercase() || k == currentUid.trim().lowercase()
                                }
                            ),
                            currentUid, currentUserName, currentEmail
                        )
                        // Idempotent: re-opening the invite link when already a
                        // member must not fire another "Member Joined" push.
                        val wasAlreadyMember = updatedMembers.size == group.members.size &&
                            updatedUids.size == group.memberUids.size &&
                            updatedEmails.size == group.memberEmails.size &&
                            alreadyMember

                        // Transactional member append: two people joining at the same
                        // moment previously raced on a whole-document read-modify-write
                        // and one of them silently dropped off the members list.
                        var cloudWriteSucceeded = false
                        try {
                            db.runTransaction { txn ->
                                val snap = txn.get(db.collection("groups").document(groupId))
                                if (!snap.exists()) throw IllegalStateException("Group no longer exists")
                                val cloud = snap.toObject(Group::class.java)?.withDocumentId(groupId) ?: group
                                val tMembers = if (isAlreadyMemberOfGroup(cloud, currentUserName, currentEmail)) cloud.members else cloud.members + currentUserName
                                val tPending = cloud.pendingMembers.filter { !isUserMatch(it, currentUserName, currentEmail) }
                                val tUids = if (currentUid.isNotBlank() && !cloud.memberUids.contains(currentUid)) cloud.memberUids + currentUid else cloud.memberUids
                                val tEmails = if (currentEmail.isNotBlank() && !cloud.memberEmails.map { it.lowercase() }.contains(currentEmail)) cloud.memberEmails + currentEmail else cloud.memberEmails
                                val tAccounts = com.finance.splitup.data.GroupMembers.withSelfAccount(
                                    cloud.copy(members = tMembers, pendingMembers = tPending, memberUids = tUids, memberEmails = tEmails),
                                    currentUid, currentUserName, currentEmail
                                )
                                txn.set(db.collection("groups").document(groupId), tAccounts)
                            }.await()
                            cloudWriteSucceeded = true
                        } catch (e: Exception) {
                            com.finance.splitup.data.AppLog.w("FinanceViewModel", "Transactional join failed for $groupId; falling back to whole-doc sync", e)
                        }

                        if (repository != null) {
                            repository.insertGroup(joinedGroup)
                        }
                        if (!cloudWriteSucceeded) {
                            com.finance.splitup.data.CloudSyncManager.syncGroupToCloud(joinedGroup, repository, getApplication())
                        }
                        if (!wasAlreadyMember) {
                            postSystemNotification(
                                "Member Joined Group!",
                                "$currentUserName has accepted the invite and joined '${group.name}'."
                            )
                        }
                        onJoined()
                    } else {
                        onError("Group not found")
                    }
                } else {
                    onError("Invite link expired or group does not exist")
                }
            } catch (e: Exception) {
                onError(e.localizedMessage ?: "Failed to join group")
            }
        }
    }

    /** When the exchange rates on this phone were fetched, or 0 when unknown. */
    private fun lastRateDate(): Long = try {
        val prefs = com.finance.splitup.data.SyncPrefs.get(getApplication())
        com.finance.splitup.data.SyncPrefs.ratesUpdatedAt(prefs)
    } catch (e: Exception) {
        0L
    }

    fun addGroupExpense(
        groupId: String,
        title: String,
        amount: Double,
        paidBy: String,
        splitAmong: List<String>,
        date: String,
        currency: String = Currencies.EUR,
        splitMode: String = "EQUAL",
        memberSplits: Map<String, Double> = emptyMap(),
        category: String = ExpenseCategories.OTHER,
        receiptImagePath: String? = null,
        lineItems: List<com.finance.splitup.data.ReceiptLineItem> = emptyList(),
        // Settlements confirmed by the payee are applied directly: the payee
        // is the one receiving the money, so the add-approval gate must not
        // turn a confirmed settlement into a new pending request.
        skipApproval: Boolean = false
    ) {
        viewModelScope.launch {
            if (!verifyGroupActiveOrPurge(groupId)) return@launch
            val group = groups.value.find { it.id == groupId } ?: repository?.getGroupById(groupId) ?: return@launch
            val actualPayer = paidBy.ifBlank { "You" }
            val actualTitle = title.ifBlank { "Shared Expense" }
            val normalizedDate = com.finance.splitup.data.DateUtils.normalizeExpenseDate(date)
            if (normalizedDate == null) {
                com.finance.splitup.data.UiMessage.show(
                    com.finance.splitup.data.DateUtils.unreadableDateMessage(date)
                )
                return@launch
            }
            // Freeze the rate of the day, so a later refresh cannot move this row.
            val frozenRate = com.finance.splitup.data.FxRate.freeze(currency, lastRateDate())
            val expense = GroupExpense(
                title = actualTitle,
                amount = amount,
                paidBy = actualPayer,
                date = normalizedDate,
                splitAmong = if (splitAmong.isEmpty()) listOf("You") else splitAmong,
                currency = currency,
                splitMode = splitMode,
                memberSplits = memberSplits,
                category = category,
                receiptImagePath = receiptImagePath,
                lineItems = lineItems,
                fxRateToEur = frozenRate.first,
                fxRateDate = frozenRate.second,
                updatedAt = System.currentTimeMillis()
            )
            com.finance.splitup.data.CategoryDetector.learnCategory(actualTitle, category, getApplication())
            val updatedGroup = group.copy(
                expenses = listOf(expense) + group.expenses,
                updatedAt = System.currentTimeMillis()
            )
            val symbol = Currencies.getSymbol(currency)

            // Approval model parity: edits, deletes and settlements by non-owners
            // require the owner's approval — an ADD that changes everyone's
            // balances must not slip through unapproved. Self-paid adds (the
            // common case) stay friction-free, mirroring isPayerSelf on edits.
            val requiresApproval = !skipApproval && group.requireApproval &&
                    !isGroupOwner(group) && !isPayerSelf(actualPayer, group)
            val ownerEmail = if (requiresApproval) {
                resolveOwnerEmail(group, currentUserName, currentUserEmail)
            } else null

            if (requiresApproval && ownerEmail != null) {
                val ownerName = resolveOwnerName(group, ownerEmail)
                val payload = kotlinx.serialization.json.Json.encodeToString(GroupExpense.serializer(), expense)
                createApprovalRequest(
                    group = group,
                    targetId = expense.id,
                    requestType = "EXPENSE_ADD",
                    ownerName = ownerName,
                    ownerEmail = ownerEmail,
                    payloadJson = payload
                )
                return@launch
            }

            // Finding #27: name the person who added the expense, not the payer.
            val loggedByName = currentUserName
            val payerNote = if (!actualPayer.equals(loggedByName, ignoreCase = true)) " · paid by $actualPayer" else ""
            logActivity(groupId, loggedByName, "EXPENSE_ADDED", "Added '$actualTitle' ($symbol${com.finance.splitup.data.LocaleFormats.fixed2(amount)})$payerNote", referenceId = expense.id)

            val selfName = currentUserName
            val isSelfPayer = actualPayer.equals(selfName, ignoreCase = true) || actualPayer.equals("You", ignoreCase = true)
            if (!isSelfPayer) {
                if (category == ExpenseCategories.SETTLEMENT || actualTitle.contains("Settlement", ignoreCase = true)) {
                    postSystemNotification(
                        "Settlement Payment Recorded",
                        "$actualPayer recorded settlement of $symbol${com.finance.splitup.data.LocaleFormats.fixed2(amount)} in '${group.name}'",
                        CHANNEL_GROUP_ACTIVITY
                    )
                }
                // QA defect #6: no second local post here. The sync merge already
                // posts "New Group Expense Logged" for a new expense paid by the
                // other person, and posting again produced 3 shade entries per event.
            }

            val currentSpending = getSpendingForCategory(category)
            val limit = getBudgetForCategory(category)
            // R3: the budget is in the default currency; convert the group
            // expense before comparing and label the limit in that currency.
            val convertedForBudget = if (category != ExpenseCategories.INCOME) {
                Currencies.convert(amount, currency, defaultCurrency)
            } else amount
            val projected = currentSpending + convertedForBudget
            val budgetSymbol = Currencies.getSymbol(defaultCurrency)
            if (limit > 0 && projected > limit) {
                val msg = appString(
                    R.string.notify_budget_exceeded_body,
                    actualTitle, symbol, com.finance.splitup.data.LocaleFormats.fixed2(amount),
                    category, budgetSymbol, com.finance.splitup.data.LocaleFormats.fixed0(limit),
                    fallback = "Warning: Adding '%1\$s' (%2\$s%3\$s) exceeds your monthly %4\$s budget limit (%5\$s%6\$s)!"
                )
                budgetWarningMessage = msg
                postSystemNotification(
                    appString(R.string.notify_budget_exceeded_title, fallback = "SplitUp Budget Exceeded"),
                    msg,
                    CHANNEL_FINANCIAL_ALERTS
                )
            } else if (limit > 0 && projected >= limit * 0.8) {
                val msg = appString(
                    R.string.notify_budget_alert_body,
                    category, (projected / limit * 100).toInt(), budgetSymbol,
                    com.finance.splitup.data.LocaleFormats.fixed0(limit),
                    fallback = "Alert: %1\$s spending is at %2\$d%% of monthly limit (%3\$s%4\$s)."
                )
                budgetWarningMessage = msg
                postSystemNotification(
                    appString(R.string.notify_budget_alert_title, fallback = "SplitUp Budget Alert"),
                    msg,
                    CHANNEL_FINANCIAL_ALERTS
                )
            }
            if (repository != null) {
                repository.insertGroup(updatedGroup)
                com.finance.splitup.data.CloudSyncManager.syncGroupToCloud(updatedGroup, repository, getApplication())
                val notifTitle = if (category == ExpenseCategories.SETTLEMENT || actualTitle.contains("Settlement", ignoreCase = true)) {
                    "Settlement Payment Recorded"
                } else {
                    "New Group Expense"
                }
                val notifBody = "$actualPayer added '$actualTitle' ($symbol${com.finance.splitup.data.LocaleFormats.fixed2(amount)}) in '${group.name}'"
                com.finance.splitup.data.CloudSyncApprovals.sendGroupActivityNotification(updatedGroup, notifTitle, notifBody)
            } else {
                _groupsFallback.update { current ->
                    current.map { if (it.id == groupId) updatedGroup else it }
                }
            }
        }
    }
    fun deleteGroupExpense(groupId: String, expenseId: String) {
        viewModelScope.launch {
            if (!verifyGroupActiveOrPurge(groupId)) return@launch
            val group = groups.value.find { it.id == groupId } ?: repository?.getGroupById(groupId) ?: return@launch
            val deletedExpense = group.expenses.find { it.id == expenseId } ?: return@launch

            val requiresApproval = group.requireApproval &&
                    !isGroupOwner(group) && !isPayerSelf(deletedExpense.paidBy, group)
            val ownerEmail = if (requiresApproval) {
                resolveOwnerEmail(group, currentUserName, currentUserEmail)
            } else null

            if (requiresApproval && ownerEmail != null) {
                val ownerName = resolveOwnerName(group, ownerEmail)
                createApprovalRequest(
                    group = group,
                    targetId = expenseId,
                    requestType = "EXPENSE_DELETE",
                    ownerName = ownerName,
                    ownerEmail = ownerEmail,
                    payloadJson = expenseId
                )
            } else {
                // Group owner, expense owner, or no addressable approver — apply directly
                val updatedGroup = group.copy(
                    expenses = group.expenses.filter { it.id != expenseId },
                    // Tombstone the deletion so the cloud merge (which keeps
                    // remote-only docs to protect concurrently-added expenses)
                    // knows this one is gone on purpose, not just unseen.
                    deletedExpenseIds = (group.deletedExpenseIds + expenseId).distinct(),
                    updatedAt = System.currentTimeMillis()
                )
                // Keep the whole row in the feed entry, so the delete can be
                // undone exactly (same id, same splits), not just announced.
                val deletedPayload = try {
                    kotlinx.serialization.json.Json.encodeToString(GroupExpense.serializer(), deletedExpense)
                } catch (_: Exception) {
                    ""
                }
                logActivity(
                    groupId = groupId,
                    actorName = currentUserName,
                    actionType = "EXPENSE_DELETED",
                    description = "Deleted expense '${deletedExpense.title}'",
                    referenceId = expenseId,
                    payloadJson = deletedPayload
                )
                // The change is applied without approval — any pending request
                // for this expense is now obsolete.
                withdrawApprovalRequests(group, expenseId)
                com.finance.splitup.data.CloudSyncManager.deleteGroupExpenseFromCloud(groupId, expenseId)
                persistAndSyncGroup(groupId, updatedGroup)
            }
        }
    }

    /** True when the signed-in user is the member who paid for the expense
     *  (resolving paidBy via display name or the group's member emails);
     *  expense owners manage their own expenses without approval. */
    private fun isPayerSelf(paidBy: String, group: Group): Boolean =
        isPayerSelfFor(paidBy, group, currentUserName, currentUserEmail)

    /**
     * True when [paidBy] is the account [selfEmail] / [selfName].
     *
     * An address in the group decides by ADDRESS. Display names are not
     * unique, and one may be shortened on screen ("Sreejith R." for
     * "Sreejith Rajagopalan"), so a name match made a member look like the
     * payer: their edit of the payer's expense applied with no approval.
     * Names are used only when the group stores no addresses at all.
     */
    internal fun isPayerSelfFor(paidBy: String, group: Group, selfName: String, selfEmail: String): Boolean {
        if (paidBy.isBlank()) return false
        // "You" is this phone's word for its own account.
        if (paidBy.trim().equals("You", ignoreCase = true)) return true

        // The add/edit form stores the chosen member ROW's text, so an exact
        // row decides first. Two accounts can share a name (they differ only
        // in one letter's case), and the row pairing in GroupIdentity gives
        // each row its own address.
        val rows = group.members + group.invitedMembers
        val rowIndex = rows.indexOfFirst { it.trim() == paidBy.trim() }
        if (rowIndex >= 0) {
            return com.finance.splitup.data.GroupIdentity.isMe(
                group, rows[rowIndex], selfName, selfEmail, rowIndex
            )
        }

        val myEmail = selfEmail.trim().lowercase()
        // A shortened or renamed payer row on another device: resolve it
        // through the one name→email pair (GroupMemberEmails), never by list
        // position.
        val payerEmail = com.finance.splitup.data.GroupMemberEmails.of(group, paidBy)
        if (payerEmail.isNotBlank() && myEmail.isNotBlank()) {
            return payerEmail.equals(myEmail, ignoreCase = true)
        }
        // The group knows addresses, but this payer row pairs with none (or
        // with more than one). A name is not proof, so ask for approval.
        if (myEmail.isNotBlank() && (group.memberEmails.any { it.contains('@') } || group.ownerEmail.contains('@'))) return false
        return isUserMatch(paidBy, selfName, selfEmail)
    }

    fun updateGroupExpense(groupId: String, expense: GroupExpense) {
        viewModelScope.launch {
            if (!verifyGroupActiveOrPurge(groupId)) return@launch
            val group = groups.value.find { it.id == groupId } ?: repository?.getGroupById(groupId) ?: return@launch
            // Keep the rate the row was entered with. Only a change of currency
            // needs a new one, because the old rate is for another currency.
            val stored = group.expenses.find { it.id == expense.id }
            val frozenRate = if (stored != null &&
                com.finance.splitup.data.FxRate.code(stored.currency) == com.finance.splitup.data.FxRate.code(expense.currency)
            ) {
                stored.fxRateToEur to stored.fxRateDate
            } else {
                com.finance.splitup.data.FxRate.freeze(expense.currency, lastRateDate())
            }
            val expenseDate = com.finance.splitup.data.DateUtils.normalizeExpenseDate(expense.date)
            if (expenseDate == null) {
                com.finance.splitup.data.UiMessage.show(
                    com.finance.splitup.data.DateUtils.unreadableDateMessage(expense.date)
                )
                return@launch
            }
            val normalizedExpense = expense.copy(
                date = expenseDate,
                fxRateToEur = frozenRate.first,
                fxRateDate = frozenRate.second
            )

            val requiresApproval = group.requireApproval &&
                    !isGroupOwner(group) && !isPayerSelf(normalizedExpense.paidBy, group)
            val ownerEmail = if (requiresApproval) {
                resolveOwnerEmail(group, currentUserName, currentUserEmail)
            } else null

            // The requester undid their edit — the submitted expense now equals
            // what is already stored. Withdraw the pending request instead of
            // (re)submitting one for a change that no longer exists.
            val currentExpense = group.expenses.find { it.id == normalizedExpense.id }
            if (currentExpense == normalizedExpense) {
                if (requiresApproval && ownerEmail != null) {
                    withdrawPendingRequests(group, normalizedExpense.id, "EXPENSE_EDIT")
                    postSystemNotification(
                        "Request Withdrawn",
                        "Your edit was reverted — the pending approval request in '${group.name}' was withdrawn.",
                        CHANNEL_GROUP_ACTIVITY
                    )
                    return@launch
                }
            }

            if (requiresApproval && ownerEmail != null) {
                val ownerName = resolveOwnerName(group, ownerEmail)
                val payload = kotlinx.serialization.json.Json.encodeToString(
                    GroupExpense.serializer(),
                    normalizedExpense.copy(updatedAt = System.currentTimeMillis())
                )
                createApprovalRequest(
                    group = group,
                    targetId = normalizedExpense.id,
                    requestType = "EXPENSE_EDIT",
                    ownerName = ownerName,
                    ownerEmail = ownerEmail,
                    payloadJson = payload
                )
            } else {
                // Group owner, expense owner, or no addressable approver — apply directly
                // Stamp the edit time AFTER the revert-detection comparison above
                // so the sync merge knows this version is newer than remote.
                val stampedExpense = normalizedExpense.copy(updatedAt = System.currentTimeMillis())
                val updatedExpenses = group.expenses.map { if (it.id == stampedExpense.id) stampedExpense else it }
                val updatedGroup = group.copy(
                    expenses = updatedExpenses,
                    updatedAt = System.currentTimeMillis()
                )
                // R25: store the OLD row so Undo can restore it, and name the
                // editor (not the payer) as the actor.
                val previousPayload = try {
                    val previous = group.expenses.find { it.id == stampedExpense.id }
                    if (previous != null) kotlinx.serialization.json.Json.encodeToString(GroupExpense.serializer(), previous) else ""
                } catch (_: Exception) { "" }
                logActivity(
                    groupId = groupId,
                    actorName = currentUserName,
                    actionType = "EXPENSE_UPDATED",
                    description = "Updated expense '${stampedExpense.title}'",
                    referenceId = stampedExpense.id,
                    payloadJson = previousPayload
                )
                // The change is applied without approval — any pending request
                // for this expense is now obsolete.
                withdrawApprovalRequests(group, normalizedExpense.id)
                persistAndSyncGroup(groupId, updatedGroup)
            }
        }
    }

    fun updateGroup(groupId: String, name: String, type: String, members: List<String>, emoji: String = "✈️", colorHex: String = "#3B82F6", requireApproval: Boolean = true) {
        viewModelScope.launch {
            if (!verifyGroupActiveOrPurge(groupId)) return@launch
            val group = groups.value.find { it.id == groupId } ?: repository?.getGroupById(groupId) ?: return@launch
            // R18: only the owner may edit the group, and removals go through
            // the same tombstone/account cleanup as removeGroupMember.
            if (!isGroupOwner(group)) {
                com.finance.splitup.data.UiMessage.show("Only the group owner can edit group settings or remove members.")
                return@launch
            }
            val newMembers = members.ifEmpty { group.members }.distinct()

            // Identify removed rows by position so a namesake keeps their row.
            val removedInfo = group.members.mapIndexedNotNull { index, old ->
                if (newMembers.any { it.trim() == old.trim() }) return@mapIndexedNotNull null
                val email = com.finance.splitup.data.GroupIdentity.emailOf(group, old, index)
                val account = group.memberAccounts.firstOrNull { acc ->
                    (email.isNotBlank() && acc.email.equals(email, ignoreCase = true)) ||
                        (email.isBlank() && acc.name.trim() == old.trim())
                }
                Triple(old, email, account)
            }
            val droppedEmails = removedInfo.map { it.second }.filter { it.isNotBlank() }
            val removedUids = removedInfo.mapNotNull { it.third?.uid?.takeIf { u -> u.isNotBlank() } }
            val removedNames = removedInfo.map { it.first }
            val alignedEmails = (
                group.memberEmails.filterNot { stored -> droppedEmails.any { it.equals(stored, ignoreCase = true) } } +
                    newMembers.map { com.finance.splitup.data.GroupMemberEmails.of(group, it) }
                ).filter { it.isNotBlank() }.distinct()
            val newTombstones = removedInfo.flatMap { (old, email, account) ->
                val nameShared = group.members.count { it.trim().equals(old.trim(), ignoreCase = true) } > 1
                listOfNotNull(
                    email.trim().lowercase().takeIf { it.isNotEmpty() },
                    account?.uid?.trim()?.lowercase()?.takeIf { it.isNotEmpty() },
                    old.trim().lowercase().takeIf { !nameShared }
                )
            }
            val updatedAccounts = group.memberAccounts.filterNot { acc ->
                (acc.uid.isNotBlank() && acc.uid in removedUids) ||
                    (acc.email.isNotBlank() && droppedEmails.any { it.equals(acc.email, ignoreCase = true) }) ||
                    (acc.email.isBlank() && acc.name in removedNames && removedUids.isEmpty() &&
                        group.memberAccounts.count { it.name == acc.name } == 1 &&
                        group.members.any { it == acc.name && newMembers.none { n -> n == acc.name } })
            }
            val updatedUids = group.memberUids.filterNot { it in removedUids }
            val updatedGroup = group.copy(
                name = name.ifBlank { group.name },
                type = type,
                emoji = emoji.ifBlank { group.emoji },
                colorHex = colorHex.ifBlank { group.colorHex },
                members = newMembers,
                memberEmails = alignedEmails,
                memberUids = updatedUids,
                memberAccounts = updatedAccounts,
                removedMemberKeys = (group.removedMemberKeys + newTombstones).filter { it.isNotEmpty() }.distinct().takeLast(100),
                requireApproval = requireApproval,
                updatedAt = System.currentTimeMillis()
            )
            removedInfo.forEach { (oldName, email, account) ->
                logActivity(groupId, currentUserName, "MEMBER_REMOVED", "Removed member '$oldName'")
                if (email.isNotBlank()) {
                    com.finance.splitup.data.CloudSyncApprovals.sendGroupActivityNotification(
                        group, "Removed from '${group.name}'",
                        "${currentUserName} removed you from '${group.name}'.",
                        targetEmail = email,
                        targetName = oldName
                    )
                }
                val removedUid = account?.uid.orEmpty()
                if (removedUid.isNotBlank()) {
                    try {
                        com.google.firebase.firestore.FirebaseFirestore.getInstance()
                            .collection("users").document(removedUid).collection("groups").document(groupId).delete()
                    } catch (_: Exception) {}
                }
            }
            persistAndSyncGroup(groupId, updatedGroup)
        }
    }

    fun getUserNetBalance(group: Group, targetCurrency: String = group.expenses.firstOrNull()?.currency ?: defaultCurrency): Double {
        // Email resolves "self" even when the group's stored display name is
        // stale (profile renamed after joining, or a name created on another
        // device) — omitting it made group cards show 0.0 / "Settled up".
        return calculateGroupMetricsUseCase.calculateUserNetBalance(group, currentUserName, targetCurrency, currentUserEmail)
    }

    fun calculateNetBalances(
        group: Group,
        targetCurrency: String = group.expenses.firstOrNull()?.currency ?: defaultCurrency
    ): Map<String, Double> {
        return calculateGroupSettlementsUseCase.calculateNetBalances(group, targetCurrency, currentUserName, currentUserEmail)
    }

    fun calculateSettlements(
        group: Group,
        targetCurrency: String = group.expenses.firstOrNull()?.currency ?: defaultCurrency
    ): List<Settlement> {
        return calculateGroupSettlementsUseCase.calculateSettlements(group, targetCurrency, currentUserName, currentUserEmail)
    }

    /**
     * The backup file. With [password] the JSON is encrypted, so a shared file
     * holds no readable name, address or amount. Without one the file is plain
     * JSON, and the screen says so before it exports.
     */
    fun exportBackupJson(password: String? = null): String {
        val payload = BackupPayload(
            expenses = expenses.value,
            budgets = budgets.value,
            groups = groups.value,
            incomes = incomes.value,
            recurringExpenses = recurringExpenses.value,
            investments = investments.value
        )
        val json = Json.encodeToString(payload)
        return if (password.isNullOrEmpty()) json else com.finance.splitup.data.BackupCrypto.encrypt(json, password)
    }

    /**
     * Gap #17/#18/#19: reports the real result, never overwrites a newer local
     * row, never restores a group this phone deleted, and carries investments.
     */
    fun importBackupJson(
        jsonStr: String,
        password: String? = null,
        onResult: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        // A protected file must be opened before it is read as JSON.
        val plain = if (com.finance.splitup.data.BackupCrypto.isEncrypted(jsonStr)) {
            if (password.isNullOrEmpty()) {
                onResult(false, "This backup is protected by a password. Enter the password to restore it.")
                return
            }
            try {
                com.finance.splitup.data.BackupCrypto.decrypt(jsonStr, password)
            } catch (e: com.finance.splitup.data.BackupCrypto.WrongPasswordException) {
                onResult(false, "That password is not correct for this backup file.")
                return
            } catch (e: Exception) {
                onResult(false, "That password-protected backup could not be opened.")
                return
            }
        } else {
            jsonStr
        }
        val payload = try {
            Json.decodeFromString<BackupPayload>(plain)
        } catch (e: Exception) {
            onResult(false, "That file is not a SplitUp backup.")
            return
        }
        viewModelScope.launch {
            try {
                var restored = 0
                var skippedNewer = 0
                var skippedDeleted = 0
                // The cloud timestamps and deletion marks decide what may be
                // written. A failed read leaves the restore local-only. Nothing
                // restored here is marked dirty, so it can never push over a
                // newer cloud row; the next pull still wins on updatedAt.
                val snapshot: com.finance.splitup.data.RestoreCloudSnapshot? = try {
                    restoreCloudSnapshot?.invoke(payload.groups.map { it.id })
                } catch (e: Exception) {
                    com.finance.splitup.data.AppLog.w("FinanceViewModel", "Restore could not read the cloud copies", e)
                    null
                }
                fun allow(decision: com.finance.splitup.data.RestoreDecision): Boolean = when (decision) {
                    com.finance.splitup.data.RestoreDecision.RESTORE -> {
                        restored++
                        true
                    }
                    com.finance.splitup.data.RestoreDecision.SKIP_DELETED -> {
                        skippedDeleted++
                        false
                    }
                    else -> {
                        skippedNewer++
                        false
                    }
                }
                if (repository != null) {
                    for (exp in payload.expenses) {
                        val decision = com.finance.splitup.data.BackupRestorePolicy.decide(
                            key = com.finance.splitup.data.RestoreKeys.expense(exp.id),
                            backupUpdatedAt = exp.updatedAt,
                            localUpdatedAt = repository.getExpenseById(exp.id)?.updatedAt,
                            snapshot = snapshot
                        )
                        if (!allow(decision)) continue
                        // Clean insert: keeps the file timestamp, never pushes.
                        repository.insertExpenseClean(exp)
                    }
                    for ((cat, limit) in payload.budgets.entries) {
                        // A budget carries no timestamp in the file, so an
                        // existing local limit is left alone instead of guessed.
                        if (budgets.value.containsKey(cat)) {
                            skippedNewer++
                            continue
                        }
                        repository.upsertBudgetClean(cat, limit)
                        restored++
                    }
                    for (grp in payload.groups) {
                        val locallyDeleted = try {
                            com.finance.splitup.data.CloudSyncManager
                                .isGroupLocallyTombstoned(getApplication(), grp.id)
                        } catch (e: Exception) {
                            // A prefs read failure must not abort the whole restore.
                            com.finance.splitup.data.AppLog.w("FinanceViewModel", "Local tombstone check failed", e)
                            false
                        }
                        if (locallyDeleted) {
                            skippedDeleted++
                            continue
                        }
                        val existing = repository.getGroupById(grp.id)
                        val decision = com.finance.splitup.data.BackupRestorePolicy.decide(
                            key = com.finance.splitup.data.RestoreKeys.group(grp.id),
                            backupUpdatedAt = grp.updatedAt,
                            localUpdatedAt = existing?.updatedAt,
                            snapshot = snapshot
                        )
                        if (!allow(decision)) continue
                        // R13: merge by id; keep local-only and newer rows.
                        val mergedExpenses = com.finance.splitup.data.BackupRestorePolicy.mergeGroupExpenses(
                            groupId = grp.id,
                            backupExpenses = grp.expenses,
                            localExpenses = existing?.expenses.orEmpty(),
                            snapshot = snapshot
                        )
                        repository.insertGroupClean(grp.copy(expenses = mergedExpenses))
                    }
                    for (inc in payload.incomes) {
                        val decision = com.finance.splitup.data.BackupRestorePolicy.decide(
                            key = com.finance.splitup.data.RestoreKeys.income(inc.id),
                            backupUpdatedAt = inc.updatedAt,
                            localUpdatedAt = repository.getIncomeById(inc.id)?.updatedAt,
                            snapshot = snapshot
                        )
                        if (!allow(decision)) continue
                        repository.insertIncomeClean(inc)
                    }
                    for (rec in payload.recurringExpenses) {
                        val decision = com.finance.splitup.data.BackupRestorePolicy.decide(
                            key = com.finance.splitup.data.RestoreKeys.recurring(rec.id),
                            backupUpdatedAt = rec.updatedAt,
                            localUpdatedAt = repository.getRecurringExpenseById(rec.id)?.updatedAt,
                            snapshot = snapshot
                        )
                        if (!allow(decision)) continue
                        repository.upsertRecurringExpenseClean(rec)
                    }
                    for (inv in payload.investments) {
                        val decision = com.finance.splitup.data.BackupRestorePolicy.decide(
                            key = com.finance.splitup.data.RestoreKeys.investment(inv.id),
                            backupUpdatedAt = inv.updatedAt,
                            localUpdatedAt = repository.getInvestmentById(inv.id)?.updatedAt,
                            snapshot = snapshot
                        )
                        if (!allow(decision)) continue
                        repository.insertInvestmentClean(inv)
                    }
                } else {
                    _expensesFallback.value = mergeById(_expensesFallback.value, payload.expenses, { it.id }, { it.updatedAt })
                    _budgetsFallback.value = _budgetsFallback.value + payload.budgets
                    _groupsFallback.value = mergeById(_groupsFallback.value, payload.groups, { it.id }, { it.updatedAt })
                    _incomesFallback.value = mergeById(_incomesFallback.value, payload.incomes, { it.id }, { it.updatedAt })
                    _recurringExpensesFallback.value = mergeById(
                        _recurringExpensesFallback.value, payload.recurringExpenses,
                        { it.id }, { it.updatedAt }
                    )
                    _investmentsFallback.value = mergeById(
                        _investmentsFallback.value, payload.investments, { it.id }, { it.updatedAt }
                    )
                    restored = payload.expenses.size + payload.groups.size + payload.incomes.size +
                        payload.investments.size + payload.recurringExpenses.size + payload.budgets.size
                }
                val message = buildString {
                    append("Restored $restored item(s)")
                    if (skippedNewer > 0) append(" · skipped $skippedNewer newer copies")
                    if (skippedDeleted > 0) append(" · skipped $skippedDeleted deleted items")
                }
                com.finance.splitup.data.AppLog.i("FinanceViewModel", "Backup import: $message")
                onResult(true, message)
            } catch (e: Exception) {
                com.finance.splitup.data.AppLog.e("FinanceViewModel", "Backup import failed", e)
                onResult(false, "Restore failed: ${e.localizedMessage ?: "unknown error"}")
            }
        }
    }

    private fun <T> mergeById(
        local: List<T>,
        incoming: List<T>,
        id: (T) -> String,
        updatedAt: (T) -> Long
    ): List<T> {
        val byId = local.associateBy(id).toMutableMap()
        for (row in incoming) {
            val current = byId[id(row)]
            if (current == null || updatedAt(row) >= updatedAt(current)) byId[id(row)] = row
        }
        return byId.values.toList()
    }


    /** Gap #7: a lost phone can be cut off from the account. */
    fun signOutOtherDevices(onDone: (Boolean) -> Unit) {
        val user = try { com.google.firebase.auth.FirebaseAuth.getInstance().currentUser } catch (_: Exception) { null }
        if (user == null) { onDone(false); return }
        viewModelScope.launch {
            try {
                val now = System.currentTimeMillis()
                com.google.firebase.firestore.FirebaseFirestore.getInstance()
                    .collection("users").document(user.uid)
                    .set(mapOf("signOutAllAt" to now), com.google.firebase.firestore.SetOptions.merge())
                    .await()
                // Mark this phone as up to date so it does not sign itself out.
                com.finance.splitup.data.EncryptedPrefs
                    .getPreferences(getApplication(), com.finance.splitup.data.SyncPrefs.FILE)
                    .edit().putLong("sign_out_epoch", now).apply()
                onDone(true)
            } catch (e: Exception) {
                com.finance.splitup.data.AppLog.e("FinanceViewModel", "Sign out other devices failed", e)
                onDone(false)
            }
        }
    }

    @Volatile
    private var remoteSignOutChecked = false

    @Volatile
    private var remoteSignOutCheckInFlight = false

    /** Signs this phone out when the account marker is newer than this device. */
    fun checkRemoteSignOutOnce() {
        if (remoteSignOutChecked) return
        remoteSignOutChecked = true
        runRemoteSignOutCheck()
    }

    /**
     * M5: re-checks the remote sign-out marker on resume and periodically, so
     * "Sign out other devices" reaches an already-open phone instead of only
     * when the account first became authenticated.
     */
    fun checkRemoteSignOutNow() {
        remoteSignOutChecked = true
        runRemoteSignOutCheck()
    }

    private fun runRemoteSignOutCheck() {
        if (remoteSignOutCheckInFlight) return
        val user = try { com.google.firebase.auth.FirebaseAuth.getInstance().currentUser } catch (_: Exception) { null } ?: return
        remoteSignOutCheckInFlight = true
        viewModelScope.launch {
            try {
                val prefs = com.finance.splitup.data.EncryptedPrefs
                    .getPreferences(getApplication(), com.finance.splitup.data.SyncPrefs.FILE)
                val localEpoch = prefs.getLong("sign_out_epoch", 0L)
                val snap = com.google.firebase.firestore.FirebaseFirestore.getInstance()
                    .collection("users").document(user.uid).get().await()
                val remote = snap.getLong("signOutAllAt") ?: 0L
                if (remote > localEpoch) {
                    prefs.edit().putLong("sign_out_epoch", remote).apply()
                    try { com.google.firebase.auth.FirebaseAuth.getInstance().signOut() } catch (_: Exception) {}
                    // R21: wipe local data and move AuthViewModel to Unauthenticated.
                    try { com.finance.splitup.data.LocalDataWipe.wipe(getApplication()) } catch (_: Exception) {}
                    clearLocalDataOnSignOut()
                    com.finance.splitup.viewmodel.AuthViewModel.notifyRemoteSignOut()
                }
            } catch (e: Exception) {
                com.finance.splitup.data.AppLog.w("FinanceViewModel", "Remote sign-out check skipped", e)
            } finally {
                remoteSignOutCheckInFlight = false
            }
        }
    }

    fun isGroupOwner(group: Group): Boolean {
        // Gap #12/#13: account-based ownership, never a bare display-name match
        // and never true for an empty creator.
        return com.finance.splitup.data.GroupOwnership.isOwner(
            group = group,
            uid = currentUid,
            email = currentUserEmail,
            displayName = currentUserName
        )
    }

    /** Resolve the group OWNER's real, queryable email. Returns null when no email
     *  can be found — callers skip approval and apply the change directly, because
     *  a request addressed to a display name could never be delivered or approved. */
    fun resolveOwnerEmail(group: Group, selfName: String, selfEmail: String): String? {
        fun normalize(e: String?) = e?.trim()?.lowercase()
        // An approval request can only be delivered to a REAL email address
        // (firestore rules reject blank and the push routes by email). A
        // non-addressable owner must fall back to direct apply, mirroring
        // the settlement flow's fallback — never silently queue an
        // undeliverable request.
        fun addressable(e: String?) = !e.isNullOrBlank() && e.contains('@')
        val owner = group.createdBy.trim()
        // 1. The email paired BY NAME with the owner's member row. Never by list
        // position: members and memberEmails differ in length and order.
        normalize(com.finance.splitup.data.GroupMemberEmails.of(group, owner))
            ?.takeIf { addressable(it) }?.let { return it }
        // 2. createdBy may itself be an email address.
        if (owner.contains('@')) return normalize(owner)
        // 3. The owner email stored on the group document.
        normalize(group.ownerEmail)?.takeIf { addressable(it) }?.let { return it }
        // Never fall back to another member's address: that guess sent the
        // request to someone who could not approve it, so the real owner got
        // nothing to act on while a stray notification appeared elsewhere.
        // No address means no request — the caller applies the change directly.
        return null
    }

    /** The display name paired with [ownerEmail] in [group], used to label an
     *  approval request. Never another member's name: a wrong name made the
     *  request look like it belonged to somebody else. */
    fun resolveOwnerName(group: Group, ownerEmail: String?): String {
        val email = ownerEmail?.trim()?.lowercase().orEmpty()
        if (email.isBlank()) return ""
        val paired = group.allMembers.firstOrNull {
            com.finance.splitup.data.GroupMemberEmails.of(group, it).equals(email, ignoreCase = true)
        }
        if (!paired.isNullOrBlank()) return paired
        val created = group.createdBy.trim()
        if (created.isNotBlank() && !created.contains('@') && !com.finance.splitup.data.looksLikeUserId(created)) return created
        return email.substringBefore('@')
    }

    fun undoActivityLog(log: com.finance.splitup.data.db.ActivityLogEntity) {
        viewModelScope.launch {
            try {
                when (log.actionType) {
                    "PERSONAL_EXPENSE_ADDED" -> {
                        deleteExpense(log.referenceId)
                    }
                    "PERSONAL_EXPENSE_DELETED" -> {
                        if (log.payloadJson.isNotBlank()) {
                            val exp = kotlinx.serialization.json.Json.decodeFromString(Expense.serializer(), log.payloadJson)
                            addExpense(
                                title = exp.title,
                                amount = exp.amount,
                                category = exp.category,
                                date = exp.date,
                                description = exp.description,
                                paidBy = exp.paidBy,
                                currency = exp.currency,
                                paymentMethod = exp.paymentMethod,
                                receiptImagePath = exp.receiptImagePath,
                                lineItems = exp.lineItems
                            )
                        }
                    }
                    "PERSONAL_INCOME_DELETED" -> {
                        if (log.payloadJson.isNotBlank()) {
                            val inc = kotlinx.serialization.json.Json.decodeFromString(com.finance.splitup.data.db.IncomeEntity.serializer(), log.payloadJson)
                            addIncome(inc.title, inc.amount, inc.source, inc.currency, inc.date)
                        }
                    }
                    "GROUP_EXPENSE_DELETED", "EXPENSE_DELETED" -> {
                        // Restore the SAME row (same id) and drop the
                        // tombstone. A fresh id left the tombstone in place,
                        // so the cloud merge kept the expense dead.
                        if (log.payloadJson.isNotBlank() && log.groupId.isNotBlank()) {
                            val deletedExp = kotlinx.serialization.json.Json.decodeFromString(GroupExpense.serializer(), log.payloadJson)
                            restoreGroupExpense(log.groupId, deletedExp)
                        }
                    }
                    "GROUP_EXPENSE_UPDATED", "EXPENSE_UPDATED" -> {
                        if (log.payloadJson.isNotBlank() && log.groupId.isNotBlank()) {
                            val oldExp = kotlinx.serialization.json.Json.decodeFromString(GroupExpense.serializer(), log.payloadJson)
                            val group = groups.value.find { it.id == log.groupId }
                            if (group != null) {
                                // R25: a restored row is a NEW version, and the group
                                // timestamp must move so the cloud merge accepts it.
                                val restored = oldExp.copy(updatedAt = System.currentTimeMillis())
                                val restoredExpenses = group.expenses.map { if (it.id == oldExp.id) restored else it }
                                val updatedGroup = group.copy(
                                    expenses = restoredExpenses,
                                    updatedAt = System.currentTimeMillis()
                                )
                                if (repository != null) {
                                    repository.insertGroup(updatedGroup)
                                    com.finance.splitup.data.CloudSyncManager.syncGroupToCloud(updatedGroup, repository, getApplication())
                                } else {
                                    _groupsFallback.update { current ->
                                        current.map { if (it.id == log.groupId) updatedGroup else it }
                                    }
                                }
                            }
                        }
                    }
                }
                if (repository != null) {
                    repository.markActivityLogUndone(log.id)
                } else {
                    _activityLogsFallback.update { logs ->
                        logs.map { if (it.id == log.id) it.copy(isUndone = true) else it }
                    }
                }
            } catch (e: Exception) {
                com.finance.splitup.data.AppLog.w("FinanceViewModel", "Activity-log undo failed", e)
            }
        }
    }

    /** Puts a deleted group expense back with all its fields. It gets a NEW
     *  id on purpose: every push unions this device's deletion tombstones
     *  with the shared document's, so the old id stays dead in the cloud and
     *  a row reusing it was erased on the next sync. */
    fun restoreGroupExpense(groupId: String, expense: GroupExpense) {
        viewModelScope.launch {
            val group = groups.value.find { it.id == groupId }
                ?: repository?.getGroupById(groupId)
                ?: return@launch
            val restored = expense.copy(
                id = java.util.UUID.randomUUID().toString(),
                updatedAt = System.currentTimeMillis()
            )
            val updatedGroup = group.copy(
                expenses = listOf(restored) + group.expenses,
                updatedAt = System.currentTimeMillis()
            )
            persistAndSyncGroup(groupId, updatedGroup)
            logActivity(
                groupId = groupId,
                actorName = "You",
                actionType = "EXPENSE_ADDED",
                description = "Restored expense '${restored.title}'",
                referenceId = restored.id
            )
            com.finance.splitup.data.UiMessage.show("'${restored.title}' is back in the group.")
        }
    }

    companion object {
        // Large-amount alert thresholds (EUR-equivalent), centralized so the
        // income/expense/investment notification policies stay consistent.
        const val INCOME_ALERT_EUR_THRESHOLD = 200.0
        const val EXPENSE_ALERT_EUR_THRESHOLD = 200.0
        const val INVESTMENT_ALERT_EUR_THRESHOLD = 500.0

        const val CHANNEL_GROUP_ACTIVITY = "splitup_group_activity"
        const val CHANNEL_FINANCIAL_ALERTS = "splitup_financial_alerts"
        const val CHANNEL_RECURRING_BILLS = "splitup_recurring_bills"
        const val CHANNEL_PAYMENT_DETECTION = "splitup_payment_detection"
        const val CHANNEL_EXPORTS_INSIGHTS = "splitup_exports_insights"
        const val CHANNEL_SECURITY_ALERTS = "splitup_security_alerts"
    }

    @android.annotation.SuppressLint("MissingPermission")
    /**
     * Resolves a user-facing string in the device language. JVM unit tests
     * have no Android resources, so they get the English [fallback] template
     * (formatted the same way) instead of an empty message.
     */
    internal fun appString(@StringRes resId: Int, vararg args: Any, fallback: String = ""): String {
        val raw: String? = try {
            getApplication<Application>().getString(resId)
        } catch (_: Exception) {
            null
        }
        val template = raw ?: fallback
        if (template.isEmpty()) return ""
        return try {
            if (args.isEmpty()) template
            else String.format(java.util.Locale.getDefault(), template, *args)
        } catch (_: Exception) {
            template
        }
    }

    fun postSystemNotification(
        title: String,
        message: String,
        channelId: String = CHANNEL_FINANCIAL_ALERTS,
        targetScreen: String? = null,
        groupId: String? = null,
        category: String? = null,
        pendingIntent: android.app.PendingIntent? = null,
        requestId: String? = null
    ) {
        val app = getApplication<Application>()
        if (app is DummyApplication) return
        com.finance.splitup.data.NotificationHelper.post(
            context = app,
            title = title,
            message = message,
            channelId = channelId,
            targetScreen = targetScreen,
            groupId = groupId,
            category = category,
            pendingIntent = pendingIntent,
            requestId = requestId
        )
    }

    override fun onCleared() {
        realtimeGroupListenerRegistration?.remove()
        realtimeGroupListenerRegistration = null
        realtimeEmailGroupListenerRegistration?.remove()
        realtimeEmailGroupListenerRegistration = null
    }
}

/**
 * QA defect #2: a display-name change may rewrite `createdBy` only for a group
 * that holds no other account - every stored member email is mine. A shared
 * group's creator can be the other person, especially when both accounts share
 * a display name.
 */
internal fun shouldRenameGroupCreator(
    createdBy: String,
    oldName: String,
    memberEmails: List<String>,
    myEmail: String?
): Boolean {
    if (createdBy.isBlank() || oldName.isBlank()) return false
    if (!createdBy.equals(oldName, ignoreCase = true)) return false
    val me = myEmail?.lowercase()?.trim().orEmpty()
    if (me.isBlank()) return false
    val emails = memberEmails.map { it.lowercase().trim() }.filter { it.isNotBlank() }.distinct()
    return emails.isNotEmpty() && emails.all { it == me }
}

@Serializable
data class BackupPayload(
    val expenses: List<Expense> = emptyList(),
    val budgets: Map<String, Double> = emptyMap(),
    val groups: List<Group> = emptyList(),
    val incomes: List<com.finance.splitup.data.db.IncomeEntity> = emptyList(),
    val recurringExpenses: List<com.finance.splitup.data.db.RecurringExpenseEntity> = emptyList(),
    val investments: List<com.finance.splitup.data.db.InvestmentEntity> = emptyList()
)
