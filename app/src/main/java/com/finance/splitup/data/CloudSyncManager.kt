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

    /** Lightweight single-document calls (profile, lookup, token). */
    internal const val SYNC_TIMEOUT_MS = 15_000L
    /** Push/fetch of a whole account: many queries on a slow network. */
    internal const val SYNC_TIMEOUT_LONG_MS = 90_000L

    /** Resolved (approved/rejected/failed) approval-request rows are dropped
     *  from the local DB one day after their decision so the table cannot
     *  grow without bound. */
    internal const val HOUSEKEEPING_KEEP_MS = 24L * 60 * 60 * 1000
    internal const val ACTIVITY_LOG_CATCHUP_LIMIT = 100L
    private const val KEY_LAST_SYNCED_AT = "last_synced_at"
    // Full-fetch safety net: legacy rows with updatedAt == 0 never match the
    // delta query, so a full download used to run after EVERY quiet delta
    // sync. Cap it at one per 6 hours; an empty delta otherwise means done.
    private const val KEY_LAST_FULL_FETCH_AT = "last_full_fetch_at"
    private const val FULL_FETCH_MIN_INTERVAL_MS = 6L * 60 * 60 * 1000

    @Volatile
    private var firestoreConfigured = false

    /**
     * Applies the persistent-cache setting. Call this before ANY other Firestore
     * use in the process: Firestore rejects settings changes once it has
     * started. The old call sat in this object's `init`, so it ran after the
     * ViewModel had already started Firestore and threw at every app start.
     * The Application class calls it first, and repeat calls are ignored.
     */
    fun configureFirestore() {
        if (firestoreConfigured) return
        firestoreConfigured = true
        try {
            val db = FirebaseFirestore.getInstance()
            db.firestoreSettings = com.google.firebase.firestore.firestoreSettings {
                setLocalCacheSettings(com.google.firebase.firestore.PersistentCacheSettings.newBuilder().build())
            }
            AppLog.i(TAG, "Firestore settings applied (persistent cache)")
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed to initialize Firestore cache settings", e)
        }
    }

    private val _syncStatus = MutableStateFlow(SyncStatus.SYNCED)
    val syncStatus: StateFlow<SyncStatus> = _syncStatus.asStateFlow()

    private val _lastSyncTimestamp = MutableStateFlow("Just Now")
    val lastSyncTimestamp: StateFlow<String> = _lastSyncTimestamp.asStateFlow()

    internal val firestore: FirebaseFirestore?
        get() = try { FirebaseFirestore.getInstance() } catch (e: Exception) { AppLog.e(TAG, "Failed to get Firestore instance", e); null }

    internal val auth: FirebaseAuth?
        get() = try { FirebaseAuth.getInstance() } catch (e: Exception) { AppLog.e(TAG, "Failed to get FirebaseAuth instance", e); null }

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
            AppLog.w(TAG, "Failed to update user_lookup for $e", e2)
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
     * A PERMISSION_DENIED read of a group this account still links to means the
     * owner removed this account: R53/R54 only let current members read the
     * group document. Network faults are NOT revocation and keep the local copy.
     */
    internal fun isAccessRevoked(error: Throwable?): Boolean =
        (error as? com.google.firebase.firestore.FirebaseFirestoreException)?.code ==
            com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED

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
        // One row is "me": the first row whose text is my display name, else the
        // legacy "You" row. A case-folded name check gave BOTH rows my address
        // when two accounts shared a name, and the invite row then looked like
        // the creator (two-phone QA, 11 Dec).
        val selfIdx = orderedNames.indexOfFirst { it.trim() == selfName.trim() }
            .takeIf { it >= 0 }
            ?: orderedNames.indexOfFirst { it.equals("You", ignoreCase = true) }
        val positionalUsable = oldAligned.size == orderedNames.size &&
                (selfIdx < 0 || selfEmail.isNullOrBlank() ||
                        oldAligned.getOrNull(selfIdx) == selfEmail.lowercase().trim())
        if (positionalUsable) return oldAligned

        val nameToEmail = mutableMapOf<String, String>()
        try {
            // R54: read only lookup documents we already know by email, never the
            // whole users collection. Two accounts can carry the same display
            // name; a shared name resolves to no address.
            val byName = mutableMapOf<String, MutableSet<String>>()
            val knownEmails = (oldAligned.filter { it.contains('@') } + listOfNotNull(selfEmail?.lowercase()?.trim()))
                .filter { it.isNotBlank() }.distinct()
            for (em in knownEmails) {
                val doc = try {
                    db.collection("user_lookup").document(em).get().await()
                } catch (_: Exception) { null }
                if (doc == null || !doc.exists()) continue
                val nm = doc.getString("name")?.trim()?.lowercase() ?: continue
                byName.getOrPut(nm) { mutableSetOf() }.add(em)
            }
            byName.forEach { (nm, addresses) -> if (addresses.size == 1) nameToEmail[nm] = addresses.first() }
        } catch (e: Exception) {
            AppLog.w(TAG, "Failed to load lookup directory for member email alignment", e)
        }
        val selfEmailLower = selfEmail?.lowercase()?.trim()
        // A name that two rows of THIS group share cannot be resolved from the
        // directory: the answer would give both rows one address, which made the
        // invite row look like the creator (two-phone QA, 11 Dec).
        val sharedHere = orderedNames.map { it.trim().lowercase() }
            .groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        return orderedNames.mapIndexed { idx, name ->
            val key = name.trim().lowercase()
            when {
                selfEmailLower != null && idx == selfIdx -> selfEmailLower
                key in sharedHere -> oldAligned.getOrNull(idx)?.takeIf { oldAligned.size == orderedNames.size } ?: ""
                else -> nameToEmail[key]
                        ?: oldAligned.getOrNull(idx)?.takeIf { oldAligned.size == orderedNames.size }
                        ?: ""
            }
        }
    }

    /** Deletes one receipt image. A missing file is not an error: the goal is
     *  that no photo outlives its row. */
    suspend fun deleteReceiptImage(storagePath: String) {
        try {
            withTimeout(SYNC_TIMEOUT_MS) {
                FirebaseStorage.getInstance().reference.child(storagePath).delete().await()
            }
        } catch (e: Exception) {
            AppLog.w(TAG, "Receipt image not deleted (missing or offline): $storagePath", e)
        }
    }

    /** Deletes every receipt image under one folder (a group, or an account).
     *  Storage has no folder delete, so the folder is listed and each file is
     *  removed. */
    suspend fun deleteReceiptFolder(folderPath: String) {
        try {
            withTimeout(SYNC_TIMEOUT_MS * 2) {
                val listing = FirebaseStorage.getInstance().reference.child(folderPath).listAll().await()
                for (item in listing.items) {
                    try {
                        item.delete().await()
                    } catch (e: Exception) {
                        AppLog.w(TAG, "Receipt image not deleted: ${item.path}", e)
                    }
                }
            }
        } catch (e: Exception) {
            AppLog.w(TAG, "Receipt folder could not be listed: $folderPath", e)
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
            // M9: stamp the uploader so storage rules allow only that account
            // (or the group owner) to replace or delete this receipt later.
            val uploaderUid = try {
                com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid
            } catch (_: Exception) {
                null
            }
            val metadata = com.google.firebase.storage.StorageMetadata.Builder()
                .apply { if (!uploaderUid.isNullOrBlank()) setCustomMetadata("uploadedBy", uploaderUid) }
                .build()
            storageRef.putFile(fileUri, metadata).await()
            val downloadUrl = storageRef.downloadUrl.await()
            downloadUrl.toString()
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed uploadReceiptImageToStorage: $storagePath", e)
            null
        }
    }

    /** Pure LWW merge used by [fetchGroupExpensesFromSubcollection]: the
     *  subcollection is authoritative, but the group doc's mirrored list can
     *  be NEWER when a push wrote the doc and the subcollection write failed.
     *  Tombstoned ids never come back from either side. */
    /**
     * Gap #45: the push decision "does this account belong in this group" is now
     * a pure function with tests instead of an inline expression.
     */
    internal fun isUserMemberOrPending(
        group: Group,
        uid: String,
        email: String?,
        displayName: String?
    ): Boolean {
        val emailLower = email?.lowercase()?.trim().orEmpty()
        val userName = displayName?.ifBlank { null } ?: emailLower.substringBefore("@")
        // R17: a literal "You" row only means the local account in an old
        // addressless group. With real account data present, another account's
        // "You" row must never make this account look like a member.
        val anonymousLegacy = group.ownerEmail.isBlank() &&
            group.memberEmails.none { it.contains('@') } &&
            group.memberUids.none { it.isNotBlank() } &&
            group.memberAccounts.isEmpty()
        fun matches(value: String): Boolean =
            (anonymousLegacy && value.equals("You", ignoreCase = true)) ||
                (userName.isNotBlank() && value.equals(userName, ignoreCase = true)) ||
                (emailLower.isNotBlank() && value.equals(emailLower, ignoreCase = true)) ||
                (emailLower.isNotBlank() && value.equals(emailLower.substringBefore("@"), ignoreCase = true))

        if (uid.isNotBlank() && group.memberAccounts.any { it.uid.trim() == uid.trim() }) return true
        if (emailLower.isNotBlank() && group.memberEmails.any { it.equals(emailLower, ignoreCase = true) }) return true
        if (group.members.any(::matches)) return true
        if (group.pendingMembers.any(::matches)) return true
        return group.createdBy.isNotBlank() && matches(group.createdBy)
    }

    /** Gap #21: a merge that kept one of two conflicting edits tells the user. */
    val mergeNotices = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 8)

    /**
     * Titles of expenses that exist on both sides with the same id, a different
     * value and a different timestamp — that is two devices editing one row.
     */
    internal fun conflictingExpenseTitles(
        first: List<GroupExpense>,
        second: List<GroupExpense>
    ): List<String> {
        val byId = second.associateBy { it.id }
        return first.mapNotNull { expense ->
            val other = byId[expense.id] ?: return@mapNotNull null
            val bothEdited = expense.updatedAt > 0L && other.updatedAt > 0L &&
                expense.updatedAt != other.updatedAt
            val different = expense.amount != other.amount || expense.title != other.title
            if (bothEdited && different) expense.title else null
        }
    }

    /**
     * Gap #22: a phone with a clock in the future would win every last-write-wins
     * merge. Any timestamp more than [maxAheadMs] ahead of now is pulled back.
     */
    internal fun clampUpdatedAt(
        timestamp: Long,
        now: Long = CloudClock.now(),
        maxAheadMs: Long = SyncTime.MAX_AHEAD_MS
    ): Long = SyncTime.clamp(timestamp, now, maxAheadMs)

    /**
     * Measures the distance between the phone clock and the server clock.
     *
     * The doc is stamped by the server, so reading it back gives the server
     * time. A phone that is slow then no longer loses every merge, and a phone
     * that is fast no longer wins every merge.
     */
    private suspend fun measureServerClock(uid: String, db: com.google.firebase.firestore.FirebaseFirestore) {
        try {
            withTimeout(SYNC_TIMEOUT_MS) {
                val ref = db.collection("users").document(uid)
                    .collection("sync_clock").document("clock")
                val localBefore = System.currentTimeMillis()
                ref.set(
                    mapOf("at" to com.google.firebase.firestore.FieldValue.serverTimestamp())
                ).await()
                val snapshot = ref.get(com.google.firebase.firestore.Source.SERVER).await()
                val serverAt = snapshot.getTimestamp(
                    "at",
                    com.google.firebase.firestore.DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                )
                if (serverAt != null) {
                    CloudClock.observeServerTime(serverAt.toDate().time, localBefore)
                }
            }
        } catch (e: Exception) {
            AppLog.w(TAG, "Could not measure the server clock", e)
        }
    }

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

    /**
     * Builds the group document that a push may write.
     *
     * A push can ADD data but must never REMOVE it. Expenses are unioned with
     * the cloud copy (a shared expense is removed only through a tombstone, and
     * the newest copy wins on conflict). Membership lists are copied from the
     * cloud only when the local list is empty, because a non-empty local list is
     * the result of a deliberate member removal. Without this, a stale or empty
     * local mirror (fresh install, failed pull, guest transfer) overwrote the
     * shared document and erased other members' expenses and membership.
     */
    internal suspend fun mergeGroupForPush(
        db: FirebaseFirestore,
        local: Group,
        cloud: Group?,
        selfName: String,
        selfEmail: String?
    ): Group {
        val merged = mergeGroupForPushCore(local, cloud, selfName, selfEmail)
        val aligned = buildAlignedMemberEmails(
            db,
            merged.members + merged.pendingMembers,
            merged.memberEmails,
            selfName,
            selfEmail
        )
        // An unresolved name must not blank an email that was already known, but
        // a positional fallback is only safe when both lists have the same size.
        val emails = if (aligned.size == merged.memberEmails.size) {
            aligned.mapIndexed { idx, mail -> mail.ifBlank { merged.memberEmails.getOrNull(idx).orEmpty() } }
        } else {
            aligned
        }
        return merged.copy(
            memberEmails = emails,
            // A push may add account ids but never drop one phone wrote, except
            // for accounts that a removal tombstone names (R18).
            memberAccounts = mergeMemberAccounts(
                local.memberAccounts,
                cloud?.memberAccounts.orEmpty(),
                merged.removedMemberKeys
            )
        )
    }

    /**
     * The account ids of both copies, one entry per account. An entry with an id
     * beats the same person without one, so a name that was mapped on either
     * phone stays mapped.
     */
    internal fun mergeMemberAccounts(
        local: List<GroupMember>,
        cloud: List<GroupMember>,
        removedKeys: List<String> = emptyList()
    ): List<GroupMember> {
        val removed = removedKeys.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        fun gone(account: GroupMember): Boolean = removed.isNotEmpty() && (
            account.uid.trim().lowercase() in removed ||
                account.email.trim().lowercase() in removed ||
                account.name.trim().lowercase() in removed
            )
        val both = (local + cloud).filterNot(::gone)
        val mapped = both.filter { it.uid.isNotBlank() }.distinctBy { it.uid }
        val mappedNames = mapped.map { it.name.trim().lowercase() }.toSet()
        val unmapped = both
            .filter { it.uid.isBlank() && it.name.isNotBlank() }
            .filterNot { it.name.trim().lowercase() in mappedNames }
            .distinctBy { it.name.trim().lowercase() }
        return mapped + unmapped
    }

    /**
     * The pure part of [mergeGroupForPush]: no database and no network, so the
     * "a push can never remove data" rules are unit tested directly.
     */
    /**
     * QA defect #3 (push half): an accepted user must never go back to pending.
     * A local pending list is cleared when the user joins, and the cloud copy may
     * still carry that row. Without this filter the push merge wrote the row back
     * and the invite banner returned after a successful join.
     */
    internal fun isSelfPendingEntry(
        entry: String,
        selfName: String?,
        selfEmail: String?,
        allowNameMatch: Boolean
    ): Boolean {
        if (entry.isBlank()) return false
        if (entry.equals("You", ignoreCase = true)) return true
        val email = selfEmail?.lowercase()?.trim().orEmpty()
        if (email.isBlank()) {
            // No email to compare: the display name is the only signal. Used only
            // by the accept path, never by the push merge.
            return allowNameMatch && !selfName.isNullOrBlank() && entry.equals(selfName, ignoreCase = true)
        }
        // With an email present, match on the email (and its local part) only. Two
        // accounts can share a display name; a name match must never decide that
        // the other person's invite is "me".
        if (entry.contains("@")) return entry.equals(email, ignoreCase = true)
        if (entry.equals(email.substringBefore("@"), ignoreCase = true)) return true
        return allowNameMatch && !selfName.isNullOrBlank() && entry.equals(selfName, ignoreCase = true)
    }

    /** Adds an accepted pending member to [members] and drops them from [pending]. */
    internal fun promotePendingMemberCore(
        members: List<String>,
        pending: List<String>,
        userName: String,
        email: String?
    ): Pair<List<String>, List<String>> {
        val isPendingHere = pending.any { isSelfPendingEntry(it, userName, email, allowNameMatch = true) }
        val newMembers = if (isPendingHere) {
            // Exact text only: a second account can carry the same name differing
            // in one letter's case, and a lowercase de-dupe folded the joined row
            // into the other account's row (QA two-phone test, 11 Dec).
            (members + userName)
                .filter { it.isNotBlank() && !it.equals("You", ignoreCase = true) }
                .distinct()
        } else members
        val newPending = pending.filterNot { isSelfPendingEntry(it, userName, email, allowNameMatch = true) }
        return newMembers to newPending
    }

    /**
     * Keeps the removals this phone knows when a cloud copy arrives.
     *
     * A stale cloud document can still hold an invite that the owner removed.
     * The pull used to insert that document as it was, so the invite came back
     * on the next sync (two-phone QA, 11 Dec).
     */
    /** True when [email] was removed from [group]; an invite link must not add it back. */
    internal fun isRemovedMember(group: Group, email: String?): Boolean {
        val me = email?.trim()?.lowercase().orEmpty()
        if (me.isBlank()) return false
        return group.removedMemberKeys.any { it.trim().lowercase() == me }
    }

    internal fun keepLocalRemovals(cloudCopy: Group, local: Group?): Group {
        if (local == null || local.removedMemberKeys.isEmpty()) return cloudCopy
        val keys = (cloudCopy.removedMemberKeys + local.removedMemberKeys)
            .map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()
        return cloudCopy.copy(removedMemberKeys = keys.takeLast(100)).prunedRemovedMembers()
    }

    internal fun mergeGroupForPushCore(
        local: Group,
        cloud: Group?,
        selfName: String? = null,
        selfEmail: String? = null
    ): Group {
        val tombstones = (local.deletedExpenseIds + (cloud?.deletedExpenseIds ?: emptyList())).distinct()
        val tomb = tombstones.toSet()
        // Removed-member tombstones, unioned like the expense ones, so a device
        // that still holds a removed invite cannot push it back to the group.
        val removedKeys = (local.removedMemberKeys + (cloud?.removedMemberKeys ?: emptyList()))
            .map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()
        // Union, not local-wins: a phone that has not pulled yet used to push
        // its stale member list and delete a member who had just joined on the
        // other phone (QA two-phone test, 11 Dec: the join was undone by the
        // next expense saved on the owner's phone). A deliberate removal is
        // recorded in removedMemberKeys and pruned at the end of this function.
        val members = (local.members + (cloud?.members ?: emptyList())).distinct()
        val pendingRaw = if (local.pendingMembers.isEmpty()) cloud?.pendingMembers ?: emptyList() else local.pendingMembers
        // Push merge: email identity only. A display-name match would delete the
        // other same-named account's pending invite from the cloud document.
        val pending = pendingRaw.filterNot { isSelfPendingEntry(it, selfName, selfEmail, allowNameMatch = false) }
        // uids stay local-wins: a removed member's uid cannot be recognised in
        // removedMemberKeys (those hold names and addresses), so a union would
        // bring a removed account back.
        val uids = if (local.memberUids.isEmpty()) cloud?.memberUids ?: emptyList() else local.memberUids
        val emails = (local.memberEmails + (cloud?.memberEmails ?: emptyList()))
            .map { it.lowercase().trim() }.filter { it.isNotEmpty() }.distinct()

        val byId = LinkedHashMap<String, GroupExpense>()
        for (exp in (cloud?.expenses ?: emptyList()) + local.expenses) {
            if (exp.id in tomb) continue
            val existing = byId[exp.id]
            byId[exp.id] = if (existing == null || exp.updatedAt >= existing.updatedAt) exp else existing
        }

        return local.copy(
            members = members,
            pendingMembers = pending,
            memberUids = uids,
            memberEmails = emails,
            expenses = byId.values.toList(),
            deletedExpenseIds = tombstones.takeLast(200),
            removedMemberKeys = removedKeys.takeLast(100)
        ).prunedRemovedMembers()
    }

    /**
     * True when no member except [uid]/[email] is left in [group].
     *
     * An empty memberEmails or memberUids array is NOT proof that a group is
     * personal: both arrays are often blank or only partly resolved. Treating a
     * blank array as "no other members" deleted shared groups when one member
     * closed their account.
     */
    internal fun hasNoOtherMembers(
        group: Group,
        uid: String,
        email: String?,
        selfNames: List<String>
    ): Boolean {
        if (group.memberUids.any { it.isNotBlank() && it != uid }) return false
        val emailLower = email?.lowercase()?.trim().orEmpty()
        if (group.memberEmails.any { it.isNotBlank() && it.lowercase().trim() != emailLower }) return false
        val selfLower = (selfNames + emailLower + emailLower.substringBefore("@"))
            .filter { it.isNotBlank() }
            .map { it.lowercase() }
            .toSet()
        return group.members.none { name ->
            name.isNotBlank() && name.lowercase() != "you" && name.lowercase() !in selfLower
        }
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
                val now = System.currentTimeMillis()
                val byId = LinkedHashMap<String, GroupExpense>()
                for (exp in mergeFetchedGroupExpenses(subcollExpenses, grp.expenses, grp.deletedExpenseIds)) {
                    // Gap #22: never let a future clock stamp win forever.
                    byId[exp.id] = exp.copy(updatedAt = clampUpdatedAt(exp.updatedAt, now))
                }
                // Gap #21: tell the user when both sides changed one expense.
                if (conflictingExpenseTitles(subcollExpenses, grp.expenses).isNotEmpty()) {
                    mergeNotices.tryEmit(
                        "Changes from another device were merged into '${grp.name}'. Check the newest expense."
                    )
                }
                grp.copy(expenses = byId.values.toList())
            } else {
                grp
            }
        } catch (e: Exception) {
            AppLog.w(TAG, "Failed to fetch group expenses subcollection for ${grp.id}", e)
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
    ): Boolean {
        var ok = true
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
                    var accessRevoked = false
                    val globalDoc = try {
                        db.collection("groups").document(groupId).get().await()
                    } catch (e: Exception) {
                        if (isAccessRevoked(e)) {
                            // The owner removed this account. The user link and the
                            // local copy are stale; drop both so the removed member
                            // no longer sees the group on this phone either.
                            accessRevoked = true
                            null
                        } else {
                            // A THROWN read is a network failure, not proof of deletion.
                            // Treating it as "gone" once tombstoned Saturday Plan on a
                            // flaky connection and erased the group for every device.
                            // Keep the link and the local group; the next sync retries.
                            ok = false
                            AppLog.w(TAG, "Global-doc read for $groupId failed transiently — skipping, no tombstone", e)
                            null
                        }
                    }
                    if (accessRevoked) {
                        AppLog.w(TAG, "Group $groupId is no longer readable for this account — removing the stale local copy")
                        runCatching { doc.reference.delete().await() }
                        repository.deleteGroup(groupId)
                        continue
                    }
                    if (globalDoc == null) {
                        continue
                    }
                    if (!globalDoc.exists()) {
                        // The shared group document is missing. NEVER write a
                        // tombstone here: a tombstone is permanent and deletes
                        // the group on every device (this erased "Saturday
                        // Plan"). A missing document can also mean a failed
                        // replication, a rules denial or another member's
                        // account deletion — none of which mean "the group was
                        // deleted". Keep the local copy and re-push it so the
                        // group heals instead of vanishing.
                        AppLog.w(TAG, "Global group doc $groupId is missing — keeping the local copy and re-pushing")
                        val localGroup = repository.getGroupById(groupId)
                            ?: runCatching { doc.toObject(Group::class.java)?.withDocumentId(doc.id) }.getOrNull()
                        if (localGroup != null && !deletedGroupIds.contains(groupId)) {
                            repository.insertGroup(localGroup)
                            syncGroupToCloud(localGroup, repository)
                        }
                        continue
                    }
                    val rawGrp = doc.toObject(Group::class.java)?.withDocumentId(doc.id)
                    if (rawGrp != null) {
                        val existingLocal = repository.getGroupById(rawGrp.id)
                        if (existingLocal != null && existingLocal.updatedAt >= rawGrp.updatedAt) {
                            continue
                        }
                        val owned = GroupOwnership.adoptMissingOwner(
                            rawGrp.keepingKnownOwner(existingLocal), uid, email, userName
                        )
                        val grp = fetchGroupExpensesFromSubcollection(db, owned)
                        // A removal made on this device must survive a pull too:
                        // carry the local tombstones over and drop the members
                        // they name, even when the cloud copy is newer.
                        val tombstonesHere = ((existingLocal?.removedMemberKeys ?: emptyList()) + grp.removedMemberKeys)
                            .map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()
                        repository.insertGroupClean(
                            grp.copy(removedMemberKeys = tombstonesHere.takeLast(100)).prunedRemovedMembers()
                        )
                    }
                } catch (e: Exception) {
                    ok = false
                    AppLog.e(TAG, "Failed to restore group ${doc.id}", e)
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
                        val rawGrp = doc.toObject(Group::class.java)?.withDocumentId(doc.id)
                        if (rawGrp != null) {
                            val existingLocal = repository.getGroupById(rawGrp.id)
                            if (existingLocal != null && existingLocal.updatedAt >= rawGrp.updatedAt) {
                                continue
                            }
                            val owned = GroupOwnership.adoptMissingOwner(
                                rawGrp.keepingKnownOwner(existingLocal), uid, email, userName
                            )
                            val grp = fetchGroupExpensesFromSubcollection(db, owned)
                            repository.insertGroupClean(keepLocalRemovals(grp, existingLocal))
                        }
                    } catch (e: Exception) {
                        ok = false
                        AppLog.e(TAG, "Failed to restore shared group ${doc.id}", e)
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
                            val rawGrp = doc.toObject(Group::class.java)?.withDocumentId(doc.id)
                            if (rawGrp != null) {
                                val existingLocal = repository.getGroupById(rawGrp.id)
                                if (existingLocal != null && existingLocal.updatedAt >= rawGrp.updatedAt) {
                                    continue
                                }
                                val ownedRaw = GroupOwnership.adoptMissingOwner(
                                    rawGrp.keepingKnownOwner(existingLocal), uid, email, userName
                                )
                                val grpWithSubcoll = fetchGroupExpensesFromSubcollection(db, ownedRaw)
                                val ownerStamped = ownedRaw.ownerEmail != rawGrp.ownerEmail
                                val updatedUids = if (grpWithSubcoll.memberUids.contains(uid)) grpWithSubcoll.memberUids else grpWithSubcoll.memberUids + uid
                                
                                var membersList = grpWithSubcoll.members
                                if (membersList.contains("You") && membersList.contains(userName)) {
                                    membersList = membersList.filter { it != "You" }
                                }
                                // QA defect #3: a pending member who has accepted must
                                // become a member and leave pendingMembers. This branch used
                                // to REMOVE the accepted user from members and keep the
                                // pending row, so the invite banner and the "(Pending)" row
                                // survived the accept and the user could show up twice.
                                val (updatedMembers, updatedPending) = promotePendingMemberCore(
                                    membersList, grpWithSubcoll.pendingMembers, userName, email
                                )

                                if (updatedUids != grpWithSubcoll.memberUids || updatedMembers != grpWithSubcoll.members || updatedPending != grpWithSubcoll.pendingMembers || ownerStamped) {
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
                                    if (ownerStamped) {
                                        updates["ownerEmail"] = grpWithSubcoll.ownerEmail
                                    }
                                    db.collection("groups").document(grpWithSubcoll.id).update(updates).await()
                                    repository.insertGroupClean(
                                        keepLocalRemovals(
                                            grpWithSubcoll.copy(memberUids = updatedUids, members = updatedMembers, pendingMembers = updatedPending),
                                            existingLocal
                                        )
                                    )
                                } else {
                                    repository.insertGroupClean(keepLocalRemovals(grpWithSubcoll, existingLocal))
                                }
                            }
                        } catch (e: Exception) {
                            ok = false
                            AppLog.e(TAG, "Failed to process email-matched group ${doc.id}", e)
                        }
                    }
                }
            } catch (e: Exception) {
                ok = false
                AppLog.w(TAG, "Failed to query shared groups", e)
            }

            try {
                val localGroups = repository.getAllGroups().firstOrNull() ?: emptyList()
                for (localGroup in localGroups) {
                    if (deletedGroupIds.contains(localGroup.id)) {
                        repository.deleteGroup(localGroup.id)
                    }
                }
            } catch (e: Exception) {
                AppLog.e(TAG, "Failed to purge deleted local groups", e)
            }
            return ok
    }

    /**
     * True when a local group whose shared document is gone must be pushed back
     * to the cloud.
     *
     * A tombstone means a user deleted the group on purpose, so a re-push would
     * resurrect it. Any other proof of absence (successful read, no document) is
     * not a delete and must heal. A group with no name was never synced, so it
     * is left to the normal dirty push.
     */
    internal fun shouldRepushMissingCloudGroup(group: Group, deletedGroupIds: Set<String>): Boolean =
        group.name.isNotBlank() && group.id !in deletedGroupIds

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

            AppLog.d(TAG, "=== CLOUD VS PHONE GROUPS COMPARISON ===")
            AppLog.d(TAG, "Local phone group IDs: ${localGroupMap.keys}")
            AppLog.d(TAG, "User cloud group IDs: $userCloudIds")
            AppLog.d(TAG, "Shared cloud group IDs: $sharedCloudIds")
            AppLog.d(TAG, "Email-matched cloud group IDs: $emailCloudIds")
            AppLog.d(TAG, "Deleted tombstones: $deletedGroupIds")

            for ((id, group) in localGroupMap) {
                val isInCloud = allCloudIds.contains(id)
                val isTombstoned = deletedGroupIds.contains(id)
                val isStillDirty = dirtyIds.contains(id)
                if (isTombstoned) {
                    AppLog.w(TAG, "Tombstoned group found on phone: ID=$id, Name=${group.name}")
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
                        AppLog.w(TAG, "Direct read for group $id failed transiently — keeping local copy", e)
                        null
                    }
                    if (direct == null) continue
                    if (direct.exists()) {
                        AppLog.d(TAG, "Group $id actually still in cloud (query lag) — keeping")
                        continue
                    }
                    // Do NOT delete the local copy here. Deletion is propagated
                    // only by a tombstone the user created (handled above), so a
                    // lagging query or a rules denial can never destroy a group
                    // that still exists. The read above proved the document is
                    // gone, so push the copy we still have and let the group
                    // heal instead of waiting for a manual fix.
                    if (shouldRepushMissingCloudGroup(group, deletedGroupIds)) {
                        AppLog.w(TAG, "Group missing from cloud: ID=$id, Name=${group.name} — re-pushing it")
                        syncGroupToCloud(group, repository)
                    }
                } else {
                    AppLog.d(TAG, "Group verified matching: ID=$id, Name=${group.name}")
                }
            }
            AppLog.d(TAG, "=== END COMPARISON ===")
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed to compare phone and cloud groups", e)
        }
    }

    suspend fun pushAllLocalDataToCloud(repository: FinanceRepository) {
        val user = auth?.currentUser ?: return
        val db = firestore ?: return
        try {
            val uid = user.uid
            val batch = db.batch()
            val deletedGroupIds = getDeletedGroupIds(db)
            val pushContext = appContextFor(null)
            // R11: retry deletes that failed while offline before pushing rows.
            retryPendingDeletes(db, uid, pushContext)
            val pendingDeletes = pendingDeletes(pushContext)
            fun pending(type: String, id: String) = PersonalDeletePolicy.keyFor(type, id) in pendingDeletes

            // Push dirty expenses
            val dirtyExpenses = repository.getDirtyExpenses().filterNot { pending("expense", it.id) }
            val expenseIds = dirtyExpenses.map { it.id }
            for (exp in dirtyExpenses) {
                val ref = db.collection("users").document(uid).collection("expenses").document(exp.id)
                batch.set(ref, exp)
            }

            // Push dirty incomes
            val dirtyIncomes = repository.getDirtyIncomes().filterNot { pending("income", it.id) }
            val incomeIds = dirtyIncomes.map { it.id }
            for (inc in dirtyIncomes) {
                val ref = db.collection("users").document(uid).collection("incomes").document(inc.id)
                batch.set(ref, inc)
            }

            // Push dirty investments
            val dirtyInvestments = repository.getDirtyInvestments().filterNot { pending("investment", it.id) }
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
            val skippedGroupIds = mutableSetOf<String>()
            for (grp in dirtyGroups) {
                val userName = user.displayName?.ifBlank { null } ?: user.email?.substringBefore("@") ?: "You"
                val uids = (if (grp.memberUids.contains(user.uid)) grp.memberUids else grp.memberUids + user.uid).toMutableSet()
                val updatedMembers = grp.members.map { if (it == "You") userName else it }.distinct()
                // memberEmails must stay positionally aligned with members ++
                // pendingMembers — the push used to append emails in invite
                // order, which made positional name→email lookups resolve the
                // WRONG member (balances collapsed into the owner).
                val emails = buildAlignedMemberEmails(db, updatedMembers + grp.pendingMembers, grp.memberEmails, userName, user.email)

                // R54: resolve member uids by exact lookup doc per email. The old
                // users-collection scan is refused by the deployed rules.
                for (email in emails) {
                    resolveUidByEmail(db, email)?.let { uids.add(it) }
                }

                var updatedGroup = grp.copy(
                    memberUids = uids.toList(),
                    memberEmails = emails,
                    members = updatedMembers,
                    updatedAt = CloudClock.now()
                )
                // Read the cloud copy and union with it before the batch write: a
                // stale or empty local mirror must never delete another member's
                // expenses, membership or expense tombstones.
                var cloudGroup: Group? = null
                var cloudReadOk = false
                try {
                    val cloudDoc = db.collection("groups").document(updatedGroup.id).get().await()
                    cloudReadOk = true
                    if (cloudDoc.exists()) cloudGroup = cloudDoc.toObject(Group::class.java)?.withDocumentId(cloudDoc.id)
                } catch (e: Exception) {
                    AppLog.w(TAG, "Cloud read before batch push failed for ${updatedGroup.id}", e)
                }

                updatedGroup = com.finance.splitup.data.db.GroupEntity.fromDomain(
                    mergeGroupForPush(db, updatedGroup.toDomain(), cloudGroup, userName, user.email),
                    isDirty = true
                )
                if (!updatedGroup.memberUids.contains(uid)) {
                    updatedGroup = updatedGroup.copy(memberUids = updatedGroup.memberUids + uid)
                }
                if (!cloudReadOk && updatedGroup.expenses.isEmpty() && grp.expenses.isEmpty()) {
                    // No readable expense source at all: write nothing for this
                    // group, so the shared list can never be replaced by an
                    // empty one.
                    AppLog.w(TAG, "No expense source for ${updatedGroup.id} — skipping batch push")
                    skippedGroupIds.add(updatedGroup.id)
                    continue
                }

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

            // Everything in this batch reached the cloud: nothing is waiting.
            // Clear every per-row failure key too, not only the personal-data
            // key. A row that failed its single push earlier and was uploaded by
            // this batch (or was deleted since) must lose its stale marker. Only
            // a group that the batch skipped still has something to upload.
            val failureContext = appContextFor(null)
            val staleKeys = PushFailures.log(failureContext).keys().filterNot { key ->
                key.startsWith("group:") && key.removePrefix("group:") in skippedGroupIds
            }
            PushFailures.clearBatch(failureContext, staleKeys)

            // Mark local records clean
            if (expenseIds.isNotEmpty()) repository.markExpensesClean(expenseIds)
            if (incomeIds.isNotEmpty()) repository.markIncomesClean(incomeIds)
            if (investmentIds.isNotEmpty()) repository.markInvestmentsClean(investmentIds)
            if (groupIds.isNotEmpty()) repository.markGroupsClean(groupIds)
            if (budgetCategories.isNotEmpty()) repository.markBudgetsClean(budgetCategories)
            if (recurringIds.isNotEmpty()) repository.markRecurringExpensesClean(recurringIds)

        } catch (e: Exception) {
            AppLog.e(TAG, "Error pushing local data to cloud in batch", e)
            // The batch is atomic, so nothing was marked clean: the rows stay
            // queued. Say so on screen instead of dropping it silently.
            PushFailures.record(appContextFor(null), PushFailures.PERSONAL_DATA, "Personal data")
            throw e
        }
    }

    suspend fun fetchAllUserDataFromCloud(repository: FinanceRepository, context: Context?): Boolean {
        val user = auth?.currentUser
        if (user == null) {
            _syncStatus.value = SyncStatus.IDLE
            return true
        }
        val db = firestore
        if (db == null) {
            _syncStatus.value = SyncStatus.ERROR
            return false
        }
        _syncStatus.value = SyncStatus.SYNCING
        return try {
            withTimeout(SYNC_TIMEOUT_LONG_MS) {
                val uid = user.uid
                val prefs = context?.let { SyncPrefs.get(it) }
                val localExpenseCount = repository.getExpenseCount()
                // If local DB was wiped (count == 0), ignore lastSyncedAt to ensure full recovery from cloud
                val lastSyncedAt = if (localExpenseCount == 0) 0L else (prefs?.getLong(KEY_LAST_SYNCED_AT, 0L) ?: 0L)
                val lastFullFetchAt = prefs?.getLong(KEY_LAST_FULL_FETCH_AT, 0L) ?: 0L
                // Server-corrected clock: a fast phone clock must not skip deltas.
                val fullFetchAllowed = CloudClock.now() - lastFullFetchAt > FULL_FETCH_MIN_INTERVAL_MS
                // Set when any row/group/budget could not be restored; the
                // watermark then stays put so the next sync retries them.
                var partialFailure = false

                val userRef = db.collection("users").document(uid)
                // R11/R14: personal rows deleted on this or another device must
                // never come back from a full fetch.
                val deletedPersonal = PersonalDeletePolicy.skipSet(
                    pendingDeletes(context),
                    getPersonalTombstones(userRef)
                )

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
                    AppLog.e(TAG, "Failed to restore onboarding status from cloud", e)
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
                    prefs?.edit()?.putLong(KEY_LAST_FULL_FETCH_AT, CloudClock.now())?.apply()
                }

                for (doc in expenseDocs.documents) {
                    try {
                        if (PersonalDeletePolicy.keyFor("expense", doc.id) in deletedPersonal) {
                            repository.deleteExpense(doc.id)
                            continue
                        }
                        val exp = doc.toObject(com.finance.splitup.data.db.ExpenseEntity::class.java)
                        if (exp != null) {
                            val domain = exp.toDomain()
                            val existing = repository.getExpenseById(exp.id)
                            // LWW guard: never let an older remote doc clobber a newer local one.
                            if (existing == null || domain.updatedAt >= existing.updatedAt) {
                                // Insert clean: preserves the cloud updatedAt and avoids re-push churn.
                                repository.insertExpenseClean(domain)
                            } else {
                                AppLog.w(TAG, "Kept newer local expense ${exp.id} (local=${existing.updatedAt} > remote=${domain.updatedAt})")
                            }
                        }
                    } catch (e: Exception) {
                        partialFailure = true
                        AppLog.e(TAG, "Failed to restore expense ${doc.id}", e)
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
                        if (PersonalDeletePolicy.keyFor("income", doc.id) in deletedPersonal) {
                            repository.deleteIncome(doc.id)
                            continue
                        }
                        val inc = doc.toObject(IncomeEntity::class.java)
                        if (inc != null) {
                            val existing = repository.getIncomeById(inc.id)
                            if (existing == null || inc.updatedAt >= existing.updatedAt) {
                                repository.insertIncomeClean(inc)
                            } else {
                                AppLog.w(TAG, "Kept newer local income ${inc.id} (local=${existing.updatedAt} > remote=${inc.updatedAt})")
                            }
                        }
                    } catch (e: Exception) {
                        partialFailure = true
                        AppLog.e(TAG, "Failed to restore income ${doc.id}", e)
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
                        if (PersonalDeletePolicy.keyFor("investment", doc.id) in deletedPersonal) {
                            repository.deleteInvestment(doc.id)
                            continue
                        }
                        val inv = doc.toObject(InvestmentEntity::class.java)
                        if (inv != null) {
                            val existing = repository.getInvestmentById(inv.id)
                            if (existing == null || inv.updatedAt >= existing.updatedAt) {
                                repository.insertInvestmentClean(inv)
                            } else {
                                AppLog.w(TAG, "Kept newer local investment ${inv.id} (local=${existing.updatedAt} > remote=${inv.updatedAt})")
                            }
                        }
                    } catch (e: Exception) {
                        partialFailure = true
                        AppLog.e(TAG, "Failed to restore investment ${doc.id}", e)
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
                        if (PersonalDeletePolicy.keyFor("recurring", doc.id) in deletedPersonal) {
                            repository.deleteRecurringExpense(doc.id)
                            continue
                        }
                        val rec = doc.toObject(com.finance.splitup.data.db.RecurringExpenseEntity::class.java)
                        if (rec != null) {
                            val existing = repository.getRecurringExpenseById(rec.id)
                            if (existing == null || rec.updatedAt >= existing.updatedAt) {
                                repository.upsertRecurringExpenseClean(rec)
                            } else {
                                AppLog.w(TAG, "Kept newer local recurring expense ${rec.id} (local=${existing.updatedAt} > remote=${rec.updatedAt})")
                            }
                        }
                    } catch (e: Exception) {
                        partialFailure = true
                        AppLog.e(TAG, "Failed to restore recurring expense ${doc.id}", e)
                    }
                }

                // Restore Groups (split out — the largest chunk of the fetch)
                val groupsOk = restoreGroupsFromCloud(
                    db = db, userRef = userRef, uid = uid,
                    userNameIn = user.displayName?.ifBlank { null } ?: user.email?.substringBefore("@"),
                    email = user.email?.lowercase(),
                    deletedGroupIds = getDeletedGroupIds(db),
                    lastSyncedAt = lastSyncedAt,
                    fullFetchAllowed = fullFetchAllowed,
                    repository = repository
                )
                if (!groupsOk) partialFailure = true

                // Compare and reconcile phone vs cloud groups
                comparePhoneAndCloudGroups(repository)

                // Restore Budgets (R16: keep clean, last-writer-wins)
                val budgetDocs = userRef.collection("budgets").get().await()
                for (doc in budgetDocs.documents) {
                    try {
                        val cat = doc.getString("category")
                        val limit = doc.getDouble("limit")
                        if (cat != null && limit != null) {
                            val remoteUpdated = doc.getLong("updatedAt") ?: 0L
                            val localUpdated = repository.getBudgetUpdatedAt(cat)
                            if (BudgetPullPolicy.shouldApply(localUpdated, remoteUpdated)) {
                                repository.upsertBudgetClean(cat, limit, remoteUpdated)
                            } else {
                                AppLog.d(TAG, "Kept newer local budget $cat")
                            }
                        }
                    } catch (e: Exception) {
                        partialFailure = true
                        AppLog.e(TAG, "Failed to restore budget ${doc.id}", e)
                    }
                }

                CloudSyncApprovals.fetchApprovalRequestsFromCloud(repository, context)

                // Advance the delta watermark with the server-corrected clock,
                // and ONLY when everything downloaded: a transient failure must
                // not hide that row until the next full sweep.
                if (!partialFailure) {
                    prefs?.edit()?.putLong(KEY_LAST_SYNCED_AT, CloudClock.now())?.apply()
                } else {
                    AppLog.w(TAG, "Partial fetch: keeping lastSyncedAt so failed rows retry next sync")
                }

                val dateFormat = SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.getDefault())
                _lastSyncTimestamp.value = dateFormat.format(Date())
                _syncStatus.value = if (partialFailure) SyncStatus.ERROR else SyncStatus.SYNCED
                !partialFailure
            }
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed fetchAllUserDataFromCloud", e)
            _syncStatus.value = SyncStatus.ERROR
            false
        }
    }

    /**
     * Runs one full sync. Returns true only when every step succeeded.
     *
     * A failed push no longer skips the pull: local rows stay dirty and are
     * retried, while cloud changes still download. Callers that wipe local
     * data (sign-out) must check this result first.
     */
    suspend fun performCloudSync(repository: FinanceRepository? = null, context: Context? = null): Boolean {
        val user = auth?.currentUser
        if (user == null) {
            _syncStatus.value = SyncStatus.IDLE
            return true
        }
        if (context != null) {
            try {
                startListeningForIncomingNotifications(context)
            } catch (e: Exception) {
                AppLog.e(TAG, "Failed starting incoming notification listener during cloud sync", e)
            }
        }
        val db = firestore
        if (db == null) {
            _syncStatus.value = SyncStatus.ERROR
            return false
        }
        _syncStatus.value = SyncStatus.SYNCING
        return try {
            // Outer guard only: each step below has its own budget.
            withTimeout(SYNC_TIMEOUT_LONG_MS * 2) {
                val uid = user.uid
                val userRef = db.collection("users").document(uid)
                val userMap = mutableMapOf<String, Any>("lastActive" to Date())
                user.email?.let { userMap["email"] = it }
                if (!user.displayName.isNullOrBlank()) {
                    userMap["name"] = user.displayName!!
                }
                // Lightweight profile calls get the short timeout; the long
                // push/fetch below get the full budget.
                withTimeout(SYNC_TIMEOUT_MS) {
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
                }

                SplitUpMessagingService.uploadTokenToFirestore()

                if (repository != null) {
                    if (context != null) {
                    // One owner for this file: SyncPrefs opens it through
                    // EncryptedPrefs, so a plain read or write never mixes with
                    // the encrypted values.
                    val prefs = SyncPrefs.get(context)
                    val lastUid = SyncPrefs.lastSyncUid(prefs)
                    // A guest who just signed up keeps their local data and transfers it to the new
                    // account: the flag below is set by MainActivity when leaving LocalDemo, so the
                    // uid-change wipe (meant for switching between two real accounts) must not run.
                    val guestTransfer = SyncPrefs.isGuestTransferPending(prefs)
                    if (lastUid != null && lastUid != uid && !guestTransfer) {
                        repository.clearAllLocalData()
                        SyncPrefs.clear(prefs)
                    }
                    SyncPrefs.setLastSyncUid(prefs, uid)
                    SyncPrefs.setGuestTransferPending(prefs, false)
                    }

                    // A wrong phone clock must not decide a merge.
                    if (CloudClock.needsMeasurement()) {
                        try {
                            withTimeout(SYNC_TIMEOUT_MS) { measureServerClock(uid, db) }
                        } catch (e: Exception) {
                            AppLog.w(TAG, "Server clock measurement failed; using device clock", e)
                        }
                    }

                    // Push local dirty changes first. A failed push must not
                    // skip the fetch: keep the dirty rows for retry and still
                    // download cloud changes.
                    var pushOk = true
                    try {
                        withTimeout(SYNC_TIMEOUT_LONG_MS) { pushAllLocalDataToCloud(repository) }
                    } catch (e: Exception) {
                        pushOk = false
                        AppLog.e(TAG, "Push failed; continuing with cloud fetch", e)
                    }
                    // Then fetch cloud updates (delta sync with fallback)
                    val fetchOk = fetchAllUserDataFromCloud(repository, context)
                    val allOk = pushOk && fetchOk
                    if (!allOk) _syncStatus.value = SyncStatus.ERROR
                    allOk
                } else {
                    val dateFormat = SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.getDefault())
                    _lastSyncTimestamp.value = dateFormat.format(Date())
                    _syncStatus.value = SyncStatus.SYNCED
                    true
                }
            }
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed performCloudSync", e)
            _syncStatus.value = SyncStatus.ERROR
            false
        }
    }

    /** True when anything local still waits to reach the cloud. */
    suspend fun hasUnsyncedLocalData(repository: FinanceRepository?, context: Context?): Boolean {
        return try {
            (repository != null && repository.hasUnsyncedChanges()) || pendingDeletes(context).isNotEmpty()
        } catch (_: Exception) {
            true
        }
    }

    /** A context for the failure log when the caller passed none. */
    private fun appContextFor(context: Context?): Context? = context ?: try {
        com.google.firebase.FirebaseApp.getInstance().applicationContext
    } catch (_: Exception) {
        null
    }

    suspend fun syncExpenseToCloud(expense: Expense, context: Context? = null) {
        val user = auth?.currentUser ?: return
        val db = firestore ?: return
        try {
            withTimeout(SYNC_TIMEOUT_MS) {
                var currentExpense = expense
                if (!currentExpense.receiptImagePath.isNullOrBlank() && currentExpense.receiptUrl.isNullOrBlank() && context != null) {
                    val uploadedUrl = uploadReceiptImageToStorage(
                        context,
                        currentExpense.receiptImagePath!!,
                        ReceiptStorage.personalExpenseImage(user.uid, currentExpense.id)
                    )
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
            PushFailures.clear(appContextFor(context), PushFailures.expenseKey(expense.id))
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed syncExpenseToCloud ${expense.id}", e)
            // The row is still queued (it was written dirty), and the screen
            // now says it is not uploaded instead of hiding the failure.
            PushFailures.record(
                appContextFor(context),
                PushFailures.expenseKey(expense.id),
                expense.title.ifBlank { "Expense" }
            )
        }
    }

    // ---------- Personal deletion tombstones (R11/R14) ----------

    fun recordPendingDelete(context: Context?, key: String) {
        if (context == null) return
        try {
            val prefs = SyncPrefs.get(context)
            val current = prefs.getStringSet(PersonalDeletePolicy.PENDING_KEY, emptySet()) ?: emptySet()
            prefs.edit().putStringSet(
                PersonalDeletePolicy.PENDING_KEY,
                PersonalDeletePolicy.nextPending(current, key)
            ).commit()
        } catch (e: Exception) {
            AppLog.w(TAG, "Could not queue deletion $key", e)
        }
    }

    fun pendingDeletes(context: Context?): Set<String> {
        if (context == null) return emptySet()
        return try {
            SyncPrefs.get(context).getStringSet(PersonalDeletePolicy.PENDING_KEY, emptySet()) ?: emptySet()
        } catch (_: Exception) {
            emptySet()
        }
    }

    private fun clearPendingDelete(context: Context?, key: String) {
        if (context == null) return
        try {
            val prefs = SyncPrefs.get(context)
            val current = (prefs.getStringSet(PersonalDeletePolicy.PENDING_KEY, emptySet()) ?: emptySet()).toMutableSet()
            if (current.remove(key)) {
                prefs.edit().putStringSet(PersonalDeletePolicy.PENDING_KEY, current).commit()
            }
        } catch (_: Exception) {}
    }

    private suspend fun writePersonalTombstone(db: FirebaseFirestore, uid: String, key: String) {
        val parsed = PersonalDeletePolicy.parse(key) ?: return
        db.collection("users").document(uid)
            .collection(PersonalDeletePolicy.CLOUD_COLLECTION)
            .document(PersonalDeletePolicy.docId(key))
            .set(
                mapOf(
                    "key" to key,
                    "type" to parsed.first,
                    "id" to parsed.second,
                    "deletedAt" to CloudClock.now()
                )
            )
            .await()
    }

    private suspend fun getPersonalTombstones(userRef: com.google.firebase.firestore.DocumentReference): Set<String> {
        return try {
            val docs = userRef.collection(PersonalDeletePolicy.CLOUD_COLLECTION).get().await()
            docs.documents.mapNotNull { it.getString("key")?.takeIf { k -> k.isNotBlank() } }.toSet()
        } catch (e: Exception) {
            AppLog.w(TAG, "Could not read personal deletion tombstones", e)
            emptySet()
        }
    }

    private suspend fun deletePersonalFromCloud(
        user: com.google.firebase.auth.FirebaseUser,
        db: FirebaseFirestore,
        type: String,
        id: String,
        context: Context?
    ) {
        val key = PersonalDeletePolicy.keyFor(type, id)
        val collection = collectionFor(type) ?: return
        try {
            withTimeout(SYNC_TIMEOUT_MS) {
                val userRef = db.collection("users").document(user.uid)
                userRef.collection(collection).document(id).delete().await()
                // The tombstone decides restore/backup pulls; the doc delete alone
                // cannot be told apart from "never uploaded" (R14).
                writePersonalTombstone(db, user.uid, key)
            }
            clearPendingDelete(context, key)
            pushFailureKeyFor(type, id)?.let { PushFailures.clear(context, it) }
            if (type == "expense") {
                ReceiptCleanup.onExpenseDeleted(user.uid, id) { deleteReceiptImage(it) }
            }
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed delete $key from cloud (kept pending)", e)
        }
    }

    private fun collectionFor(type: String): String? = when (type) {
        "expense" -> "expenses"
        "income" -> "incomes"
        "investment" -> "investments"
        "recurring" -> "recurring_expenses"
        else -> null
    }

    private fun pushFailureKeyFor(type: String, id: String): String? = when (type) {
        "expense" -> PushFailures.expenseKey(id)
        "income" -> PushFailures.incomeKey(id)
        "investment" -> PushFailures.investmentKey(id)
        "recurring" -> PushFailures.recurringKey(id)
        else -> null
    }

    private suspend fun retryPendingDeletes(db: FirebaseFirestore, uid: String, context: Context?) {
        if (context == null) return
        val pending = pendingDeletes(context)
        if (pending.isEmpty()) return
        val user = auth?.currentUser ?: return
        if (user.uid != uid) return
        val userRef = db.collection("users").document(uid)
        for (key in pending) {
            val parsed = PersonalDeletePolicy.parse(key) ?: continue
            val collection = collectionFor(parsed.first) ?: continue
            try {
                withTimeout(SYNC_TIMEOUT_MS) {
                    userRef.collection(collection).document(parsed.second).delete().await()
                    writePersonalTombstone(db, uid, key)
                }
                clearPendingDelete(context, key)
                pushFailureKeyFor(parsed.first, parsed.second)?.let { PushFailures.clear(context, it) }
                if (parsed.first == "expense") {
                    ReceiptCleanup.onExpenseDeleted(uid, parsed.second) { deleteReceiptImage(it) }
                }
            } catch (e: Exception) {
                AppLog.w(TAG, "Pending delete $key not sent yet", e)
            }
        }
    }

    suspend fun deleteExpenseFromCloud(expenseId: String, context: Context? = null) {
        val user = auth?.currentUser ?: return
        val db = firestore ?: return
        deletePersonalFromCloud(user, db, "expense", expenseId, appContextFor(context))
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
            PushFailures.clear(appContextFor(null), PushFailures.incomeKey(income.id))
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed syncIncomeToCloud ${income.id}", e)
            PushFailures.record(appContextFor(null), PushFailures.incomeKey(income.id), income.title.ifBlank { "Income" })
        }
    }

    suspend fun deleteIncomeFromCloud(incomeId: String, context: Context? = null) {
        val user = auth?.currentUser ?: return
        val db = firestore ?: return
        deletePersonalFromCloud(user, db, "income", incomeId, appContextFor(context))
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
            PushFailures.clear(appContextFor(null), PushFailures.investmentKey(investment.id))
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed syncInvestmentToCloud ${investment.id}", e)
            PushFailures.record(appContextFor(null), PushFailures.investmentKey(investment.id), investment.title.ifBlank { "Investment" })
        }
    }

    suspend fun deleteInvestmentFromCloud(investmentId: String, context: Context? = null) {
        val user = auth?.currentUser ?: return
        val db = firestore ?: return
        deletePersonalFromCloud(user, db, "investment", investmentId, appContextFor(context))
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
            ReceiptCleanup.onGroupExpenseDeleted(groupId, expenseId) { deleteReceiptImage(it) }
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed deleteGroupExpenseFromCloud $groupId/$expenseId", e)
        }
    }

    suspend fun syncGroupToCloud(group: Group, repository: FinanceRepository? = null, context: Context? = null) {
        val user = auth?.currentUser ?: return
        val db = firestore ?: return
        try {
            val deletedGroupIds = getDeletedGroupIds(db)
            if (deletedGroupIds.contains(group.id)) {
                // The group was explicitly deleted. Skip the push, but do not
                // delete the local copy from here: local removal is driven only
                // by the tombstone paths, so a stale tombstone cannot erase a
                // group that still exists on the server.
                AppLog.w(TAG, "Skipping push of tombstoned group ${group.id}")
                return
            }
            withTimeout(SYNC_TIMEOUT_MS) {
                val userName = user.displayName?.ifBlank { null } ?: user.email?.substringBefore("@") ?: "You"
                val userEmailLower = user.email?.lowercase()?.trim() ?: ""

                val isUserMemberOrPending = isUserMemberOrPending(group, user.uid, user.email, user.displayName)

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

                // R54: resolve member uids by exact lookup doc per email. The old
                // users-collection scan is refused by the deployed rules.
                for (email in emails) {
                    resolveUidByEmail(db, email)?.let { uids.add(it) }
                }

                val processedExpenses = group.expenses.map { exp ->
                    var currentExp = exp
                    // "You" is this phone's word for its own account. Pushed
                    // as-is, EVERY member read the expense as their own and
                    // skipped the approval gate (paidBy == "You" matches
                    // everyone). Stamp the real name on the shared copy.
                    if (currentExp.paidBy.trim().equals("You", ignoreCase = true) && userName.isNotBlank() && userName != "You") {
                        currentExp = currentExp.copy(paidBy = userName)
                    }
                    if (!currentExp.receiptImagePath.isNullOrBlank() && currentExp.receiptUrl.isNullOrBlank() && context != null) {
                        val uploadedUrl = uploadReceiptImageToStorage(
                            context,
                            currentExp.receiptImagePath!!,
                            ReceiptStorage.groupExpenseImage(group.id, currentExp.id)
                        )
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
                                // The document exists but could not be parsed
                                // locally. Never delete shared cloud data because
                                // of a local parse failure.
                                AppLog.w(TAG, "Unreadable group expense $id in ${group.id} — kept untouched")
                            }
                            else -> {
                                finalExpenses[id] = remote
                                adoptedCount++
                            }
                        }
                    }
                    mergedExpenses = finalExpenses.values.toList()
                    if (adoptedCount > 0) {
                        AppLog.d(TAG, "Adopted $adoptedCount remote-only expense(s) in ${group.id}")
                    }
                } catch (e: Exception) {
                    AppLog.e(TAG, "Subcollection merge read failed for ${group.id}; falling back to local mirror", e)
                }

                // Read the cloud copy once. The push below must never be able to
                // REMOVE data another device already wrote.
                var cloudGroup: Group? = null
                var cloudReadOk = false
                try {
                    val cloudDoc = db.collection("groups").document(group.id).get().await()
                    cloudReadOk = true
                    if (cloudDoc.exists()) cloudGroup = cloudDoc.toObject(Group::class.java)?.withDocumentId(cloudDoc.id)
                } catch (e: Exception) {
                    AppLog.w(TAG, "Cloud read before push failed for ${group.id}", e)
                }

                var updatedGroup = group.copy(
                    memberUids = uids.toList(),
                    memberEmails = emails,
                    members = updatedMembers,
                    expenses = mergedExpenses ?: processedExpenses,
                    updatedAt = CloudClock.now()
                )

                if (isUserMemberOrPending) {
                    // Union with the cloud copy: this push may add members,
                    // member ids and expenses, but never remove them.
                    updatedGroup = mergeGroupForPush(
                        db = db,
                        local = updatedGroup,
                        cloud = cloudGroup,
                        selfName = userName,
                        selfEmail = user.email
                    )
                    if (!updatedGroup.memberUids.contains(user.uid)) {
                        updatedGroup = updatedGroup.copy(memberUids = updatedGroup.memberUids + user.uid)
                    }
                    if (!cloudReadOk && mergedExpenses == null && updatedGroup.expenses.isEmpty()) {
                        // Subcollection read AND doc read both failed, and nothing
                        // is local: skip the write so an empty list can never
                        // replace the shared expenses.
                        AppLog.w(TAG, "No expense source for ${group.id} — skipping push to protect shared expenses")
                        return@withTimeout
                    }
                } else {
                    // Leaving the group: still never erase tombstones from others.
                    val cloudTombstones = cloudGroup?.deletedExpenseIds ?: emptyList()
                    if (cloudTombstones.isNotEmpty()) {
                        updatedGroup = updatedGroup.copy(
                            deletedExpenseIds = (updatedGroup.deletedExpenseIds + cloudTombstones).distinct().takeLast(200)
                        )
                    }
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
                    for (exp in updatedGroup.expenses) {
                        if (exp.id in tombstones) continue
                        subcollRef.document(exp.id).set(exp).await()
                    }
                } catch (e: Exception) {
                    AppLog.e(TAG, "Subcollection write failed for ${group.id}", e)
                }

                // The local Room mirror keeps the merged list so this device
                // keeps adopted expenses too.
                repository?.insertGroupClean(updatedGroup)
            }
            PushFailures.clear(appContextFor(null), PushFailures.groupKey(group.id))
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed syncGroupToCloud ${group.id}", e)
            PushFailures.record(appContextFor(null), PushFailures.groupKey(group.id), group.name.ifBlank { "Group" })
        }
    }

    private const val KEY_DELETED_GROUP_IDS = "deleted_group_ids_set"

    fun isGroupLocallyTombstoned(context: Context, groupId: String): Boolean {
        try {
            val prefs = SyncPrefs.get(context)
            val set = prefs.getStringSet(KEY_DELETED_GROUP_IDS, emptySet()) ?: emptySet()
            return set.contains(groupId)
        } catch (_: Exception) {
            return false
        }
    }

    /**
     * Forgets the local "deleted" mark for [groupId].
     *
     * A local tombstone records that THIS device asked to delete the group. It
     * is not proof that the group is gone for everyone, so it must be cleared
     * when the shared document still exists and still lists this account — the
     * delete never completed, and the group must not be lost.
     */
    fun clearGroupLocalTombstone(context: Context, groupId: String) {
        try {
            val prefs = SyncPrefs.get(context)
            val set = (prefs.getStringSet(KEY_DELETED_GROUP_IDS, emptySet()) ?: emptySet()).toMutableSet()
            if (set.remove(groupId)) {
                prefs.edit().putStringSet(KEY_DELETED_GROUP_IDS, set).apply()
                AppLog.i(TAG, "Cleared local tombstone for $groupId")
            }
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed to clear local tombstone for $groupId", e)
        }
    }

    fun markGroupLocallyTombstoned(context: Context, groupId: String) {
        try {
            val prefs = SyncPrefs.get(context)
            val set = (prefs.getStringSet(KEY_DELETED_GROUP_IDS, emptySet()) ?: emptySet()).toMutableSet()
            set.add(groupId)
            prefs.edit().putStringSet(KEY_DELETED_GROUP_IDS, set).apply()
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed to mark group tombstoned", e)
        }
    }

    suspend fun deleteGroupFromCloud(groupId: String, repository: FinanceRepository? = null, context: Context? = null) {
        val user = auth?.currentUser ?: return
        val db = firestore ?: return
        // Resolved once. The local tombstone is written only when the group is
        // really deleted: a member who only leaves must not stay blocked from
        // the group forever.
        val appContext: Context? = context ?: try {
            com.google.firebase.FirebaseApp.getInstance().applicationContext
        } catch (_: Exception) {
            null
        }
        try {
            withTimeout(SYNC_TIMEOUT_MS) {
                // Only the creator may delete a shared group. Any other member is
                // removing themselves: the group and its history stay for the
                // rest of the members instead of being erased for everyone.
                var cloudGroup: Group? = null
                try {
                    val snapshot = db.collection("groups").document(groupId).get().await()
                    if (snapshot.exists()) cloudGroup = snapshot.toObject(Group::class.java)?.withDocumentId(snapshot.id)
                } catch (e: Exception) {
                    AppLog.w(TAG, "Cloud read before group delete failed for $groupId", e)
                }

                // Gap #10/#12: an unreadable group document (offline) is not a
                // licence to delete the group for everyone, and ownership is
                // decided by account, not by display name.
                if (cloudGroup == null) {
                    AppLog.w(TAG, "Group $groupId could not be read — delete left to the next online sync")
                    return@withTimeout
                }
                val isCreator = com.finance.splitup.data.GroupOwnership.isOwner(
                    group = cloudGroup,
                    uid = user.uid,
                    email = user.email,
                    displayName = user.displayName
                )

                val otherMembersLeft = cloudGroup != null &&
                    !hasNoOtherMembers(cloudGroup, user.uid, user.email, listOfNotNull(user.displayName))

                if (!isCreator && otherMembersLeft) {
                    // Leave the group without deleting it for the other members.
                    AppLog.i(TAG, "User ${user.uid} is not the creator of $groupId — leaving instead of deleting")
                    val updatedUids = cloudGroup!!.memberUids.filter { it != user.uid }
                    val emailLower = user.email?.lowercase()?.trim().orEmpty()
                    val updatedEmails = cloudGroup.memberEmails.filter { it.lowercase().trim() != emailLower }
                    db.collection("groups").document(groupId).update(
                        mapOf(
                            "memberUids" to updatedUids,
                            "memberEmails" to updatedEmails,
                            "updatedAt" to System.currentTimeMillis()
                        )
                    ).await()
                    db.collection("users").document(user.uid).collection("groups").document(groupId).delete().await()
                    repository?.deleteGroup(groupId)
                    return@withTimeout
                }

                appContext?.let { markGroupLocallyTombstoned(it, groupId) }

                db.collection("deleted_groups").document(groupId)
                    .set(mapOf("deletedAt" to System.currentTimeMillis(), "deletedBy" to user.uid))
                    .await()

                db.collection("groups").document(groupId).delete().await()

                // Every receipt photo of the group goes with it.
                ReceiptCleanup.onGroupDeleted(groupId) { deleteReceiptFolder(it) }

                // Clean up own private copy
                db.collection("users").document(user.uid).collection("groups").document(groupId).delete().await()

                repository?.deleteGroup(groupId)
            }
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed deleteGroupFromCloud $groupId", e)
        }
    }

    /**
     * Hands a group to a new owner inside a transaction.
     *
     * The transaction reads the owner the cloud holds and writes only when it
     * is the owner this device expected. Two transfers at the same time can no
     * longer overwrite each other, and a device with a stale copy loses.
     * Returns true when the cloud moved the group, false when another owner
     * won, and null when the cloud cannot be reached at all (offline, or
     * Firebase not configured). The caller then keeps the local transfer.
     */
    suspend fun transferGroupOwner(
        groupId: String,
        expectedOwnerEmail: String,
        newOwnerEmail: String,
        newOwnerName: String
    ): Boolean? {
        val db = firestore ?: return null
        return try {
            withTimeout(SYNC_TIMEOUT_MS) {
                val ref = db.collection("groups").document(groupId)
                val done = db.runTransaction<Boolean> { transaction ->
                    val snapshot = transaction.get(ref)
                    val currentOwner = snapshot.getString("ownerEmail")
                    if (!OwnershipTransfer.isExpectedOwner(currentOwner, expectedOwnerEmail)) {
                        false
                    } else {
                        transaction.update(
                            ref,
                            mapOf(
                                "ownerEmail" to newOwnerEmail.trim().lowercase(),
                                "createdBy" to newOwnerName,
                                "updatedAt" to CloudClock.now()
                            )
                        )
                        true
                    }
                }.await()
                if (!done) {
                    AppLog.w(TAG, "Ownership transfer for $groupId lost: the group has another owner")
                }
                done
            }
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed transferGroupOwner $groupId", e)
            null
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
            PushFailures.clear(appContextFor(null), PushFailures.budgetKey(category))
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed syncBudgetToCloud $category", e)
            PushFailures.record(appContextFor(null), PushFailures.budgetKey(category), "Budget: $category")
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
            PushFailures.clear(appContextFor(null), PushFailures.recurringKey(recurring.id))
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed syncRecurringExpenseToCloud ${recurring.id}", e)
            PushFailures.record(appContextFor(null), PushFailures.recurringKey(recurring.id), recurring.title.ifBlank { "Recurring expense" })
        }
    }

    suspend fun deleteRecurringExpenseFromCloud(id: String, context: Context? = null) {
        val user = auth?.currentUser ?: return
        val db = firestore ?: return
        deletePersonalFromCloud(user, db, "recurring", id, appContextFor(context))
    }

    // ---------- Invite preview and join requests ----------

    /**
     * L1: an invite token is a capability secret — whoever holds it can join
     * the group. Logs may keep at most a short prefix (enough to correlate
     * failures), never the full token that AppLog persists in crash reports.
     */
    internal fun redactedInviteToken(token: String): String =
        if (token.length <= 4) "****" else token.take(4) + "…"

    /**
     * Writes the small preview document an invited person may read. It holds
     * the group name, the owner's name and the member count only.
     */
    suspend fun createInvitePreview(preview: InvitePreview, token: String): InviteFailure {
        val db = firestore ?: return InviteFailure.Other
        return try {
            withTimeout(SYNC_TIMEOUT_MS) {
                db.collection("groups").document(preview.groupId)
                    .collection("invite").document(token)
                    .set(
                        mapOf(
                            "groupId" to preview.groupId,
                            "groupName" to preview.groupName,
                            "ownerName" to preview.ownerName,
                            "memberCount" to preview.memberCount,
                            "createdAt" to preview.createdAt,
                            "expiresAt" to preview.expiresAt,
                            "used" to false
                        )
                    ).await()
            }
            InviteFailure.None
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed to create the invite preview for ${preview.groupId}", e)
            InviteFailures.of(e)
        }
    }

    /** Reads the preview. Null when the token is unknown, used or expired. */
    suspend fun fetchInvitePreview(groupId: String, token: String, now: Long = System.currentTimeMillis()): InviteOpen {
        val db = firestore ?: return InviteOpen(null, InviteFailure.Other)
        return try {
            withTimeout(SYNC_TIMEOUT_MS) {
                val doc = db.collection("groups").document(groupId)
                    .collection("invite").document(token).get().await()
                if (!doc.exists()) return@withTimeout InviteOpen(null, InviteFailure.None)
                val preview = InvitePreview(
                    groupId = doc.getString("groupId") ?: groupId,
                    groupName = doc.getString("groupName").orEmpty(),
                    ownerName = doc.getString("ownerName").orEmpty(),
                    memberCount = (doc.getLong("memberCount") ?: 0L).toInt(),
                    createdAt = doc.getLong("createdAt") ?: 0L,
                    expiresAt = doc.getLong("expiresAt") ?: 0L,
                    used = doc.getBoolean("used") ?: false
                )
                if (preview.isValid(now)) InviteOpen(preview, InviteFailure.None)
                else InviteOpen(null, InviteFailure.None)
            }
        } catch (e: Exception) {
            AppLog.w(TAG, "Invite preview $groupId/${redactedInviteToken(token)} could not be read", e)
            InviteOpen(null, InviteFailures.of(e))
        }
    }

    /** Marks the token used, so the same link cannot be applied twice. */
    suspend fun markInviteUsed(groupId: String, token: String) {
        val db = firestore ?: return
        try {
            withTimeout(SYNC_TIMEOUT_MS) {
                db.collection("groups").document(groupId)
                    .collection("invite").document(token)
                    .update("used", true).await()
            }
        } catch (e: Exception) {
            AppLog.w(TAG, "Failed to mark invite $groupId/${redactedInviteToken(token)} used", e)
        }
    }

    /** Removes the invites that are past their 7 days or already used. */
    suspend fun deleteExpiredInvites(groupId: String, now: Long = System.currentTimeMillis()) {
        val db = firestore ?: return
        try {
            withTimeout(SYNC_TIMEOUT_MS) {
                val docs = db.collection("groups").document(groupId)
                    .collection("invite").get().await()
                for (doc in docs.documents) {
                    val expiresAt = doc.getLong("expiresAt") ?: 0L
                    val used = doc.getBoolean("used") ?: false
                    if (used || expiresAt <= now) doc.reference.delete().await()
                }
            }
        } catch (e: Exception) {
            AppLog.w(TAG, "Could not clear expired invites for $groupId", e)
        }
    }

    suspend fun deleteInvitePreview(groupId: String, token: String) {
        val db = firestore ?: return
        try {
            withTimeout(SYNC_TIMEOUT_MS) {
                db.collection("groups").document(groupId)
                    .collection("invite").document(token).delete().await()
            }
        } catch (e: Exception) {
            AppLog.w(TAG, "Failed to delete invite $groupId/${redactedInviteToken(token)}", e)
        }
    }

    /** The invited person writes one request; the owner applies it. */
    suspend fun requestToJoin(request: JoinRequest): InviteFailure {
        val db = firestore ?: return InviteFailure.Other
        return try {
            withTimeout(SYNC_TIMEOUT_MS) {
                db.collection("groups").document(request.groupId)
                    .collection("join_requests").document(request.uid)
                    .set(
                        mapOf(
                            "groupId" to request.groupId,
                            "uid" to request.uid,
                            "email" to request.email.lowercase().trim(),
                            "name" to request.name,
                            "requestedAt" to request.requestedAt,
                            "token" to request.token
                        )
                    ).await()
            }
            InviteFailure.None
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed to send a join request for ${request.groupId}", e)
            InviteFailures.of(e)
        }
    }

    /** The owner reads the requests on their own device. */
    suspend fun fetchJoinRequests(groupId: String): List<JoinRequest> {
        val db = firestore ?: return emptyList()
        return try {
            withTimeout(SYNC_TIMEOUT_MS) {
                db.collection("groups").document(groupId)
                    .collection("join_requests").get().await().documents.mapNotNull { doc ->
                        val uid = doc.getString("uid") ?: doc.id
                        val email = doc.getString("email") ?: return@mapNotNull null
                        JoinRequest(
                            groupId = doc.getString("groupId") ?: groupId,
                            uid = uid,
                            email = email,
                            name = doc.getString("name").orEmpty(),
                            requestedAt = doc.getLong("requestedAt") ?: 0L,
                            token = doc.getString("token").orEmpty()
                        )
                    }
            }
        } catch (e: Exception) {
            AppLog.w(TAG, "Join requests for $groupId could not be read", e)
            emptyList()
        }
    }

    suspend fun deleteJoinRequest(groupId: String, uid: String) {
        val db = firestore ?: return
        try {
            withTimeout(SYNC_TIMEOUT_MS) {
                db.collection("groups").document(groupId)
                    .collection("join_requests").document(uid).delete().await()
            }
        } catch (e: Exception) {
            AppLog.w(TAG, "Failed to delete the join request $groupId/$uid", e)
        }
    }

    /**
     * Restore safety: reads the cloud timestamps and deletion marks for the
     * rows in a backup file, before the file is written to the phone.
     * Returns null when the cloud cannot be read; the restore then stays
     * local-only and writes nothing dirty.
     */
    suspend fun fetchRestoreSnapshot(groupIds: List<String>): RestoreCloudSnapshot? {
        val user = auth?.currentUser ?: return null
        val db = firestore ?: return null
        return try {
            withTimeout(SYNC_TIMEOUT_MS) {
                val updatedAt = mutableMapOf<String, Long>()
                val deleted = mutableSetOf<String>()
                val deletedExpenses = mutableMapOf<String, Set<String>>()

                val ownCollections = linkedMapOf<String, (String) -> String>(
                    "expenses" to RestoreKeys::expense,
                    "incomes" to RestoreKeys::income,
                    "investments" to RestoreKeys::investment,
                    "recurring_expenses" to RestoreKeys::recurring
                )
                for ((collection, keyOf) in ownCollections) {
                    val docs = db.collection("users").document(user.uid)
                        .collection(collection).get().await()
                    for (doc in docs.documents) {
                        val stamp = (doc.get("updatedAt") as? Number)?.toLong() ?: continue
                        updatedAt[keyOf(doc.id)] = stamp
                    }
                }

                val tombstones = db.collection("deleted_groups").get().await()
                for (doc in tombstones.documents) {
                    deleted += RestoreKeys.group(doc.id)
                }
                // R14: personal deletion tombstones (cloud + still-pending local).
                val personalDocs = db.collection("users").document(user.uid)
                    .collection(PersonalDeletePolicy.CLOUD_COLLECTION).get().await()
                for (doc in personalDocs.documents) {
                    doc.getString("key")?.takeIf { it.isNotBlank() }?.let { deleted += it }
                }
                deleted += pendingDeletes(appContextFor(null))

                for (groupId in groupIds) {
                    val doc = try {
                        db.collection("groups").document(groupId).get().await()
                    } catch (e: Exception) {
                        AppLog.w(TAG, "Restore snapshot: group $groupId is not readable", e)
                        continue
                    }
                    if (!doc.exists()) continue
                    val stamp = (doc.get("updatedAt") as? Number)?.toLong()
                    if (stamp != null) updatedAt[RestoreKeys.group(groupId)] = stamp
                    val ids = (doc.get("deletedExpenseIds") as? List<*>)
                        ?.mapNotNull { it as? String }
                        ?.toSet()
                        .orEmpty()
                    if (ids.isNotEmpty()) deletedExpenses[groupId] = ids
                }

                RestoreCloudSnapshot(
                    updatedAt = updatedAt,
                    deleted = deleted,
                    groupDeletedExpenseIds = deletedExpenses
                )
            }
        } catch (e: Exception) {
            AppLog.w(TAG, "Restore snapshot could not be read; the restore stays local", e)
            null
        }
    }

    /**
     * Deletes every cloud record of the account: private data, the public
     * lookup entry, the approval requests and the shared group memberships,
     * plus the subcollections of a group that only this account owned.
     *
     * Returns the steps that failed. The caller must not delete the auth user
     * when a step failed, or the records left behind can never be removed from
     * the app again.
     */
    suspend fun deleteUserCloudData(uid: String): AccountDeletionResult {
        val db = firestore ?: return AccountDeletionResult(
            mapOf(AccountDeletion.PRIVATE_DATA to listOf("no cloud connection"))
        )
        val userRef = db.collection("users").document(uid)
        val userDoc = try { userRef.get().await() } catch (_: Exception) { null }
        val userEmail = userDoc?.getString("email")?.lowercase()?.trim()
            ?: auth?.currentUser?.email?.lowercase()?.trim()

        val eraser = object : AccountEraser {
            override suspend fun deletePrivateData(uid: String, email: String?) = deletePrivateDataFor(uid)
            override suspend fun deleteReceiptImages(uid: String, email: String?) = deleteReceiptImagesFor(uid)
            override suspend fun deleteLookup(uid: String, email: String?) = deleteLookupFor(email)
            override suspend fun deleteApprovalRequests(uid: String, email: String?) = deleteApprovalRequestsFor(email)
            override suspend fun leaveGroupsAndCleanup(uid: String, email: String?) = leaveSharedGroupsFor(uid, email)
        }
        return AccountDeletion.run(uid, userEmail, eraser)
    }

    private suspend fun deletePrivateDataFor(uid: String): List<String> {
        val db = firestore ?: return listOf("no cloud connection")
        val failures = mutableListOf<String>()
        val userRef = db.collection("users").document(uid)
        val collections = listOf(
            "expenses", "incomes", "groups", "budgets",
            "recurring_expenses", "investments", "incoming_notifications",
            PersonalDeletePolicy.CLOUD_COLLECTION
        )
        try {
            withTimeout(SYNC_TIMEOUT_MS * 2) {
                for (colName in collections) {
                    try {
                        val snapshot = userRef.collection(colName).get().await()
                        for (doc in snapshot.documents) {
                            doc.reference.delete().await()
                        }
                    } catch (e: Exception) {
                        AppLog.e(TAG, "Failed deleting subcollection $colName for $uid", e)
                        failures += "users/$uid/$colName"
                    }
                }
                // The account document holds the name, email and payment handles.
                try {
                    userRef.delete().await()
                } catch (e: Exception) {
                    AppLog.e(TAG, "Failed deleting the account document for $uid", e)
                    failures += "users/$uid"
                }
            }
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed deleting private data for $uid", e)
            failures += "users/$uid"
        }
        return failures
    }

    /** Removes every personal receipt photo of the account. */
    private suspend fun deleteReceiptImagesFor(uid: String): List<String> {
        return try {
            var failed = false
            ReceiptCleanup.onAccountDeleted(uid) { folder ->
                try {
                    deleteReceiptFolder(folder)
                } catch (e: Exception) {
                    AppLog.e(TAG, "Failed deleting the receipt folder $folder", e)
                    failed = true
                }
            }
            if (failed) listOf(ReceiptStorage.personalFolder(uid)) else emptyList()
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed deleting receipt images for $uid", e)
            listOf(ReceiptStorage.personalFolder(uid))
        }
    }

    /**
     * R54: the lookup document id is the lowercase email. Read and delete only
     * that exact document; the collection cannot be listed by the client.
     * Returns true when the document existed and was deleted.
     */
    internal suspend fun deleteExactLookupDocument(
        email: String?,
        documentExists: suspend (String) -> Boolean,
        deleteDocument: suspend (String) -> Unit
    ): Boolean {
        val address = email?.trim()?.lowercase().orEmpty()
        if (address.isBlank()) return false
        if (!documentExists(address)) return false
        deleteDocument(address)
        return true
    }

    /** Removes the public lookup entry that Find Friends reads by email. */
    private suspend fun deleteLookupFor(email: String?): List<String> {
        val db = firestore ?: return listOf("no cloud connection")
        val address = email?.lowercase()?.trim().orEmpty()
        if (address.isBlank()) return emptyList()
        val failures = mutableListOf<String>()
        try {
            withTimeout(SYNC_TIMEOUT_MS) {
                deleteExactLookupDocument(
                    email = address,
                    documentExists = { id ->
                        db.collection("user_lookup").document(id).get().await().exists()
                    },
                    deleteDocument = { id ->
                        db.collection("user_lookup").document(id).delete().await()
                    }
                )
            }
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed deleting the lookup entry for $address", e)
            failures += "user_lookup/$address"
        }
        return failures
    }

    /** Removes the requests this account sent and the ones addressed to it. */
    private suspend fun deleteApprovalRequestsFor(email: String?): List<String> {
        val db = firestore ?: return listOf("no cloud connection")
        val address = email?.lowercase()?.trim().orEmpty()
        if (address.isBlank()) return emptyList()
        val failures = mutableListOf<String>()
        for (field in listOf("requestedByEmail", "ownerEmail")) {
            try {
                withTimeout(SYNC_TIMEOUT_MS) {
                    val matches = db.collection("approval_requests").whereEqualTo(field, address).get().await()
                    for (doc in matches.documents) {
                        doc.reference.delete().await()
                    }
                }
            } catch (e: Exception) {
                AppLog.e(TAG, "Failed deleting approval requests by $field for $address", e)
                failures += "approval_requests/$field"
            }
        }
        return failures
    }

    /**
     * A shared group keeps its history for the other members; a group that only
     * this account owned is deleted with its expense and activity subcollections.
     */
    private suspend fun leaveSharedGroupsFor(uid: String, email: String?): List<String> {
        val db = firestore ?: return listOf("no cloud connection")
        val failures = mutableListOf<String>()
        val selfNames = listOfNotNull(auth?.currentUser?.displayName)
        val address = email?.lowercase()?.trim().orEmpty()

        val docs = mutableListOf<com.google.firebase.firestore.DocumentSnapshot>()
        try {
            withTimeout(SYNC_TIMEOUT_MS) {
                docs += db.collection("groups").whereArrayContains("memberUids", uid).get().await().documents
                if (address.isNotBlank()) {
                    docs += db.collection("groups")
                        .whereArrayContains("memberEmails", address).get().await().documents
                }
            }
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed reading shared groups for $uid", e)
            return failures + "groups/lookup"
        }

        for (doc in docs.distinctBy { it.id }) {
            val group = try {
                doc.toObject(Group::class.java)?.withDocumentId(doc.id)
            } catch (e: Exception) {
                AppLog.e(TAG, "Unreadable shared group ${doc.id} during account deletion", e)
                null
            }
            if (group == null) {
                // Without a readable member list the account cannot be removed
                // safely from this group, so the caller stops before the auth
                // user is deleted and this group stays reported.
                failures += "groups/${doc.id}"
                continue
            }
            try {
                withTimeout(SYNC_TIMEOUT_MS) {
                    if (hasNoOtherMembers(group, uid, email, selfNames)) {
                        deleteGroupSubcollections(doc.id)
                        doc.reference.delete().await()
                    } else {
                        val cleaned = GroupSelfRemoval.withoutSelf(group, uid, address)
                        doc.reference.update(
                            mapOf(
                                "memberUids" to cleaned.memberUids,
                                "memberEmails" to cleaned.memberEmails,
                                "members" to cleaned.members,
                                "pendingMembers" to cleaned.pendingMembers,
                                "memberAccounts" to cleaned.memberAccounts,
                                "updatedAt" to CloudClock.now()
                            )
                        ).await()
                    }
                }
            } catch (e: Exception) {
                AppLog.e(TAG, "Failed removing $uid from group ${doc.id}", e)
                failures += "groups/${doc.id}"
            }
        }
        return failures
    }

    /**
     * Firestore does not delete subcollections with their parent document.
     * Called before the group document goes, while membership still passes the
     * rules check.
     */
    private suspend fun deleteGroupSubcollections(groupId: String) {
        val db = firestore ?: return
        for (colName in listOf("expenses", "activityLogs")) {
            val docs = db.collection("groups").document(groupId).collection(colName).get().await()
            for (doc in docs.documents) {
                doc.reference.delete().await()
            }
        }
    }

    suspend fun clearCloudDataPreservingSharedGroups(uid: String, email: String?) {
        val db = firestore ?: return
        try {
            withTimeout(SYNC_TIMEOUT_MS * 2) {
                val userRef = db.collection("users").document(uid)

                // 1. Delete personal collections (R15: include investments,
                // deletion tombstones, receipt photos, lookup and approvals)
                val personalCollections = listOf(
                    "expenses", "incomes", "budgets", "recurring_expenses",
                    "incoming_notifications", "investments", PersonalDeletePolicy.CLOUD_COLLECTION
                )
                for (colName in personalCollections) {
                    try {
                        val snapshot = userRef.collection(colName).get().await()
                        for (doc in snapshot.documents) {
                            doc.reference.delete().await()
                        }
                    } catch (e: Exception) {
                        AppLog.e(TAG, "Failed deleting personal subcollection $colName for $uid", e)
                    }
                }
                deleteReceiptImagesFor(uid)
                deleteLookupFor(email)
                deleteApprovalRequestsFor(email)

                // 2. Handle groups: keep shared groups (with other members) intact by removing user from them, delete personal groups (no other members)
                try {
                    val userGroupsSnapshot = userRef.collection("groups").get().await()
                    for (groupDoc in userGroupsSnapshot.documents) {
                        val group = groupDoc.toObject(Group::class.java)?.withDocumentId(groupDoc.id)
                        val selfNames = listOfNotNull(auth?.currentUser?.displayName)
                        val hasOthers = group != null && !hasNoOtherMembers(group, uid, email, selfNames)

                        if (hasOthers && group != null) {
                            // Shared group: remove this user by uid/email, keep the
                            // group, its members and its history for everyone else.
                            groupDoc.reference.delete().await()
                            val cleaned = GroupSelfRemoval.withoutSelf(group, uid, email)
                            db.collection("groups").document(group.id).update(
                                mapOf(
                                    "memberUids" to cleaned.memberUids,
                                    "memberEmails" to cleaned.memberEmails,
                                    "members" to cleaned.members,
                                    "pendingMembers" to cleaned.pendingMembers,
                                    "memberAccounts" to cleaned.memberAccounts,
                                    "updatedAt" to CloudClock.now()
                                )
                            ).await()
                        } else if (group == null) {
                            // Unreadable link document: drop only this user's copy.
                            // The shared document is left untouched.
                            groupDoc.reference.delete().await()
                            AppLog.w(TAG, "Skipped unreadable group ${groupDoc.id} during clear app data")
                        } else {
                            // Personal group: delete the shared document only after
                            // confirming against the SHARED copy that no other member
                            // remains. The user's own link copy can be stale.
                            groupDoc.reference.delete().await()
                            val rootRef = db.collection("groups").document(group.id)
                            val rootGroup = try {
                                val rootSnap = rootRef.get().await()
                                if (rootSnap.exists()) rootSnap.toObject(Group::class.java)?.withDocumentId(rootSnap.id) else null
                            } catch (e: Exception) {
                                AppLog.w(TAG, "Root group read failed for ${group.id} — keeping the shared copy", e)
                                group
                            }
                            if (rootGroup != null && hasNoOtherMembers(rootGroup, uid, email, selfNames)) {
                                try {
                                    rootRef.delete().await()
                                } catch (_: Exception) {}
                            }
                        }
                    }
                } catch (e: Exception) {
                    AppLog.e(TAG, "Failed handling groups during clear app data for $uid", e)
                }

                userRef.delete().await()
            }
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed clearCloudDataPreservingSharedGroups for $uid", e)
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
                        val group = snapshot.toObject(Group::class.java)?.withDocumentId(snapshot.id)
                        if (group != null) {
                            onGroupUpdated(group)
                        }
                    } catch (e: Exception) {
                        AppLog.e(TAG, "Failed to parse realtime group update", e)
                    }
                }
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed listenForRealtimeGroupUpdates", e)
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
                                        AppLog.e(TAG, "Failed saving incoming approval request to local DB", e)
                                    }
                                    // A shade notification for a request the member
                                    // cannot open was the reported bug. Notify the
                                    // addressee only, so every approval
                                    // notification has a request behind it.
                                    showSystemNotification(context, title, body, requestId, groupId)
                                }
                            }
                        }
                    }

                    doc.reference.delete()
                }
            }
}
}
