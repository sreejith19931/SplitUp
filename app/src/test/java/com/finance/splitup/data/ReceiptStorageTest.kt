package com.finance.splitup.data

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A receipt photo must be deleted with the row that owns it: the path a delete
 * uses is the path the upload wrote.
 */
class ReceiptStorageTest {

    @Test
    fun theDeletePathIsTheUploadPath() {
        assertEquals("receipts/uid-1/e1.jpg", ReceiptStorage.personalExpenseImage("uid-1", "e1"))
        assertEquals(
            "group_receipts/g1/e1.jpg",
            ReceiptStorage.groupExpenseImage("g1", "e1")
        )
        assertEquals("receipts/uid-1", ReceiptStorage.personalFolder("uid-1"))
        assertEquals("group_receipts/g1", ReceiptStorage.groupFolder("g1"))
    }

    @Test
    fun aDeletedPersonalExpenseDeletesItsPhoto() = runTest {
        val deleted = mutableListOf<String>()
        ReceiptCleanup.onExpenseDeleted("uid-1", "e1") { deleted += it }

        assertEquals(listOf("receipts/uid-1/e1.jpg"), deleted)
    }

    @Test
    fun aDeletedGroupExpenseDeletesItsPhoto() = runTest {
        val deleted = mutableListOf<String>()
        ReceiptCleanup.onGroupExpenseDeleted("g1", "e1") { deleted += it }

        assertEquals(listOf("group_receipts/g1/e1.jpg"), deleted)
    }

    @Test
    fun aDeletedGroupDeletesItsWholeFolder() = runTest {
        val deleted = mutableListOf<String>()
        ReceiptCleanup.onGroupDeleted("g1") { deleted += it }

        assertEquals(listOf("group_receipts/g1"), deleted)
    }

    @Test
    fun aDeletedAccountDeletesItsWholeFolder() = runTest {
        val deleted = mutableListOf<String>()
        ReceiptCleanup.onAccountDeleted("uid-1") { deleted += it }

        assertEquals(listOf("receipts/uid-1"), deleted)
    }

    @Test
    fun aBlankIdDeletesNothing() = runTest {
        val deleted = mutableListOf<String>()
        ReceiptCleanup.onExpenseDeleted("", "e1") { deleted += it }
        ReceiptCleanup.onGroupExpenseDeleted("g1", "") { deleted += it }
        ReceiptCleanup.onGroupDeleted("") { deleted += it }
        ReceiptCleanup.onAccountDeleted("") { deleted += it }

        assertTrue(deleted.toString(), deleted.isEmpty())
    }
}
