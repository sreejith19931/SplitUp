package com.finance.splitup.data

/**
 * What the phone knows about the cloud copies while a backup file is restored.
 *
 * The restore must never replace newer cloud data and must never bring back a
 * row the cloud has deleted. This snapshot carries the cloud timestamps and the
 * deletion marks, so [BackupRestorePolicy] can decide each row without a
 * network call per row.
 */
data class RestoreCloudSnapshot(
    /** Key ([RestoreKeys]) to the cloud `updatedAt` of that row. */
    val updatedAt: Map<String, Long> = emptyMap(),
    /** Keys ([RestoreKeys]) the cloud has deleted. */
    val deleted: Set<String> = emptySet(),
    /** Group id to the expense ids the cloud group lists as deleted. */
    val groupDeletedExpenseIds: Map<String, Set<String>> = emptyMap()
)

/** Stable keys for [RestoreCloudSnapshot]. One shape for every collection. */
object RestoreKeys {
    fun expense(id: String) = "expense/$id"
    fun income(id: String) = "income/$id"
    fun investment(id: String) = "investment/$id"
    fun recurring(id: String) = "recurring/$id"
    fun group(id: String) = "group/$id"
    fun groupExpense(groupId: String, expenseId: String) = "groupExpense/$groupId/$expenseId"
}

enum class RestoreDecision {
    RESTORE,
    /** The cloud copy is newer than the backup row. */
    SKIP_NEWER_CLOUD,
    /** This phone already has a newer copy than the backup row. */
    SKIP_NEWER_LOCAL,
    /** The row is deleted in the cloud or on this phone. */
    SKIP_DELETED
}

/**
 * Decides one backup row. A null snapshot means the cloud could not be read:
 * then only the local copy is compared, and the caller still writes the row
 * without the dirty flag, so it can never push over the cloud.
 */
object BackupRestorePolicy {

    fun decide(
        key: String,
        backupUpdatedAt: Long,
        localUpdatedAt: Long?,
        snapshot: RestoreCloudSnapshot?
    ): RestoreDecision {
        if (snapshot != null && key in snapshot.deleted) return RestoreDecision.SKIP_DELETED
        val cloudUpdatedAt = snapshot?.updatedAt?.get(key)
        if (cloudUpdatedAt != null && cloudUpdatedAt > backupUpdatedAt) return RestoreDecision.SKIP_NEWER_CLOUD
        if (localUpdatedAt != null && localUpdatedAt > backupUpdatedAt) return RestoreDecision.SKIP_NEWER_LOCAL
        return RestoreDecision.RESTORE
    }

    /**
     * The expense list a restored group may keep: the backup rows minus the
     * ones the cloud group deleted, and minus the ones this phone or the cloud
     * holds in a newer version.
     */
    fun groupExpensesToRestore(
        groupId: String,
        backupExpenses: List<GroupExpense>,
        localExpenses: List<GroupExpense>,
        snapshot: RestoreCloudSnapshot?
    ): List<GroupExpense> {
        val localById = localExpenses.associateBy { it.id }
        val cloudDeleted = snapshot?.groupDeletedExpenseIds?.get(groupId).orEmpty()
        return backupExpenses.filter { expense ->
            if (expense.id in cloudDeleted) return@filter false
            val local = localById[expense.id]
            if (local != null && local.updatedAt > expense.updatedAt) return@filter false
            val cloud = snapshot?.updatedAt?.get(RestoreKeys.groupExpense(groupId, expense.id))
            !(cloud != null && cloud > expense.updatedAt)
        }
    }

    /**
     * The expense list a restored group must end up with: the backup rows
     * merged with the phone's own rows by id, newest wins, local-only rows are
     * kept and rows deleted in the cloud stay deleted. Restoring an older file
     * must never erase a newer or local-only group expense.
     */
    fun mergeGroupExpenses(
        groupId: String,
        backupExpenses: List<GroupExpense>,
        localExpenses: List<GroupExpense>,
        snapshot: RestoreCloudSnapshot?
    ): List<GroupExpense> {
        val cloudDeleted = snapshot?.groupDeletedExpenseIds?.get(groupId).orEmpty()
        val merged = LinkedHashMap<String, GroupExpense>()
        // Start from local rows that are not tombstoned, so local-only rows survive.
        for (local in localExpenses) {
            if (local.id in cloudDeleted) continue
            merged[local.id] = local
        }
        // Only backup rows that may restore (not deleted, not newer locally/cloud).
        val allowed = groupExpensesToRestore(groupId, backupExpenses, localExpenses, snapshot)
        for (row in allowed) {
            val existing = merged[row.id]
            if (existing == null || row.updatedAt >= existing.updatedAt) {
                merged[row.id] = row
            }
        }
        return merged.values.toList()
    }
}
