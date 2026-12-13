package com.finance.splitup.data

/**
 * Where a receipt image lives in Firebase Storage. The upload paths are built
 * here too, so the delete path can never drift from the upload path.
 *
 *   personal expense: receipts/{uid}/{expenseId}.jpg
 *   group expense:    group_receipts/{groupId}/{expenseId}.jpg
 */
object ReceiptStorage {
    const val PERSONAL_FOLDER = "receipts"
    const val GROUP_FOLDER = "group_receipts"

    fun personalExpenseImage(uid: String, expenseId: String): String =
        "$PERSONAL_FOLDER/$uid/$expenseId.jpg"

    fun personalFolder(uid: String): String = "$PERSONAL_FOLDER/$uid"

    fun groupExpenseImage(groupId: String, expenseId: String): String =
        "$GROUP_FOLDER/$groupId/$expenseId.jpg"

    fun groupFolder(groupId: String): String = "$GROUP_FOLDER/$groupId"
}

/**
 * The delete side of receipt images. Every delete of a row that can own a
 * receipt photo calls one of these, so no photo outlives its row.
 *
 * The two functions take the real Storage calls as parameters, so the paths
 * and the "one file or the whole folder" decision can be tested without
 * Firebase.
 */
object ReceiptCleanup {

    /** A personal expense row is gone: remove its one photo. */
    suspend fun onExpenseDeleted(
        uid: String,
        expenseId: String,
        deleteFile: suspend (String) -> Unit
    ) {
        if (uid.isBlank() || expenseId.isBlank()) return
        deleteFile(ReceiptStorage.personalExpenseImage(uid, expenseId))
    }

    /** A group expense row is gone: remove its one photo. */
    suspend fun onGroupExpenseDeleted(
        groupId: String,
        expenseId: String,
        deleteFile: suspend (String) -> Unit
    ) {
        if (groupId.isBlank() || expenseId.isBlank()) return
        deleteFile(ReceiptStorage.groupExpenseImage(groupId, expenseId))
    }

    /** A group is gone: remove every photo the group holds. */
    suspend fun onGroupDeleted(
        groupId: String,
        deleteFolder: suspend (String) -> Unit
    ) {
        if (groupId.isBlank()) return
        deleteFolder(ReceiptStorage.groupFolder(groupId))
    }

    /** An account is gone: remove every personal photo it holds. */
    suspend fun onAccountDeleted(
        uid: String,
        deleteFolder: suspend (String) -> Unit
    ) {
        if (uid.isBlank()) return
        deleteFolder(ReceiptStorage.personalFolder(uid))
    }
}
