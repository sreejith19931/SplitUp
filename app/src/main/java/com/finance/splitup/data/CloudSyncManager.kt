package com.finance.splitup.data

import android.content.Context
import android.util.Log
import com.finance.splitup.data.db.IncomeEntity
import com.finance.splitup.data.db.InvestmentEntity
import com.finance.splitup.data.repository.FinanceRepository
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class SyncStatus {
    IDLE, SYNCING, SYNCED, ERROR
}

object CloudSyncManager {
    private const val TAG = "CloudSyncManager"
    private const val SYNC_TIMEOUT_MS = 15_000L

    /** Resolved (approved/rejected/failed) approval-request rows are dropped
     *  from the local DB one day after their decision so the table cannot
     *  grow without bound. */
    private const val HOUSEKEEPING_KEEP_MS = 24L * 60 * 60 * 1000
    private const val ACTIVITY_LOG_CATCHUP_LIMIT = 100L
    private const val PREFS_NAME = "splitup_sync_prefs"
    private const val KEY_LAST_SYNCED_AT = "last_synced_at"

    init {
        try {
            val db = FirebaseFirestore.getInstance()
            db.firestoreSettings = com.google.firebase.firestore.firestoreSettings {
                setLocalCacheSettings(com.google.firebase.firestore.PersistentCacheSettings.newBuilder().build())
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize Firestore cache settings", e)
        }
    }

    private val _syncStatus = MutableStateFlow(SyncStatus.SYNCED)
    val syncStatus: StateFlow<SyncStatus> = _syncStatus.asStateFlow()

    private val _lastSyncTimestamp = MutableStateFlow("Just Now")
    val lastSyncTimestamp: StateFlow<String> = _lastSyncTimestamp.asStateFlow()

    private val firestore: FirebaseFirestore?
        get() = try { FirebaseFirestore.getInstance() } catch (e: Exception) { Log.e(TAG, "Failed to get Firestore instance", e); null }

    private val auth: FirebaseAuth?
        get() = try { FirebaseAuth.getInstance() } catch (e: Exception) { Log.e(TAG, "Failed to get FirebaseAuth instance", e); null }

    private suspend fun getDeletedGroupIds(db: FirebaseFirestore): Set<String> {
        return try {
            val snapshot = db.collection("deleted_groups").get().await()
            snapshot.documents.map { it.id }.toSet()
        } catch (e: Exception) {
            emptySet()
        }
    }

    /**
     * Writes/updates this user's public lookup document used for contact
     * matching and member-uid resolution. Keeps a small, bounded surface
     * (name/email/payment handles) instead of every client scanning the whole
     * `users` collection, which also contains private sync metadata.
     */
    suspend fun updateUserLookup(name: String?, email: String?, handles: Map<String, String> = emptyMap()) {
        val e = email?.trim()?.lowercase() ?: return
        if (e.isBlank() || !e.contains("@")) return
        val db = firestore ?: return
        try {
            val doc = mutableMapOf<String, Any>(
                "uid" to (auth?.currentUser?.uid ?: ""),
                "email" to e,
                "updatedAt" to System.currentTimeMillis()
            )
            if (!name.isNullOrBlank()) doc["name"] = name
            handles.forEach { (k, v) -> if (v.isNotBlank()) doc[k] = v }
            db.collection("user_lookup").document(e)
                .set(doc, com.google.firebase.firestore.SetOptions.merge())
                .await()
        } catch (e2: Exception) {
            Log.w(TAG, "Failed to update user_lookup for $e", e2)
        }
    }

    /** Resolves a member email to their uid via the lookup collection (single-doc get). */
    suspend fun resolveUidByEmail(db: FirebaseFirestore, email: String): String? {
        return try {
            db.collection("user_lookup").document(email.trim().lowercase()).get().await()
                .getString("uid")?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Builds a memberEmails array positionally aligned with [orderedNames]
     * (members ++ pendingMembers). The arrays have historically been appended
     * in invite order while members kept join order, so positional
     * name→email lookups resolved the WRONG member's email — on Saturday Plan
     * the owner's row carried another member's address, which made the balance
     * calculator treat that member as the signed-in user and collapse their
     * entire balance into self.
     *
     * Alignment is validated against the signed-in user's own row: when the
     * array is the right length AND self's slot holds self's email, it is kept
     * as-is. Otherwise it is rebuilt from the users directory (display name →
     * email); names the directory does not know yet keep their old positional
     * value when the old array length matches, else blank.
     */
    suspend fun buildAlignedMemberEmails(
        db: FirebaseFirestore,
        orderedNames: List<String>,
        oldEmails: List<String>,
        selfName: String,
        selfEmail: String?
    ): List<String> {
        val oldAligned = oldEmails.map { it.lowercase().trim() }
        val selfIdx = orderedNames.indexOfFirst { it.equals(selfName, ignoreCase = true) || it.equals("You", ignoreCase = true) }
        val positionalUsable = oldAligned.size == orderedNames.size &&
                (selfIdx < 0 || selfEmail.isNullOrBlank() ||
                        oldAligned.getOrNull(selfIdx) == selfEmail.lowercase().trim())
        if (positionalUsable) return oldAligned

        val nameToEmail = mutableMapOf<String, String>()
        try {
            val usersSnapshot = db.collection("users").get().await()
            for (doc in usersSnapshot.documents) {
                val nm = doc.getString("name")?.trim()?.lowercase() ?: continue
                val em = doc.getString("email")?.lowercase()?.trim() ?: continue
                if (em.isNotBlank() && !nameToEmail.containsKey(nm)) nameToEmail[nm] = em
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to load users directory for member email alignment", e)
        }
        val selfEmailLower = selfEmail?.lowercase()?.trim()
        return orderedNames.mapIndexed { idx, name ->
            when {
                selfEmailLower != null && (name.equals(selfName, ignoreCase = true) || name.equals("You", ignoreCase = true)) -> selfEmailLower
                else -> nameToEmail[name.trim().lowercase()]
                        ?: oldAligned.getOrNull(idx)?.takeIf { oldAligned.size == orderedNames.size }
                        ?: ""
            }
        }
    }

    suspend fun uploadReceiptImageToStorage(context: Context, localPath: String, storagePath: String): String? {
        return try {
            val fileUri = if (localPath.startsWith("content://") || localPath.startsWith("file://")) {
                android.net.Uri.parse(localPath)
            } else {
                android.net.Uri.fromFile(java.io.File(localPath))
            }
            val storageRef = FirebaseStorage.getInstance().reference.child(storagePath)
            storageRef.putFile(fileUri).await()
            val downloadUrl = storageRef.downloadUrl.await()
            downloadUrl.toString()
        } catch (e: Exception) {
            Log.e(TAG, "Failed uploadReceiptImageToStorage: $storagePath", e)
            null
        }
    }

    suspend fun fetchGroupExpensesFromSubcollection(db: FirebaseFirestore, grp: Group): Group {
        return try {
            val subcollDocs = db.collection("groups").document(grp.id).collection("expenses").get().await()
            if (!subcollDocs.isEmpty) {
                val groupExpenses = subcollDocs.documents.mapNotNull { doc ->
                    doc.toObject(GroupExpense::class.java)
                }
                grp.copy(expenses = groupExpenses)
            } else {
                grp
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to fetch group expenses subcollection for ${grp.id}", e)
            grp
        }
    }

    suspend fun comparePhoneAndCloudGroups(repository: FinanceRepository) {
        val user = auth?.currentUser ?: return
        val db = firestore ?: return
        try {
            val uid = user.uid
            val email = user.email?.lowercase()
            val localGroups = repository.getAllGroups().firstOrNull() ?: emptyList()
            val localGroupMap = localGroups.associateBy { it.id }
            // Groups still marked dirty were never (or not yet) successfully
            // pushed. The whereArrayContains queries can momentarily lag a just-
            // committed batch, so deleting a dirty group here would destroy data
            // that only exists locally — keep it and let the next push upload it.
            val dirtyIds = repository.getDirtyGroups().map { it.id }.toSet()

            val userCloudSnapshot = db.collection("users").document(uid).collection("groups").get().await()
            val userCloudIds = userCloudSnapshot.documents.map { it.id }.toSet()

            val sharedSnapshot = db.collection("groups").whereArrayContains("memberUids", uid).get().await()
            val sharedCloudIds = sharedSnapshot.documents.map { it.id }.toSet()

            val emailCloudIds = if (!email.isNullOrBlank()) {
                try {
                    db.collection("groups").whereArrayContains("memberEmails", email).get().await().documents.map { it.id }.toSet()
                } catch (_: Exception) {
                    emptySet()
                }
            } else {
                emptySet()
            }

            val allCloudIds = (userCloudIds + sharedCloudIds + emailCloudIds).toSet()
            val deletedGroupIds = getDeletedGroupIds(db)

            Log.d(TAG, "=== CLOUD VS PHONE GROUPS COMPARISON ===")
            Log.d(TAG, "Local phone group IDs: ${localGroupMap.keys}")
            Log.d(TAG, "User cloud group IDs: $userCloudIds")
            Log.d(TAG, "Shared cloud group IDs: $sharedCloudIds")
            Log.d(TAG, "Email-matched cloud group IDs: $emailCloudIds")
            Log.d(TAG, "Deleted tombstones: $deletedGroupIds")

            for ((id, group) in localGroupMap) {
                val isInCloud = allCloudIds.contains(id)
                val isTombstoned = deletedGroupIds.contains(id)
                val isStillDirty = dirtyIds.contains(id)
                if (isTombstoned || (!isInCloud && !group.name.isBlank() && !isStillDirty)) {
                    Log.w(TAG, "Mismatch / Tombstoned group found on phone: ID=$id, Name=${group.name}")
                    repository.deleteGroup(id)
                } else {
                    Log.d(TAG, "Group verified matching: ID=$id, Name=${group.name}")
                }
            }
            Log.d(TAG, "=== END COMPARISON ===")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to compare phone and cloud groups", e)
        }
    }

    suspend fun pushAllLocalDataToCloud(repository: FinanceRepository) {
        val user = auth?.currentUser ?: return
        val db = firestore ?: return
        try {
            val uid = user.uid
            val batch = db.batch()
            val deletedGroupIds = getDeletedGroupIds(db)

            // Push dirty expenses
            val dirtyExpenses = repository.getDirtyExpenses()
            val expenseIds = dirtyExpenses.map { it.id }
            for (exp in dirtyExpenses) {
                val ref = db.collection("users").document(uid).collection("expenses").document(exp.id)
                batch.set(ref, exp)
            }

            // Push dirty incomes
            val dirtyIncomes = repository.getDirtyIncomes()
            val incomeIds = dirtyIncomes.map { it.id }
            for (inc in dirtyIncomes) {
                val ref = db.collection("users").document(uid).collection("incomes").document(inc.id)
                batch.set(ref, inc)
            }

            // Push dirty investments
            val dirtyInvestments = repository.getDirtyInvestments()
            val investmentIds = dirtyInvestments.map { it.id }
            for (inv in dirtyInvestments) {
                val ref = db.collection("users").document(uid).collection("investments").document(inv.id)
                batch.set(ref, inv)
            }

            // Push dirty groups (filtering out any groups that were deleted)
            val dirtyGroups = repository.getDirtyGroups().filter { !deletedGroupIds.contains(it.id) }
            repository.getDirtyGroups().filter { deletedGroupIds.contains(it.id) }.forEach {
                repository.deleteGroup(it.id)
            }
            val groupIds = dirtyGroups.map { it.id }
            for (grp in dirtyGroups) {
                val userName = user.displayName?.ifBlank { null } ?: user.email?.substringBefore("@") ?: "You"
                val uids = (if (grp.memberUids.contains(user.uid)) grp.memberUids else grp.memberUids + user.uid).toMutableSet()
                val updatedMembers = grp.members.map { if (it == "You") userName else it }.distinct()
                // memberEmails must stay positionally aligned with members ++
                // pendingMembers — the push used to append emails in invite
                // order, which made positional name→email lookups resolve the
                // WRONG member (balances collapsed into the owner).
                val emails = buildAlignedMemberEmails(db, updatedMembers + grp.pendingMembers, grp.memberEmails, userName, user.email)

                if (emails.isNotEmpty()) {
                    try {
                        // Resolve member uids via the lookup collection (one doc-get per
                        // email) instead of scanning the entire users collection.
                        var allResolved = true
                        for (email in emails) {
                            val uidResolved = resolveUidByEmail(db, email)
                            if (uidResolved != null) {
                                uids.add(uidResolved)
                            } else {
                                allResolved = false
                            }
                        }
                        if (!allResolved) {
                            // Fallback for members who haven't written a lookup doc yet.
                            val usersSnapshot = db.collection("users").get().await()
                            for (doc in usersSnapshot.documents) {
                                val userEmail = doc.getString("email")?.lowercase()
                                if (userEmail != null && emails.contains(userEmail)) {
                                    uids.add(doc.id)
                                }
                            }
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to resolve member UIDs from Firestore in batch push", e)
                    }
                }

                var updatedGroup = grp.copy(
                    memberUids = uids.toList(),
                    memberEmails = emails,
                    members = updatedMembers,
                    updatedAt = System.currentTimeMillis()
                )
                // Union tombstones with the cloud copy before the batch write so a
                // stale push cannot erase deletions recorded by another device.
                try {
                    val cloudDoc = db.collection("groups").document(updatedGroup.id).get().await()
                    if (cloudDoc.exists()) {
                        val cloudTombstones = cloudDoc.toObject(Group::class.java)?.deletedExpenseIds ?: emptyList()
                        if (cloudTombstones.isNotEmpty()) {
                            updatedGroup = updatedGroup.copy(deletedExpenseIds = (updatedGroup.deletedExpenseIds + cloudTombstones).distinct().takeLast(200))
                        }
                    }
                } catch (_: Exception) {}

                val userGroupRef = db.collection("users").document(uid).collection("groups").document(updatedGroup.id)
                batch.set(userGroupRef, updatedGroup)

                val globalGroupRef = db.collection("groups").document(updatedGroup.id)
                batch.set(globalGroupRef, updatedGroup)
            }

            // Push dirty budgets
            val dirtyBudgets = repository.getDirtyBudgets()
            val budgetCategories = dirtyBudgets.map { it.category }
            for (budget in dirtyBudgets) {
                val ref = db.collection("users").document(uid).collection("budgets").document(budget.category)
                batch.set(ref, mapOf("category" to budget.category, "limit" to budget.limit, "updatedAt" to budget.updatedAt))
            }

            // Push dirty recurring expenses
            val dirtyRecurring = repository.getDirtyRecurringExpenses()
            val recurringIds = dirtyRecurring.map { it.id }
            for (rec in dirtyRecurring) {
                val ref = db.collection("users").document(uid).collection("recurring_expenses").document(rec.id)
                batch.set(ref, rec)
            }

            // Commit batch write
            batch.commit().await()

            // Mark local records clean
            if (expenseIds.isNotEmpty()) repository.markExpensesClean(expenseIds)
            if (incomeIds.isNotEmpty()) repository.markIncomesClean(incomeIds)
            if (investmentIds.isNotEmpty()) repository.markInvestmentsClean(investmentIds)
            if (groupIds.isNotEmpty()) repository.markGroupsClean(groupIds)
            if (budgetCategories.isNotEmpty()) repository.markBudgetsClean(budgetCategories)
            if (recurringIds.isNotEmpty()) repository.markRecurringExpensesClean(recurringIds)

        } catch (e: Exception) {
            Log.e(TAG, "Error pushing local data to cloud in batch", e)
            throw e
        }
    }

    suspend fun fetchAllUserDataFromCloud(repository: FinanceRepository, context: Context?) {
        val user = auth?.currentUser
        if (user == null) {
            _syncStatus.value = SyncStatus.IDLE
            return
        }
        val db = firestore
        if (db == null) {
            _syncStatus.value = SyncStatus.ERROR
            return
        }
        _syncStatus.value = SyncStatus.SYNCING
        try {
            withTimeout(SYNC_TIMEOUT_MS) {
                val uid = user.uid
                val prefs = context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val localExpenseCount = repository.getExpenseCount()
                // If local DB was wiped (count == 0), ignore lastSyncedAt to ensure full recovery from cloud
                val lastSyncedAt = if (localExpenseCount == 0) 0L else (prefs?.getLong(KEY_LAST_SYNCED_AT, 0L) ?: 0L)

                val userRef = db.collection("users").document(uid)

                // Restore onboarding status from cloud if wiped locally
                try {
                    val userDoc = userRef.get().await()
                    if (userDoc.exists() && (userDoc.getBoolean("isOnboardingCompleted") == true || userDoc.getBoolean("has_completed_onboarding") == true)) {
                        if (context != null) {
                            EncryptedPrefs.getPreferences(context, "splitup_prefs")
                                .edit()
                                .putBoolean("has_completed_onboarding_$uid", true)
                                .putBoolean("has_completed_onboarding", true)
                                .apply()
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to restore onboarding status from cloud", e)
                }

                // Restore Expenses (Delta sync if lastSyncedAt > 0, otherwise full fetch)
                var expenseDocs = if (lastSyncedAt > 0) {
                    val query = userRef.collection("expenses").whereGreaterThan("updatedAt", lastSyncedAt).get().await()
                    if (query.isEmpty) userRef.collection("expenses").get().await() else query
                } else {
                    userRef.collection("expenses").get().await()
                }

                for (doc in expenseDocs.documents) {
                    try {
                        val exp = doc.toObject(com.finance.splitup.data.db.ExpenseEntity::class.java)
                        if (exp != null) {
                            val domain = exp.toDomain()
                            val existing = repository.getExpenseById(exp.id)
                            // LWW guard: never let an older remote doc clobber a newer local one.
                            if (existing == null || domain.updatedAt >= existing.updatedAt) {
                                // Insert clean: preserves the cloud updatedAt and avoids re-push churn.
                                repository.insertExpenseClean(domain)
                            } else {
                                Log.w(TAG, "Kept newer local expense ${exp.id} (local=${existing.updatedAt} > remote=${domain.updatedAt})")
                            }
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to restore expense ${doc.id}", e)
                    }
                }

                // Restore Incomes
                var incomeDocs = if (lastSyncedAt > 0) {
                    val query = userRef.collection("incomes").whereGreaterThan("updatedAt", lastSyncedAt).get().await()
                    if (query.isEmpty) userRef.collection("incomes").get().await() else query
                } else {
                    userRef.collection("incomes").get().await()
                }

                for (doc in incomeDocs.documents) {
                    try {
                        val inc = doc.toObject(IncomeEntity::class.java)
                        if (inc != null) {
                            val existing = repository.getIncomeById(inc.id)
                            if (existing == null || inc.updatedAt >= existing.updatedAt) {
                                repository.insertIncomeClean(inc)
                            } else {
                                Log.w(TAG, "Kept newer local income ${inc.id} (local=${existing.updatedAt} > remote=${inc.updatedAt})")
                            }
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to restore income ${doc.id}", e)
                    }
                }

                // Restore Investments
                var investmentDocs = if (lastSyncedAt > 0) {
                    val query = userRef.collection("investments").whereGreaterThan("updatedAt", lastSyncedAt).get().await()
                    if (query.isEmpty) userRef.collection("investments").get().await() else query
                } else {
                    userRef.collection("investments").get().await()
                }

                for (doc in investmentDocs.documents) {
                    try {
                        val inv = doc.toObject(InvestmentEntity::class.java)
                        if (inv != null) {
                            val existing = repository.getInvestmentById(inv.id)
                            if (existing == null || inv.updatedAt >= existing.updatedAt) {
                                repository.insertInvestmentClean(inv)
                            } else {
                                Log.w(TAG, "Kept newer local investment ${inv.id} (local=${existing.updatedAt} > remote=${inv.updatedAt})")
                            }
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to restore investment ${doc.id}", e)
                    }
                }

                // Restore Recurring Expenses
                var recurringDocs = if (lastSyncedAt > 0) {
                    val query = userRef.collection("recurring_expenses").whereGreaterThan("updatedAt", lastSyncedAt).get().await()
                    if (query.isEmpty) userRef.collection("recurring_expenses").get().await() else query
                } else {
                    userRef.collection("recurring_expenses").get().await()
                }

                for (doc in recurringDocs.documents) {
                    try {
                        val rec = doc.toObject(com.finance.splitup.data.db.RecurringExpenseEntity::class.java)
                        if (rec != null) {
                            val existing = repository.getRecurringExpenseById(rec.id)
                            if (existing == null || rec.updatedAt >= existing.updatedAt) {
                                repository.upsertRecurringExpenseClean(rec)
                            } else {
                                Log.w(TAG, "Kept newer local recurring expense ${rec.id} (local=${existing.updatedAt} > remote=${rec.updatedAt})")
                            }
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to restore recurring expense ${doc.id}", e)
                    }
                }

                // Restore Groups
                val deletedGroupIds = getDeletedGroupIds(db)

                var groupDocs = if (lastSyncedAt > 0) {
                    val query = userRef.collection("groups").whereGreaterThan("updatedAt", lastSyncedAt).get().await()
                    if (query.isEmpty) userRef.collection("groups").get().await() else query
                } else {
                    userRef.collection("groups").get().await()
                }

                for (doc in groupDocs.documents) {
                    try {
                        val groupId = doc.id
                        if (deletedGroupIds.contains(groupId)) {
                            doc.reference.delete().await()
                            repository.deleteGroup(groupId)
                            continue
                        }
                        val globalDoc = try {
                            db.collection("groups").document(groupId).get().await()
                        } catch (e: Exception) {
                            null
                        }
                        if (globalDoc == null || !globalDoc.exists()) {
                            try {
                                db.collection("deleted_groups").document(groupId)
                                    .set(mapOf("deletedAt" to System.currentTimeMillis()))
                                    .await()
                            } catch (_: Exception) {}
                            doc.reference.delete().await()
                            repository.deleteGroup(groupId)
                            continue
                        }
                        val rawGrp = doc.toObject(Group::class.java)
                        if (rawGrp != null) {
                            val existingLocal = repository.getGroupById(rawGrp.id)
                            if (existingLocal != null && existingLocal.updatedAt >= rawGrp.updatedAt) {
                                continue
                            }
                            val grp = fetchGroupExpensesFromSubcollection(db, rawGrp)
                            repository.insertGroupClean(grp)
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to restore group ${doc.id}", e)
                    }
                }

                try {
                    val sharedGroupDocs = db.collection("groups").whereArrayContains("memberUids", uid).get().await()
                    for (doc in sharedGroupDocs.documents) {
                        try {
                            if (deletedGroupIds.contains(doc.id)) {
                                repository.deleteGroup(doc.id)
                                continue
                            }
                            val rawGrp = doc.toObject(Group::class.java)
                            if (rawGrp != null) {
                                val existingLocal = repository.getGroupById(rawGrp.id)
                                if (existingLocal != null && existingLocal.updatedAt >= rawGrp.updatedAt) {
                                    continue
                                }
                                val grp = fetchGroupExpensesFromSubcollection(db, rawGrp)
                                repository.insertGroupClean(grp)
                            }
                        } catch (e: Exception) {
                            Log.e(TAG, "Failed to restore shared group ${doc.id}", e)
                        }
                    }

                    val email = user.email?.lowercase()
                    if (!email.isNullOrBlank()) {
                        val emailGroupDocs = db.collection("groups").whereArrayContains("memberEmails", email).get().await()
                        for (doc in emailGroupDocs.documents) {
                            try {
                                if (deletedGroupIds.contains(doc.id)) {
                                    repository.deleteGroup(doc.id)
                                    continue
                                }
                                val rawGrp = doc.toObject(Group::class.java)
                                if (rawGrp != null) {
                                    val existingLocal = repository.getGroupById(rawGrp.id)
                                    if (existingLocal != null && existingLocal.updatedAt >= rawGrp.updatedAt) {
                                        continue
                                    }
                                    val grpWithSubcoll = fetchGroupExpensesFromSubcollection(db, rawGrp)
                                    val userName = user.displayName?.ifBlank { null } ?: email.substringBefore("@")
                                    val updatedUids = if (grpWithSubcoll.memberUids.contains(uid)) grpWithSubcoll.memberUids else grpWithSubcoll.memberUids + uid
                                    
                                    var membersList = grpWithSubcoll.members
                                    if (membersList.contains("You") && membersList.contains(userName)) {
                                        membersList = membersList.filter { it != "You" }
                                    }
                                    val isPending = grpWithSubcoll.pendingMembers.any { 
                                        it.equals(userName, ignoreCase = true) || 
                                        it.equals(email, ignoreCase = true) || 
                                        (email.isNotBlank() && it.equals(email.substringBefore("@"), ignoreCase = true)) 
                                    }
                                    val updatedMembers = if (isPending) {
                                        membersList.filter { 
                                            !it.equals(userName, ignoreCase = true) && 
                                            !it.equals("You", ignoreCase = true) &&
                                            (email.isBlank() || (!it.equals(email, ignoreCase = true) && !it.equals(email.substringBefore("@"), ignoreCase = true)))
                                        }
                                    } else membersList

                                    val updatedPending = grpWithSubcoll.pendingMembers

                                    if (updatedUids != grpWithSubcoll.memberUids || updatedMembers != grpWithSubcoll.members) {
                                        val updatedGroup = grpWithSubcoll.copy(memberUids = updatedUids, members = updatedMembers, pendingMembers = updatedPending)
                                        db.collection("groups").document(updatedGroup.id).set(updatedGroup).await()
                                        repository.insertGroupClean(updatedGroup)
                                    } else {
                                        repository.insertGroupClean(grpWithSubcoll)
                                    }
                                }
                            } catch (e: Exception) {
                                Log.e(TAG, "Failed to process email-matched group ${doc.id}", e)
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to query shared groups", e)
                }

                try {
                    val localGroups = repository.getAllGroups().firstOrNull() ?: emptyList()
                    for (localGroup in localGroups) {
                        if (deletedGroupIds.contains(localGroup.id)) {
                            repository.deleteGroup(localGroup.id)
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to purge deleted local groups", e)
                }

                // Compare and reconcile phone vs cloud groups
                comparePhoneAndCloudGroups(repository)

                // Restore Budgets
                val budgetDocs = userRef.collection("budgets").get().await()
                for (doc in budgetDocs.documents) {
                    try {
                        val cat = doc.getString("category")
                        val limit = doc.getDouble("limit")
                        if (cat != null && limit != null) {
                            repository.upsertBudget(cat, limit)
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to restore budget ${doc.id}", e)
                    }
                }

                fetchApprovalRequestsFromCloud(repository, context)

                // Update lastSyncedAt preference
                prefs?.edit()?.putLong(KEY_LAST_SYNCED_AT, System.currentTimeMillis())?.apply()

                val dateFormat = SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.getDefault())
                _lastSyncTimestamp.value = dateFormat.format(Date())
                _syncStatus.value = SyncStatus.SYNCED
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed fetchAllUserDataFromCloud", e)
            _syncStatus.value = SyncStatus.ERROR
        }
    }

    suspend fun performCloudSync(repository: FinanceRepository? = null, context: Context? = null) {
        val user = auth?.currentUser
        if (user == null) {
            _syncStatus.value = SyncStatus.IDLE
            return
        }
        if (context != null) {
            try {
                startListeningForIncomingNotifications(context)
            } catch (e: Exception) {
                Log.e(TAG, "Failed starting incoming notification listener during cloud sync", e)
            }
        }
        val db = firestore
        if (db == null) {
            _syncStatus.value = SyncStatus.ERROR
            return
        }
        _syncStatus.value = SyncStatus.SYNCING
        try {
            withTimeout(SYNC_TIMEOUT_MS) {
                val uid = user.uid
                val userRef = db.collection("users").document(uid)
                val userMap = mutableMapOf<String, Any>("lastActive" to Date())
                user.email?.let { userMap["email"] = it }
                if (!user.displayName.isNullOrBlank()) {
                    userMap["name"] = user.displayName!!
                }
                userRef.set(userMap, com.google.firebase.firestore.SetOptions.merge()).await()

                // Keep the public lookup doc in sync (name/email/payment handles)
                // so other clients never need to scan the users collection.
                try {
                    val profile = repository?.getUserProfile()?.firstOrNull()
                    updateUserLookup(
                        name = userMap["name"] as? String,
                        email = user.email,
                        handles = mapOf(
                            "upiVpa" to (profile?.upiVpa ?: ""),
                            "paypalHandle" to (profile?.paypalHandle ?: ""),
                            "venmoHandle" to (profile?.venmoHandle ?: ""),
                            "revolutHandle" to (profile?.revolutHandle ?: "")
                        )
                    )
                } catch (_: Exception) {}

                SplitUpMessagingService.uploadTokenToFirestore()

                if (repository != null) {
                    if (context != null) {
                    // Use the plain sync-prefs file: splitup_prefs is EncryptedSharedPreferences
                    // (encrypted key/value format) and must never be read or written with
                    // plain SharedPreferences — mixing corrupts the file and triggers wipes.
                    val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    val lastUid = prefs.getString("last_sync_uid", null)
                    // A guest who just signed up keeps their local data and transfers it to the new
                    // account: the flag below is set by MainActivity when leaving LocalDemo, so the
                    // uid-change wipe (meant for switching between two real accounts) must not run.
                    val guestTransfer = prefs.getBoolean("pending_guest_transfer", false)
                        if (lastUid != null && lastUid != uid && !guestTransfer) {
                            repository.clearAllLocalData()
                            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().clear().apply()
                        }
                        prefs.edit()
                            .putString("last_sync_uid", uid)
                            .putBoolean("pending_guest_transfer", false)
                            .apply()
                    }

                    // Push local dirty changes first
                    pushAllLocalDataToCloud(repository)
                    // Then fetch cloud updates (delta sync with fallback)
                    fetchAllUserDataFromCloud(repository, context)
                } else {
                    val dateFormat = SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.getDefault())
                    _lastSyncTimestamp.value = dateFormat.format(Date())
                    _syncStatus.value = SyncStatus.SYNCED
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed performCloudSync", e)
            _syncStatus.value = SyncStatus.ERROR
        }
    }

    suspend fun syncExpenseToCloud(expense: Expense, context: Context? = null) {
        val user = auth?.currentUser ?: return
        val db = firestore ?: return
        try {
            withTimeout(SYNC_TIMEOUT_MS) {
                var currentExpense = expense
                if (!currentExpense.receiptImagePath.isNullOrBlank() && currentExpense.receiptUrl.isNullOrBlank() && context != null) {
                    val uploadedUrl = uploadReceiptImageToStorage(context, currentExpense.receiptImagePath!!, "receipts/${user.uid}/${currentExpense.id}.jpg")
                    if (uploadedUrl != null) {
                        currentExpense = currentExpense.copy(receiptUrl = uploadedUrl)
                    }
                }
                db.collection("users")
                    .document(user.uid)
                    .collection("expenses")
                    .document(currentExpense.id)
                    .set(currentExpense)
                    .await()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed syncExpenseToCloud ${expense.id}", e)
        }
    }

    suspend fun deleteExpenseFromCloud(expenseId: String) {
        val user = auth?.currentUser ?: return
        val db = firestore ?: return
        try {
            withTimeout(SYNC_TIMEOUT_MS) {
                db.collection("users")
                    .document(user.uid)
                    .collection("expenses")
                    .document(expenseId)
                    .delete()
                    .await()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed deleteExpenseFromCloud $expenseId", e)
        }
    }

    suspend fun syncIncomeToCloud(income: IncomeEntity) {
        val user = auth?.currentUser ?: return
        val db = firestore ?: return
        try {
            withTimeout(SYNC_TIMEOUT_MS) {
                db.collection("users")
                    .document(user.uid)
                    .collection("incomes")
                    .document(income.id)
                    .set(income)
                    .await()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed syncIncomeToCloud ${income.id}", e)
        }
    }

    suspend fun deleteIncomeFromCloud(incomeId: String) {
        val user = auth?.currentUser ?: return
        val db = firestore ?: return
        try {
            withTimeout(SYNC_TIMEOUT_MS) {
                db.collection("users")
                    .document(user.uid)
                    .collection("incomes")
                    .document(incomeId)
                    .delete()
                    .await()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed deleteIncomeFromCloud $incomeId", e)
        }
    }

    suspend fun syncInvestmentToCloud(investment: InvestmentEntity) {
        val user = auth?.currentUser ?: return
        val db = firestore ?: return
        try {
            withTimeout(SYNC_TIMEOUT_MS) {
                db.collection("users")
                    .document(user.uid)
                    .collection("investments")
                    .document(investment.id)
                    .set(investment)
                    .await()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed syncInvestmentToCloud ${investment.id}", e)
        }
    }

    suspend fun deleteInvestmentFromCloud(investmentId: String) {
        val user = auth?.currentUser ?: return
        val db = firestore ?: return
        try {
            withTimeout(SYNC_TIMEOUT_MS) {
                db.collection("users")
                    .document(user.uid)
                    .collection("investments")
                    .document(investmentId)
                    .delete()
                    .await()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed deleteInvestmentFromCloud $investmentId", e)
        }
    }

    suspend fun deleteGroupExpenseFromCloud(groupId: String, expenseId: String) {
        val db = firestore ?: return
        try {
            withTimeout(SYNC_TIMEOUT_MS) {
                db.collection("groups")
                    .document(groupId)
                    .collection("expenses")
                    .document(expenseId)
                    .delete()
                    .await()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed deleteGroupExpenseFromCloud $groupId/$expenseId", e)
        }
    }

    suspend fun syncApprovalRequestToCloud(request: com.finance.splitup.data.db.GroupApprovalRequestEntity) {
        val db = firestore ?: return
        try {
            withTimeout(SYNC_TIMEOUT_MS) {
                db.collection("approval_requests")
                    .document(request.id)
                    .set(request)
                    .await()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed syncApprovalRequestToCloud ${request.id}", e)
        }
    }

    suspend fun updateApprovalRequestStatusInCloud(requestId: String, status: String) {
        val db = firestore ?: return
        try {
            withTimeout(SYNC_TIMEOUT_MS) {
                db.collection("approval_requests")
                    .document(requestId)
                    .update("status", status)
                    .await()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed updateApprovalRequestStatusInCloud $requestId", e)
        }
    }

    /**
     * Catch-up fetch for ONE group's approval requests, run when that group's
     * page is opened. The global poll and the realtime incoming-notification
     * listener can both miss a request (app closed, notification cleared,
     * poll not fired yet) — then the required approver saw no trace of the
     * request anywhere, including the group page where they're meant to act.
     *
     * Rules constrain reads to requests addressed to me (ownerEmail) or sent
     * by me (requestedByEmail), so both queries must constrain those fields.
     */
    suspend fun fetchGroupApprovalRequestsFromCloud(groupId: String, repository: FinanceRepository) {
        val db = firestore ?: return
        val user = auth?.currentUser ?: return
        val email = (user.email ?: "").lowercase().trim()
        if (email.isBlank()) return
        try {
            withTimeout(SYNC_TIMEOUT_MS) {
                // Requests waiting for MY approval in this group.
                val forMe = try {
                    db.collection("approval_requests")
                        .whereEqualTo("groupId", groupId)
                        .whereEqualTo("ownerEmail", email)
                        .whereEqualTo("status", "PENDING")
                        .get()
                        .await()
                } catch (e: Exception) {
                    Log.w(TAG, "Group approval fetch (approver) failed for $groupId", e)
                    null
                }
                for (doc in forMe?.documents ?: emptyList()) {
                    val req = doc.toObject(com.finance.splitup.data.db.GroupApprovalRequestEntity::class.java)
                    if (req != null && req.status == "PENDING") {
                        repository.upsertApprovalRequest(req)
                    }
                }

                // My own sent requests in this group: reconcile their decided
                // status and clean up resolved rows (same rules as the global
                // fetch's sender branch).
                val fromMe = try {
                    db.collection("approval_requests")
                        .whereEqualTo("groupId", groupId)
                        .whereEqualTo("requestedByEmail", email)
                        .get()
                        .await()
                } catch (e: Exception) {
                    Log.w(TAG, "Group approval fetch (sender) failed for $groupId", e)
                    null
                }
                for (doc in fromMe?.documents ?: emptyList()) {
                    val req = doc.toObject(com.finance.splitup.data.db.GroupApprovalRequestEntity::class.java)
                    if (req == null) continue
                    val existing = repository.getApprovalRequestById(req.id)
                    if (existing != null && existing.status != req.status) {
                        repository.upsertApprovalRequest(existing.copy(status = req.status))
                    }
                    if (req.status != "PENDING" && System.currentTimeMillis() - req.timestamp > HOUSEKEEPING_KEEP_MS) {
                        repository.deleteApprovalRequest(req.id)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "fetchGroupApprovalRequestsFromCloud failed for $groupId", e)
        }
    }

    /**
     * Catch-up fetch for ONE group's activity log, run when that group's page
     * is opened. Activity logs are stored in a shared per-group subcollection
     * (groups/{id}/activityLogs) so the feed survives reinstalls and shows
     * other members' actions — the local Room table alone would reset to
     * empty on a fresh install.
     *
     * Upsert by log id makes the merge idempotent; entries already local are
     * simply replaced. Local rows that are NOT in the cloud snapshot (logs
     * written offline and never synced) are kept — we only add.
     */
    suspend fun fetchGroupActivityLogsFromCloud(groupId: String, repository: FinanceRepository) {
        val db = firestore ?: return
        if (auth?.currentUser == null) return
        try {
            withTimeout(SYNC_TIMEOUT_MS) {
                val snap = try {
                    db.collection("groups").document(groupId)
                        .collection("activityLogs")
                        .orderBy("timestamp", com.google.firebase.firestore.Query.Direction.DESCENDING)
                        .limit(ACTIVITY_LOG_CATCHUP_LIMIT)
                        .get()
                        .await()
                } catch (e: Exception) {
                    Log.w(TAG, "Activity log fetch failed for $groupId", e)
                    null
                } ?: return@withTimeout
                for (doc in snap.documents) {
                    try {
                        val log = doc.toObject(com.finance.splitup.data.db.ActivityLogEntity::class.java) ?: continue
                        repository.insertActivityLog(log)
                    } catch (e: Exception) {
                        Log.w(TAG, "Skipping unparsable activity log ${doc.id} for $groupId", e)
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "fetchGroupActivityLogsFromCloud failed for $groupId", e)
        }
    }

    suspend fun fetchApprovalRequestsFromCloud(repository: FinanceRepository, context: Context? = null) {
        val db = firestore ?: return
        val user = auth?.currentUser ?: return
        val email = (user.email ?: "").lowercase().trim()
        val name = (user.displayName ?: "").lowercase().trim()
        try {
            withTimeout(SYNC_TIMEOUT_MS) {
                // Firestore rules scope reads to requests addressed to me (ownerEmail)
                // or sent by me (requestedByEmail) — the queries must constrain those
                // same fields, otherwise the whole query is rejected
                // ("rules are not filters").
                // Fetch ALL requests addressed to me (any status) so remote
                // decisions — approve/reject by another owner device, or a
                // WITHDRAWN by the requester — reconcile into the local DB.
                // The old PENDING-only query meant a withdrawn request kept
                // its local card stuck at PENDING and stayed actionable.
                val asOwner = db.collection("approval_requests")
                    .whereEqualTo("ownerEmail", email)
                    .get()
                    .await()
                val asSender: com.google.firebase.firestore.QuerySnapshot? = if (email.isNotBlank()) {
                    try {
                        // Fetch ALL my sent requests (any status) so decided ones
                        // can be reconciled into the local DB — the old PENDING-only
                        // query meant a decided request kept its local row stuck at
                        // PENDING forever and resolved rows were never cleaned up.
                        db.collection("approval_requests")
                            .whereEqualTo("requestedByEmail", email)
                            .get()
                            .await()
                    } catch (_: Exception) {
                        null
                    }
                } else null
                val snapshotDocs = (asOwner.documents + (asSender?.documents ?: emptyList()))
                    .distinctBy { it.id }
                for (doc in snapshotDocs) {
                    val req = doc.toObject(com.finance.splitup.data.db.GroupApprovalRequestEntity::class.java)
                    if (req != null) {
                        val reqOwnerEmail = req.ownerEmail.lowercase().trim()
                        val reqOwnerName = req.ownerName.lowercase().trim()
                        val reqSenderEmail = req.requestedByEmail.lowercase().trim()
                        val reqSenderName = req.requestedBy.lowercase().trim()

                        val isForMe = (reqOwnerEmail.isNotBlank() && reqOwnerEmail == email) ||
                                (reqOwnerName.isNotBlank() && reqOwnerName == name) ||
                                reqOwnerName == "you"
                        val isFromMe = (reqSenderEmail.isNotBlank() && reqSenderEmail == email) ||
                                (reqSenderName.isNotBlank() && reqSenderName == name)

                        if (isForMe && !isFromMe) {
                            val existing = repository.getApprovalRequestById(req.id)
                            if (existing == null) {
                                repository.upsertApprovalRequest(req)
                                if (req.status == "PENDING" && context != null) {
                                    val title = "Approval Needed ✋ • ${req.groupName}"
                                    val body = "${req.requestedBy} requested to ${if (req.requestType == "EXPENSE_EDIT") "edit an expense" else if (req.requestType == "EXPENSE_DELETE") "delete an expense" else "record a settlement"} in '${req.groupName}'"
                                    showSystemNotification(context, title, body, req.id, req.groupId)
                                }
                            } else if (existing.status != req.status || existing.payloadJson != req.payloadJson) {
                                // Status decided/withdrawn remotely, or the
                                // requester replaced the payload (re-edit) —
                                // reconcile so the card stays current.
                                repository.upsertApprovalRequest(
                                    existing.copy(
                                        status = req.status,
                                        payloadJson = req.payloadJson,
                                        timestamp = req.timestamp
                                    )
                                )
                            }
                        } else if (isFromMe) {
                            // Reconcile decisions on requests I sent + housekeeping.
                            val existing = repository.getApprovalRequestById(req.id)
                            if (existing != null && existing.status != req.status) {
                                repository.upsertApprovalRequest(existing.copy(status = req.status))
                            }
                            // Drop resolved rows so the local table doesn't grow
                            // without bound.
                            val resolvedAge = System.currentTimeMillis() -
                                    (if (existing != null) maxOf(existing.timestamp, req.timestamp) else req.timestamp)
                            if (req.status != "PENDING" && resolvedAge > HOUSEKEEPING_KEEP_MS) {
                                repository.deleteApprovalRequest(req.id)
                            }
                        }
                    }
                }

                // Sweep locally-resolved rows (ones I decided) that no longer have
                // a PENDING cloud doc to update them — the asOwner query only sees
                // PENDING, so without this sweep they would live forever.
                try {
                    for (local in repository.getAllApprovalRequests()) {
                        if (local.status != "PENDING" &&
                            System.currentTimeMillis() - local.timestamp > HOUSEKEEPING_KEEP_MS
                        ) {
                            repository.deleteApprovalRequest(local.id)
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Approval-request housekeeping sweep failed", e)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed fetchApprovalRequestsFromCloud", e)
        }
    }

    suspend fun syncGroupToCloud(group: Group, repository: FinanceRepository? = null, context: Context? = null) {
        val user = auth?.currentUser ?: return
        val db = firestore ?: return
        try {
            val deletedGroupIds = getDeletedGroupIds(db)
            if (deletedGroupIds.contains(group.id)) {
                repository?.deleteGroup(group.id)
                return
            }
            withTimeout(SYNC_TIMEOUT_MS) {
                val userName = user.displayName?.ifBlank { null } ?: user.email?.substringBefore("@") ?: "You"
                val userEmailLower = user.email?.lowercase()?.trim() ?: ""

                val isUserMemberOrPending = (userEmailLower.isNotBlank() && group.memberEmails.any { it.equals(userEmailLower, ignoreCase = true) }) ||
                        group.members.any { it.equals("You", ignoreCase = true) || it.equals(userName, ignoreCase = true) || (userEmailLower.isNotBlank() && (it.equals(userEmailLower, ignoreCase = true) || it.equals(userEmailLower.substringBefore("@"), ignoreCase = true))) } ||
                        group.pendingMembers.any { it.equals("You", ignoreCase = true) || it.equals(userName, ignoreCase = true) || (userEmailLower.isNotBlank() && (it.equals(userEmailLower, ignoreCase = true) || it.equals(userEmailLower.substringBefore("@"), ignoreCase = true))) } ||
                        (group.createdBy.isNotBlank() && (group.createdBy.equals(userName, ignoreCase = true) || group.createdBy.equals("You", ignoreCase = true) || (userEmailLower.isNotBlank() && group.createdBy.equals(userEmailLower.substringBefore("@"), ignoreCase = true))))

                val uids = if (isUserMemberOrPending) {
                    (if (group.memberUids.contains(user.uid)) group.memberUids else group.memberUids + user.uid).toMutableSet()
                } else {
                    group.memberUids.filter { it != user.uid }.toSet()
                }.toMutableSet()

                val updatedMembers = group.members.map { if (it == "You") userName else it }.distinct()

                val emails = if (isUserMemberOrPending) {
                    // Positionally aligned with members ++ pendingMembers (see
                    // buildAlignedMemberEmails) — appending in invite order made
                    // positional name→email lookups resolve the wrong member.
                    buildAlignedMemberEmails(db, updatedMembers + group.pendingMembers, group.memberEmails, userName, user.email)
                } else {
                    group.memberEmails.filter { userEmailLower.isBlank() || it.lowercase() != userEmailLower }.map { it.lowercase() }.distinct()
                }

                if (emails.isNotEmpty()) {
                    try {
                        val usersSnapshot = db.collection("users").get().await()
                        for (doc in usersSnapshot.documents) {
                            val userEmail = doc.getString("email")?.lowercase()
                            if (userEmail != null && emails.contains(userEmail)) {
                                uids.add(doc.id)
                            }
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Failed to resolve member UIDs from Firestore", e)
                    }
                }

                val processedExpenses = group.expenses.map { exp ->
                    var currentExp = exp
                    if (!currentExp.receiptImagePath.isNullOrBlank() && currentExp.receiptUrl.isNullOrBlank() && context != null) {
                        val uploadedUrl = uploadReceiptImageToStorage(context, currentExp.receiptImagePath!!, "group_receipts/${group.id}/${currentExp.id}.jpg")
                        if (uploadedUrl != null) {
                            currentExp = currentExp.copy(receiptUrl = uploadedUrl)
                        }
                    }
                    currentExp
                }

                val updatedGroup = run {
                    var g = group.copy(
                        memberUids = uids.toList(),
                        memberEmails = emails,
                        members = updatedMembers,
                        expenses = processedExpenses,
                        updatedAt = System.currentTimeMillis()
                    )
                    // Union tombstones with the cloud copy BEFORE the doc write:
                    // pushing a stale local list must never erase tombstones added
                    // by another device (that would resurrect deleted expenses).
                    try {
                        val cloudDoc = db.collection("groups").document(g.id).get().await()
                        if (cloudDoc.exists()) {
                            val cloudTombstones = cloudDoc.toObject(Group::class.java)?.deletedExpenseIds ?: emptyList()
                            if (cloudTombstones.isNotEmpty()) {
                                g = g.copy(deletedExpenseIds = (g.deletedExpenseIds + cloudTombstones).distinct().takeLast(200))
                            }
                        }
                    } catch (_: Exception) {}
                    g
                }

                if (isUserMemberOrPending) {
                    db.collection("users")
                        .document(user.uid)
                        .collection("groups")
                        .document(updatedGroup.id)
                        .set(updatedGroup)
                        .await()
                } else {
                    try {
                        db.collection("users")
                            .document(user.uid)
                            .collection("groups")
                            .document(updatedGroup.id)
                            .delete()
                            .await()
                    } catch (_: Exception) {}
                }

                db.collection("groups")
                    .document(updatedGroup.id)
                    .set(updatedGroup)
                    .await()

                // Sync individual expenses to subcollection /groups/{groupId}/expenses/{expenseId}
                // MERGE, not overwrite: the pushing device's list is a mirror
                // taken some time ago. Deleting every remote doc absent from it
                // destroyed expenses another device added in the meantime, and
                // overwriting same-id docs let an older edit win. With
                // per-expense updatedAt both sides cooperate:
                //  - same id: keep the newer updatedAt (legacy rows w/ updatedAt
                //    <= 0 have no trustworthy age — keep local)
                //  - remote-only: keep (adopt a concurrent add) UNLESS it sits in
                //    deletedExpenseIds (a tombstone means the device that knew it
                //    deleted it on purpose)
                //  - local-only: push as-is
                // Deletions still propagate: deleteGroupExpense records the
                // tombstone in the group (doc + local Room) BEFORE this merge runs.
                val subcollRef = db.collection("groups").document(updatedGroup.id).collection("expenses")
                try {
                    val existingDocs = subcollRef.get().await()
                    val tombstones = updatedGroup.deletedExpenseIds.toSet()
                    val mergedById = LinkedHashMap<String, com.google.firebase.firestore.DocumentReference>()
                    val remoteExpenseById = LinkedHashMap<String, GroupExpense>()
                    for (doc in existingDocs.documents) {
                        mergedById[doc.id] = doc.reference
                        runCatching { doc.toObject(GroupExpense::class.java) }
                            .getOrNull()
                            ?.let { remoteExpenseById[doc.id] = it }
                    }

                    val finalExpenses = LinkedHashMap<String, GroupExpense>()
                    for (exp in processedExpenses) {
                        val remote = remoteExpenseById[exp.id]
                        finalExpenses[exp.id] = if (remote != null && exp.updatedAt > 0 && remote.updatedAt > exp.updatedAt) remote else exp
                    }
                    val adopted = mutableListOf<String>()
                    for ((id, _) in mergedById) {
                        if (finalExpenses.containsKey(id)) continue
                        val remote = remoteExpenseById[id]
                        when {
                            tombstones.contains(id) -> mergedById[id]?.delete()?.await()
                            remote == null -> mergedById[id]?.delete()?.await() // unreadable doc — don't leave it behind
                            else -> {
                                finalExpenses[id] = remote
                                adopted.add(id)
                            }
                        }
                    }

                    for (exp in finalExpenses.values) {
                        subcollRef.document(exp.id).set(exp).await()
                    }

                    if (adopted.isNotEmpty()) {
                        // The merged list goes back to the local Room mirror so
                        // this device keeps the adopted expenses too.
                        val mergedGroup = updatedGroup.copy(expenses = finalExpenses.values.toList())
                        repository?.insertGroupClean(mergedGroup)
                        return@withTimeout
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Subcollection merge failed for ${group.id}, falling back to mirror", e)
                }

                repository?.insertGroupClean(updatedGroup)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed syncGroupToCloud ${group.id}", e)
        }
    }

    private const val KEY_DELETED_GROUP_IDS = "deleted_group_ids_set"

    fun isGroupLocallyTombstoned(context: Context, groupId: String): Boolean {
        try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val set = prefs.getStringSet(KEY_DELETED_GROUP_IDS, emptySet()) ?: emptySet()
            return set.contains(groupId)
        } catch (_: Exception) {
            return false
        }
    }

    fun markGroupLocallyTombstoned(context: Context, groupId: String) {
        try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val set = (prefs.getStringSet(KEY_DELETED_GROUP_IDS, emptySet()) ?: emptySet()).toMutableSet()
            set.add(groupId)
            prefs.edit().putStringSet(KEY_DELETED_GROUP_IDS, set).apply()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to mark group tombstoned", e)
        }
    }

    suspend fun deleteGroupFromCloud(groupId: String, repository: FinanceRepository? = null, context: Context? = null) {
        val user = auth?.currentUser ?: return
        val db = firestore ?: return
        try {
            if (context != null) {
                markGroupLocallyTombstoned(context, groupId)
            } else {
                try {
                    val app = com.google.firebase.FirebaseApp.getInstance().applicationContext
                    markGroupLocallyTombstoned(app, groupId)
                } catch (_: Exception) {}
            }
            withTimeout(SYNC_TIMEOUT_MS) {
                db.collection("deleted_groups").document(groupId)
                    .set(mapOf("deletedAt" to System.currentTimeMillis(), "deletedBy" to user.uid))
                    .await()

                db.collection("groups").document(groupId).delete().await()

                // Clean up own private copy
                db.collection("users").document(user.uid).collection("groups").document(groupId).delete().await()

                repository?.deleteGroup(groupId)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed deleteGroupFromCloud $groupId", e)
        }
    }

    suspend fun syncBudgetToCloud(category: String, limit: Double) {
        val user = auth?.currentUser ?: return
        val db = firestore ?: return
        try {
            withTimeout(SYNC_TIMEOUT_MS) {
                db.collection("users")
                    .document(user.uid)
                    .collection("budgets")
                    .document(category)
                    .set(mapOf("category" to category, "limit" to limit, "updatedAt" to System.currentTimeMillis()))
                    .await()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed syncBudgetToCloud $category", e)
        }
    }

    suspend fun syncRecurringExpenseToCloud(recurring: com.finance.splitup.data.db.RecurringExpenseEntity) {
        val user = auth?.currentUser ?: return
        val db = firestore ?: return
        try {
            withTimeout(SYNC_TIMEOUT_MS) {
                db.collection("users")
                    .document(user.uid)
                    .collection("recurring_expenses")
                    .document(recurring.id)
                    .set(recurring)
                    .await()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed syncRecurringExpenseToCloud ${recurring.id}", e)
        }
    }

    suspend fun deleteRecurringExpenseFromCloud(id: String) {
        val user = auth?.currentUser ?: return
        val db = firestore ?: return
        try {
            withTimeout(SYNC_TIMEOUT_MS) {
                db.collection("users")
                    .document(user.uid)
                    .collection("recurring_expenses")
                    .document(id)
                    .delete()
                    .await()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed deleteRecurringExpenseFromCloud $id", e)
        }
    }

    suspend fun deleteUserCloudData(uid: String) {
        val db = firestore ?: return
        try {
            withTimeout(SYNC_TIMEOUT_MS * 2) {
                val userRef = db.collection("users").document(uid)
                val userDoc = try { userRef.get().await() } catch (_: Exception) { null }
                val userEmail = userDoc?.getString("email")?.lowercase() ?: auth?.currentUser?.email?.lowercase()

                val collections = listOf("expenses", "incomes", "groups", "budgets", "recurring_expenses", "incoming_notifications")
                for (colName in collections) {
                    try {
                        val snapshot = userRef.collection(colName).get().await()
                        for (doc in snapshot.documents) {
                            doc.reference.delete().await()
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed deleting subcollection $colName for $uid", e)
                    }
                }

                // Remove user / delete shared groups in root /groups collection by UID and Email
                try {
                    val sharedGroups = db.collection("groups").whereArrayContains("memberUids", uid).get().await()
                    for (groupDoc in sharedGroups.documents) {
                        try {
                            val group = groupDoc.toObject(Group::class.java)
                            if (group != null) {
                                val updatedUids = group.memberUids.filter { it != uid }
                                val updatedEmails = if (!userEmail.isNullOrBlank()) group.memberEmails.filter { !it.equals(userEmail, ignoreCase = true) } else group.memberEmails
                                if (updatedUids.isEmpty() || updatedEmails.isEmpty()) {
                                    groupDoc.reference.delete().await()
                                } else {
                                    groupDoc.reference.update(
                                        mapOf(
                                            "memberUids" to updatedUids,
                                            "memberEmails" to updatedEmails,
                                            "updatedAt" to System.currentTimeMillis()
                                        )
                                    ).await()
                                }
                            } else {
                                groupDoc.reference.delete().await()
                            }
                        } catch (e: Exception) {
                            Log.e(TAG, "Failed deleting root group ${groupDoc.id}", e)
                        }
                    }

                    if (!userEmail.isNullOrBlank()) {
                        val sharedByEmail = db.collection("groups").whereArrayContains("memberEmails", userEmail).get().await()
                        for (groupDoc in sharedByEmail.documents) {
                            try {
                                val group = groupDoc.toObject(Group::class.java)
                                if (group != null) {
                                    val updatedUids = group.memberUids.filter { it != uid }
                                    val updatedEmails = group.memberEmails.filter { !it.equals(userEmail, ignoreCase = true) }
                                    if (updatedUids.isEmpty() || updatedEmails.isEmpty()) {
                                        groupDoc.reference.delete().await()
                                    } else {
                                        groupDoc.reference.update(
                                            mapOf(
                                                "memberUids" to updatedUids,
                                                "memberEmails" to updatedEmails,
                                                "updatedAt" to System.currentTimeMillis()
                                            )
                                        ).await()
                                    }
                                } else {
                                    groupDoc.reference.delete().await()
                                }
                            } catch (e: Exception) {
                                Log.e(TAG, "Failed deleting root group by email ${groupDoc.id}", e)
                            }
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Failed removing user $uid from shared groups during deletion", e)
                }

                userRef.delete().await()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed deleteUserCloudData for $uid", e)
        }
    }

    suspend fun clearCloudDataPreservingSharedGroups(uid: String, email: String?) {
        val db = firestore ?: return
        try {
            withTimeout(SYNC_TIMEOUT_MS * 2) {
                val userRef = db.collection("users").document(uid)

                // 1. Delete personal collections
                val personalCollections = listOf("expenses", "incomes", "budgets", "recurring_expenses", "incoming_notifications")
                for (colName in personalCollections) {
                    try {
                        val snapshot = userRef.collection(colName).get().await()
                        for (doc in snapshot.documents) {
                            doc.reference.delete().await()
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed deleting personal subcollection $colName for $uid", e)
                    }
                }

                // 2. Handle groups: keep shared groups (with other members) intact by removing user from them, delete personal groups (no other members)
                try {
                    val userGroupsSnapshot = userRef.collection("groups").get().await()
                    for (groupDoc in userGroupsSnapshot.documents) {
                        val group = groupDoc.toObject(Group::class.java)
                        val otherMembersCount = group?.members?.count { !it.equals("You", ignoreCase = true) } ?: 0
                        val hasOtherUids = group?.memberUids?.any { it != uid } == true
                        val hasOtherEmails = !email.isNullOrBlank() && group?.memberEmails?.any { !it.equals(email, ignoreCase = true) } == true

                        if (otherMembersCount > 0 || hasOtherUids || hasOtherEmails) {
                            // Shared group: remove user rather than deleting group
                            groupDoc.reference.delete().await()
                            if (group != null) {
                                val rootGroupRef = db.collection("groups").document(group.id)
                                val updatedUids = group.memberUids.filter { it != uid }
                                val updatedEmails = if (!email.isNullOrBlank()) group.memberEmails.filter { !it.equals(email, ignoreCase = true) } else group.memberEmails
                                val updatedMembers = group.members.filter { !it.equals("You", ignoreCase = true) }
                                if (updatedUids.isEmpty() && updatedEmails.isEmpty()) {
                                    rootGroupRef.delete().await()
                                } else {
                                    rootGroupRef.update(
                                        mapOf(
                                            "memberUids" to updatedUids,
                                            "memberEmails" to updatedEmails,
                                            "members" to updatedMembers,
                                            "updatedAt" to System.currentTimeMillis()
                                        )
                                    ).await()
                                }
                            }
                        } else {
                            // Personal group (no other members): fully delete
                            val groupId = groupDoc.id
                            groupDoc.reference.delete().await()
                            try {
                                db.collection("groups").document(groupId).delete().await()
                            } catch (_: Exception) {}
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Failed handling groups during clear app data for $uid", e)
                }

                userRef.delete().await()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed clearCloudDataPreservingSharedGroups for $uid", e)
        }
    }

    fun listenForRealtimeGroupUpdates(groupId: String, onGroupUpdated: (Group) -> Unit): ListenerRegistration? {
        val db = firestore ?: return null
        return try {
            db.collection("groups")
                .document(groupId)
                .addSnapshotListener { snapshot, error ->
                    if (error != null || snapshot == null || !snapshot.exists()) return@addSnapshotListener
                    try {
                        val group = snapshot.toObject(Group::class.java)
                        if (group != null) {
                            onGroupUpdated(group)
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to parse realtime group update", e)
                    }
                }
        } catch (e: Exception) {
            Log.e(TAG, "Failed listenForRealtimeGroupUpdates", e)
            null
        }
    }

    private var notificationListenerRegistration: ListenerRegistration? = null

    suspend fun sendGroupActivityNotification(
        group: Group,
        title: String,
        body: String,
        requestId: String? = null,
        targetEmail: String? = null,
        targetName: String? = null,
        requestType: String? = null,
        targetId: String? = null,
        payloadJson: String? = null,
        push: Boolean = true
    ) {
        val user = auth?.currentUser ?: return
        val db = firestore ?: return
        val senderUid = user.uid

        // Approval requests are addressed to a specific approver (ownerEmail);
        // only that member hears about them. Routine activity stays a broadcast.
        val isAddressed = !targetEmail.isNullOrBlank()
        val recipientUids: MutableSet<String> = if (isAddressed) {
            mutableSetOf()
        } else {
            group.memberUids.filter { it != senderUid }.distinct().toMutableSet()
        }

        // 1. Fetch group from cloud to get updated memberUids if local is empty
        if (!isAddressed) {
            try {
                val globalGroupDoc = db.collection("groups").document(group.id).get().await()
                if (globalGroupDoc.exists()) {
                    val cloudGroup = globalGroupDoc.toObject(Group::class.java)
                    if (cloudGroup != null) {
                        recipientUids.addAll(cloudGroup.memberUids.filter { it != senderUid })
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed fetching cloud group for member UIDs", e)
            }
        }

        // 2. Resolve UIDs by member emails or targetEmail
        val candidateEmails = (group.memberEmails + listOfNotNull(targetEmail))
            .filter { it.isNotBlank() && !it.equals(user.email, ignoreCase = true) }
            .distinct()

        for (email in candidateEmails) {
            try {
                val userDocs = db.collection("users")
                    .whereEqualTo("email", email.lowercase().trim())
                    .get()
                    .await()
                for (uDoc in userDocs.documents) {
                    if (uDoc.id != senderUid) {
                        recipientUids.add(uDoc.id)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed resolving user by email: $email", e)
            }
        }

        // 3. Resolve UIDs by name — always needed for an addressed request whose
        //    email lookup came up empty.
        val candidateNames = (group.members + listOfNotNull(targetName, group.createdBy))
            .filter { it.isNotBlank() && !it.equals("You", ignoreCase = true) && !it.equals(user.displayName, ignoreCase = true) }
            .distinct()

        if (recipientUids.isEmpty() && !(isAddressed && targetEmail.isNullOrBlank())) {
            for (name in candidateNames) {
                try {
                    val userDocs = db.collection("users")
                        .whereEqualTo("displayName", name)
                        .get()
                        .await()
                    for (uDoc in userDocs.documents) {
                        if (uDoc.id != senderUid) {
                            recipientUids.add(uDoc.id)
                        }
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Failed resolving user by name: $name", e)
                }
            }
        }

        if (recipientUids.isEmpty()) return

        for (targetUid in recipientUids) {
            try {
                val notificationData = mutableMapOf<String, Any>(
                    "title" to title,
                    "body" to body,
                    "senderUid" to senderUid,
                    "senderName" to (user.displayName?.ifBlank { null } ?: user.email?.substringBefore("@") ?: "A group member"),
                    "groupId" to group.id,
                    "groupName" to group.name,
                    "timestamp" to System.currentTimeMillis()
                )
                if (!requestId.isNullOrBlank()) {
                    notificationData["requestId"] = requestId
                    if (!requestType.isNullOrBlank()) notificationData["requestType"] = requestType
                    if (!targetId.isNullOrBlank()) notificationData["targetId"] = targetId
                    if (!payloadJson.isNullOrBlank()) notificationData["payloadJson"] = payloadJson
                    if (!targetName.isNullOrBlank()) notificationData["ownerName"] = targetName
                    if (!targetEmail.isNullOrBlank()) notificationData["ownerEmail"] = targetEmail
                }
                db.collection("users")
                    .document(targetUid)
                    .collection("incoming_notifications")
                    .add(notificationData)
                    .await()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to send notification doc to user $targetUid", e)
            }
        }

        // Push via the Vercel relay only when the event actually requires someone's
        // attention (approval flows). Routine activity stays in the in-app hub.
        if (push) {
            // The sender's Firebase ID token authorizes the request and the relay
            // (not this APK) holds the OneSignal REST key.
            sendOneSignalPushNotification(recipientUids, title, body, group.id)
        }
    }

    /** Vercel serverless function that verifies the caller's Firebase ID token and
     *  forwards the push to OneSignal — the REST API key never ships in the APK. */
    private const val PUSH_RELAY_URL = "https://splitupfin.vercel.app/api/notify"

    private fun sendOneSignalPushNotification(
        targetUids: Collection<String>,
        title: String,
        body: String,
        groupId: String
    ) {
        if (targetUids.isEmpty()) return
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val idToken = try {
                    auth?.currentUser?.getIdToken(false)?.await()?.token
                } catch (e: Exception) {
                    Log.w(TAG, "Push relay skipped: no valid Firebase ID token (signed out?)", e)
                    null
                }
                if (idToken.isNullOrBlank()) {
                    Log.w(TAG, "Push relay skipped: sender is not signed in")
                    return@launch
                }

                val url = java.net.URL(PUSH_RELAY_URL)
                val conn = url.openConnection() as java.net.HttpURLConnection
                conn.requestMethod = "POST"
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.setRequestProperty("Authorization", "Bearer $idToken")
                conn.doOutput = true

                val uidsJsonArray = targetUids.joinToString(prefix = "[", postfix = "]") { "\"$it\"" }
                val cleanTitle = title.replace("\"", "\\\"").replace("\n", " ")
                val cleanBody = body.replace("\"", "\\\"").replace("\n", " ")
                val jsonPayload = """
                    {
                      "title": "$cleanTitle",
                      "body": "$cleanBody",
                      "targetUids": $uidsJsonArray,
                      "groupId": "$groupId"
                    }
                """.trimIndent()

                conn.outputStream.use { os ->
                    val input = jsonPayload.toByteArray(Charsets.UTF_8)
                    os.write(input, 0, input.size)
                }

                val responseCode = conn.responseCode
                if (responseCode !in 200..299) {
                    val err = try { conn.errorStream?.bufferedReader()?.use { it.readText() }?.take(300) } catch (_: Exception) { null }
                    Log.e(TAG, "Push relay rejected notification: HTTP $responseCode $err")
                } else {
                    Log.d(TAG, "Push relay accepted notification: HTTP $responseCode")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed sending push via relay", e)
            }
        }
    }

    fun stopListeningForIncomingNotifications() {
        notificationListenerRegistration?.remove()
        notificationListenerRegistration = null
    }

    fun startListeningForIncomingNotifications(context: Context) {
        val user = auth?.currentUser ?: return
        val db = firestore ?: return

        val dao = com.finance.splitup.data.db.AppDatabase.getDatabase(context).financeDao()
        val repository = com.finance.splitup.data.repository.OfflineFirstFinanceRepository(dao)

        notificationListenerRegistration?.remove()
        notificationListenerRegistration = db.collection("users")
            .document(user.uid)
            .collection("incoming_notifications")
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null || snapshot.isEmpty) return@addSnapshotListener

                for (doc in snapshot.documents) {
                    val title = doc.getString("title") ?: "Group Update 💸"
                    val body = doc.getString("body") ?: "A new update was made in your group."
                    val senderUid = doc.getString("senderUid")
                    val requestId = doc.getString("requestId")

                    if (senderUid != user.uid) {
                        if (!requestId.isNullOrBlank()) {
                            val groupId = doc.getString("groupId") ?: ""
                            val groupName = doc.getString("groupName") ?: ""
                            val requestType = doc.getString("requestType") ?: "EXPENSE_EDIT"
                            val targetId = doc.getString("targetId") ?: ""
                            val payloadJson = doc.getString("payloadJson") ?: ""
                            val requestedBy = doc.getString("senderName") ?: "A group member"
                            val ownerName = doc.getString("ownerName") ?: (user.displayName ?: "You")
                            val ownerEmail = doc.getString("ownerEmail") ?: (user.email ?: "")

                            val req = com.finance.splitup.data.db.GroupApprovalRequestEntity(
                                id = requestId,
                                groupId = groupId,
                                groupName = groupName,
                                targetId = targetId,
                                requestType = requestType,
                                requestedBy = requestedBy,
                                requestedByEmail = "",
                                ownerName = ownerName,
                                ownerEmail = ownerEmail,
                                payloadJson = payloadJson,
                                status = "PENDING",
                                timestamp = doc.getLong("timestamp") ?: System.currentTimeMillis()
                            )

                            CoroutineScope(Dispatchers.IO).launch {
                                // Only the addressed approver gets a card in their inbox;
                                // other members would otherwise hold a request they can
                                // never act on.
                                val isAddressee = ownerEmail.equals(user.email ?: "", ignoreCase = true) ||
                                        ownerName.equals(user.displayName ?: "", ignoreCase = true) ||
                                        ownerName.equals("you", ignoreCase = true)
                                if (isAddressee) {
                                    try {
                                        repository.upsertApprovalRequest(req)
                                    } catch (e: Exception) {
                                        Log.e(TAG, "Failed saving incoming approval request to local DB", e)
                                    }
                                }
                                showSystemNotification(context, title, body, requestId, groupId)
                            }
                        }
                    }

                    doc.reference.delete()
                }
            }
    }

    private fun showSystemNotification(context: Context, title: String, body: String, requestId: String? = null, groupId: String? = null) {
        val hasPermission = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            androidx.core.content.ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        } else true

        if (!hasPermission) return

        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
        if (notificationManager != null) {
            val channel = android.app.NotificationChannel(
                SplitUpMessagingService.CHANNEL_ID,
                "Group & Cloud Notifications",
                android.app.NotificationManager.IMPORTANCE_DEFAULT
            ).apply { description = "Instant notifications for group expenses and updates" }
            notificationManager.createNotificationChannel(channel)
        }

        val intent = android.content.Intent(context, com.finance.splitup.MainActivity::class.java).apply {
            flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP
            // Deep-link the tap when we know the group (approval requests and
            // group activity otherwise just opened the app's current screen).
            if (!groupId.isNullOrBlank()) {
                putExtra("extra_target_screen", "group_detail")
                putExtra("extra_group_id", groupId)
            }
        }
        val pendingIntent = android.app.PendingIntent.getActivity(
            context,
            System.currentTimeMillis().toInt(),
            intent,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
        )

        // Full-millisecond ID masked positive — the old "millis % 10000" wrapped
        // every ~10 s, so two pushes arriving close together replaced each other.
        val notificationId = (System.currentTimeMillis() and 0x7FFFFFFF).toInt()

        val builder = androidx.core.app.NotificationCompat.Builder(context, SplitUpMessagingService.CHANNEL_ID)
            .setSmallIcon(com.finance.splitup.R.mipmap.ic_launcher_round)
            .setLargeIcon(android.graphics.BitmapFactory.decodeResource(context.resources, com.finance.splitup.R.mipmap.ic_launcher_round))
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setPriority(androidx.core.app.NotificationCompat.PRIORITY_HIGH)

        if (!requestId.isNullOrBlank()) {
            val approveIntent = android.content.Intent(context, NotificationActionReceiver::class.java).apply {
                action = "ACTION_APPROVE_REQUEST"
                putExtra("request_id", requestId)
                putExtra("notification_id", notificationId)
            }
            val approvePendingIntent = android.app.PendingIntent.getBroadcast(
                context,
                (System.currentTimeMillis() + 1).toInt(),
                approveIntent,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(android.R.drawable.ic_input_add, "Approve", approvePendingIntent)

            val declineIntent = android.content.Intent(context, NotificationActionReceiver::class.java).apply {
                action = "ACTION_DECLINE_REQUEST"
                putExtra("request_id", requestId)
                putExtra("notification_id", notificationId)
            }
            val declinePendingIntent = android.app.PendingIntent.getBroadcast(
                context,
                (System.currentTimeMillis() + 2).toInt(),
                declineIntent,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(android.R.drawable.ic_delete, "Decline", declinePendingIntent)
        }

        try {
            @android.annotation.SuppressLint("MissingPermission")
            androidx.core.app.NotificationManagerCompat.from(context).notify(notificationId, builder.build())
        } catch (e: Exception) {
            Log.e(TAG, "Failed to show system notification", e)
        }
    }
}
