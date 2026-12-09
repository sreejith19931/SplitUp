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
    internal const val SYNC_TIMEOUT_MS = 15_000L

    /** Resolved (approved/rejected/failed) approval-request rows are dropped
     *  from the local DB one day after their decision so the table cannot
     *  grow without bound. */
    internal const val HOUSEKEEPING_KEEP_MS = 24L * 60 * 60 * 1000
    internal const val ACTIVITY_LOG_CATCHUP_LIMIT = 100L
    private const val PREFS_NAME = "splitup_sync_prefs"
    private const val KEY_LAST_SYNCED_AT = "last_synced_at"
    // Full-fetch safety net: legacy rows with updatedAt == 0 never match the
    // delta query, so a full download used to run after EVERY quiet delta
    // sync. Cap it at one per 6 hours; an empty delta otherwise means done.
    private const val KEY_LAST_FULL_FETCH_AT = "last_full_fetch_at"
    private const val FULL_FETCH_MIN_INTERVAL_MS = 6L * 60 * 60 * 1000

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

    internal val firestore: FirebaseFirestore?
        get() = try { FirebaseFirestore.getInstance() } catch (e: Exception) { Log.e(TAG, "Failed to get Firestore instance", e); null }

    internal val auth: FirebaseAuth?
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

    /** Pure LWW merge used by [fetchGroupExpensesFromSubcollection]: the
     *  subcollection is authoritative, but the group doc's mirrored list can
     *  be NEWER when a push wrote the doc and the subcollection write failed.
     *  Tombstoned ids never come back from either side. */
    internal fun mergeFetchedGroupExpenses(
        subcollExpenses: List<GroupExpense>,
        docExpenses: List<GroupExpense>,
        tombstones: List<String>
    ): List<GroupExpense> {
        val tomb = tombstones.toSet()
        val byId = LinkedHashMap<String, GroupExpense>()
        for (exp in subcollExpenses) {
            if (exp.id in tomb) continue
            byId[exp.id] = exp
        }
        for (docExp in docExpenses) {
            if (docExp.id in tomb) continue
            val existing = byId[docExp.id]
            byId[docExp.id] = if (existing == null || docExp.updatedAt > existing.updatedAt) docExp else existing
        }
        return byId.values.toList()
    }

    suspend fun fetchGroupExpensesFromSubcollection(db: FirebaseFirestore, grp: Group): Group {
        return try {
            val subcollDocs = db.collection("groups").document(grp.id).collection("expenses").get().await()
            if (!subcollDocs.isEmpty) {
                val subcollExpenses = subcollDocs.documents.mapNotNull { doc ->
                    runCatching { doc.toObject(GroupExpense::class.java) }.getOrNull()
                }
                // MERGE with the group doc's mirrored expense list instead of
                // replacing it. The mirror can be NEWER than the subcollection
                // when a push wrote the doc but the subcollection merge failed
                // (or hasn't run yet) — replacing wholesale silently dropped
                // those edits from every fetching device.
                val byId = LinkedHashMap<String, GroupExpense>()
                for (exp in mergeFetchedGroupExpenses(subcollExpenses, grp.expenses, grp.deletedExpenseIds)) {
                    byId[exp.id] = exp
                }
                grp.copy(expenses = byId.values.toList())
            } else {
                grp
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to fetch group expenses subcollection for ${grp.id}", e)
            grp
        }
    }

    /**
     * Restores group documents (own subcollection, shared-by-uid,
     * shared-by-email) into Room and purges locally-tombstoned groups.
     * Split out of [fetchAllUserDataFromCloud] — this is the largest chunk
     * of the fetch flow; it owns the group-level LWW skip logic.
     */
    private suspend fun restoreGroupsFromCloud(
        db: FirebaseFirestore,
        userRef: com.google.firebase.firestore.DocumentReference,
        uid: String,
        userNameIn: String?,
        email: String?,
        deletedGroupIds: Set<String>,
        lastSyncedAt: Long,
        fullFetchAllowed: Boolean,
        repository: FinanceRepository
    ) {
        val userName = userNameIn ?: email?.substringBefore("@") ?: ""
        var groupDocs = if (lastSyncedAt > 0) {
                val query = userRef.collection("groups").whereGreaterThan("updatedAt", lastSyncedAt).get().await()
                if (query.isEmpty && fullFetchAllowed) userRef.collection("groups").get().await() else query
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
                        // A THROWN read is a network failure, not proof of deletion.
                        // Treating it as "gone" once tombstoned Saturday Plan on a
                        // flaky connection and erased the group for every device.
                        // Keep the link and the local group; the next sync retries.
                        Log.w(TAG, "Global-doc read for $groupId failed transiently — skipping, no tombstone", e)
                        null
                    }
                    if (globalDoc == null) {
                        continue
                    }
                    if (!globalDoc.exists()) {
                        // Read succeeded AND confirmed absence — only now is a
                        // tombstone justified. deletedBy records the erasing
                        // account so the tombstone stays deletable by its
                        // creator under the rules.
                        val uidForTombstone = auth?.currentUser?.uid
                        try {
                            val tombstoneData = mutableMapOf<String, Any>(
                                "deletedAt" to System.currentTimeMillis()
                            )
                            if (uidForTombstone != null) tombstoneData["deletedBy"] = uidForTombstone
                            db.collection("deleted_groups").document(groupId)
                                .set(tombstoneData)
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
                                    // Field-level update, not a full-doc set: the
                                    // joining member's copy may be stale, and a
                                    // full overwrite could clobber concurrent
                                    // edits by other members. arrayUnion for the
                                    // uid list is race-safe; members is replaced
                                    // only when membership actually changed.
                                    val updates = mutableMapOf<String, Any>(
                                        "memberUids" to com.google.firebase.firestore.FieldValue.arrayUnion(uid),
                                        "updatedAt" to System.currentTimeMillis()
                                    )
                                    if (updatedMembers != grpWithSubcoll.members) {
                                        updates["members"] = updatedMembers
                                    }
                                    if (updatedPending != grpWithSubcoll.pendingMembers) {
                                        updates["pendingMembers"] = updatedPending
                                    }
                                    db.collection("groups").document(grpWithSubcoll.id).update(updates).await()
                                    repository.insertGroupClean(grpWithSubcoll.copy(memberUids = updatedUids, members = updatedMembers, pendingMembers = updatedPending))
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
                if (isTombstoned) {
                    Log.w(TAG, "Tombstoned group found on phone: ID=$id, Name=${group.name}")
                    repository.deleteGroup(id)
                    continue
                }
                if (!isInCloud && !group.name.isBlank() && !isStillDirty) {
                    // The list queries can lag (eventual consistency) or have
                    // transiently missed this group. Before destroying local
                    // data, confirm absence with a direct single-doc read:
                    // only a SUCCESSFUL read proving absence deletes locally.
                    val direct = try {
                        db.collection("groups").document(id).get().await()
                    } catch (e: Exception) {
                        Log.w(TAG, "Direct read for group $id failed transiently — keeping local copy", e)
                        null
                    }
                    if (direct == null) continue
                    if (direct.exists()) {
                        Log.d(TAG, "Group $id actually still in cloud (query lag) — keeping")
                        continue
                    }
                    Log.w(TAG, "Mismatch / orphan group confirmed on phone: ID=$id, Name=${group.name}")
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
                val lastFullFetchAt = prefs?.getLong(KEY_LAST_FULL_FETCH_AT, 0L) ?: 0L
                val fullFetchAllowed = System.currentTimeMillis() - lastFullFetchAt > FULL_FETCH_MIN_INTERVAL_MS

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
                var fullFetchRan = lastSyncedAt == 0L
                var expenseDocs = if (lastSyncedAt > 0) {
                    val query = userRef.collection("expenses").whereGreaterThan("updatedAt", lastSyncedAt).get().await()
                    if (query.isEmpty && fullFetchAllowed) {
                        // Legacy rows with updatedAt == 0 need the periodic full
                        // sweep; remember it so quiet syncs stay delta-only.
                        fullFetchRan = true
                        userRef.collection("expenses").get().await()
                    } else query
                } else {
                    userRef.collection("expenses").get().await()
                }
                if (fullFetchRan) {
                    prefs?.edit()?.putLong(KEY_LAST_FULL_FETCH_AT, System.currentTimeMillis())?.apply()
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
                    if (query.isEmpty && fullFetchAllowed) userRef.collection("incomes").get().await() else query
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
                    if (query.isEmpty && fullFetchAllowed) userRef.collection("investments").get().await() else query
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
                    if (query.isEmpty && fullFetchAllowed) userRef.collection("recurring_expenses").get().await() else query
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

                // Restore Groups (split out — the largest chunk of the fetch)
                restoreGroupsFromCloud(
                    db = db, userRef = userRef, uid = uid,
                    userNameIn = user.displayName?.ifBlank { null } ?: user.email?.substringBefore("@"),
                    email = user.email?.lowercase(),
                    deletedGroupIds = getDeletedGroupIds(db),
                    lastSyncedAt = lastSyncedAt,
                    fullFetchAllowed = fullFetchAllowed,
                    repository = repository
                )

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

                CloudSyncApprovals.fetchApprovalRequestsFromCloud(repository, context)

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

                val subcollRef = db.collection("groups").document(group.id).collection("expenses")
                // Read the subcollection BEFORE writing any doc: the merged
                // expense list (local mirror + remote-only adoptions, minus
                // tombstones) becomes what we push to BOTH the group doc and
                // the user subcollection doc, so the doc mirror can never lag
                // the subcollection.
                var mergedExpenses: List<GroupExpense>? = null
                try {
                    val existingDocs = subcollRef.get().await()
                    val tombstones = group.deletedExpenseIds.toSet()
                    val mergedById = LinkedHashMap<String, com.google.firebase.firestore.DocumentReference>()
                    val remoteExpenseById = LinkedHashMap<String, GroupExpense>()
                    for (doc in existingDocs.documents) {
                        mergedById[doc.id] = doc.reference
                        runCatching { doc.toObject(GroupExpense::class.java) }
                            .getOrNull()
                            ?.let { remoteExpenseById[it.id] = it }
                    }

                    val finalExpenses = LinkedHashMap<String, GroupExpense>()
                    for (exp in processedExpenses) {
                        if (exp.id in tombstones) continue  // never re-add locally-tombstoned rows
                        val remote = remoteExpenseById[exp.id]
                        finalExpenses[exp.id] = if (remote != null && exp.updatedAt > 0 && remote.updatedAt > exp.updatedAt) remote else exp
                    }
                    var adoptedCount = 0
                    for ((id, _) in mergedById) {
                        if (finalExpenses.containsKey(id)) continue
                        val remote = remoteExpenseById[id]
                        when {
                            tombstones.contains(id) -> {
                                mergedById[id]?.delete()?.await()
                            }
                            remote == null -> {
                                mergedById[id]?.delete()?.await() // unreadable doc — don't leave it behind
                            }
                            else -> {
                                finalExpenses[id] = remote
                                adoptedCount++
                            }
                        }
                    }
                    mergedExpenses = finalExpenses.values.toList()
                    if (adoptedCount > 0) {
                        Log.d(TAG, "Adopted $adoptedCount remote-only expense(s) in ${group.id}")
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Subcollection merge read failed for ${group.id}; falling back to local mirror", e)
                }

                val updatedGroup = run {
                    var g = group.copy(
                        memberUids = uids.toList(),
                        memberEmails = emails,
                        members = updatedMembers,
                        expenses = mergedExpenses ?: processedExpenses,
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

                // One atomic batch: the user's subcollection link and the global
                // group doc appear together (or not at all). Writing the user doc
                // first left a window where a fetch saw the user link without a
                // global doc and tombstoned the group as "deleted" — destroying
                // a group that was mid-creation.
                val batch = db.batch()
                if (isUserMemberOrPending) {
                    batch.set(
                        db.collection("users").document(user.uid).collection("groups").document(updatedGroup.id),
                        updatedGroup
                    )
                } else {
                    batch.delete(db.collection("users").document(user.uid).collection("groups").document(updatedGroup.id))
                }
                batch.set(db.collection("groups").document(updatedGroup.id), updatedGroup)
                batch.commit().await()

                // Push the merged list into the subcollection; same-id conflicts
                // keep the newer updatedAt (see the merge above), remote-only
                // docs were already adopted.
                try {
                    val tombstones = updatedGroup.deletedExpenseIds.toSet()
                    for (exp in mergedExpenses ?: processedExpenses) {
                        if (exp.id in tombstones) continue
                        subcollRef.document(exp.id).set(exp).await()
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Subcollection write failed for ${group.id}", e)
                }

                // The local Room mirror keeps the merged list so this device
                // keeps adopted expenses too.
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
}
