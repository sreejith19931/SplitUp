package com.finance.splitup.data

/**
 * One way to remove the cloud records of an account. Split from the Firestore
 * code so the order and the failure handling can be tested without a network.
 * Each function returns the records it could not delete.
 */
interface AccountEraser {
    suspend fun deletePrivateData(uid: String, email: String?): List<String>

    /** Receipt photos in Storage. A default keeps older test doubles working. */
    suspend fun deleteReceiptImages(uid: String, email: String?): List<String> = emptyList()

    suspend fun deleteLookup(uid: String, email: String?): List<String>
    suspend fun deleteApprovalRequests(uid: String, email: String?): List<String>
    suspend fun leaveGroupsAndCleanup(uid: String, email: String?): List<String>
}

data class AccountDeletionResult(val failures: Map<String, List<String>>) {
    val ok: Boolean get() = failures.isEmpty()

    /** Steps that failed, in the plain words the user sees. */
    val failedSteps: List<String> get() = failures.keys.toList()

    val firstProblem: String
        get() = failures.entries.firstOrNull()?.value?.firstOrNull() ?: ""
}

/**
 * Removes every cloud record of an account. All steps run even when one fails,
 * so as much as possible is cleared. The caller must not delete the auth user
 * when a step failed, because after that the remaining records can no longer
 * be removed from the app.
 */
object AccountDeletion {
    const val PRIVATE_DATA = "your private data"
    const val RECEIPTS = "your receipt images"
    const val LOOKUP = "your profile entry"
    const val APPROVALS = "your approval requests"
    const val GROUPS = "your group memberships"

    suspend fun run(uid: String, email: String?, eraser: AccountEraser): AccountDeletionResult {
        val failures = linkedMapOf<String, List<String>>()

        suspend fun step(label: String, block: suspend () -> List<String>) {
            val failed = try {
                block()
            } catch (e: Exception) {
                listOf(e.localizedMessage ?: e.javaClass.simpleName)
            }
            if (failed.isNotEmpty()) failures[label] = failed
        }

        step(PRIVATE_DATA) { eraser.deletePrivateData(uid, email) }
        step(RECEIPTS) { eraser.deleteReceiptImages(uid, email) }
        step(LOOKUP) { eraser.deleteLookup(uid, email) }
        step(APPROVALS) { eraser.deleteApprovalRequests(uid, email) }
        step(GROUPS) { eraser.leaveGroupsAndCleanup(uid, email) }
        return AccountDeletionResult(failures)
    }

    /**
     * Plain words for a delete that stopped. Every step ran, so some records
     * may already be gone; the message says the account still exists and names
     * the failed steps without claiming that nothing changed.
     */
    fun notDeletedMessage(result: AccountDeletionResult): String {
        val where = result.failedSteps.joinToString(" and ")
        return "Your account was not deleted. SplitUp could not remove $where from the cloud. " +
            "Some records may already have been removed. Check your internet connection and try again."
    }
}
