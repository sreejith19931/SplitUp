package com.finance.splitup.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A backup file with a password must open only with that password, and a plain
 * backup must keep working.
 */
class BackupCryptoTest {

    private val payload = """{"expenses":[{"title":"Rent","amount":1200.0}],"groups":[{"name":"Trip"}]}"""

    @Test
    fun aProtectedBackupOpensWithItsOwnPassword() {
        val file = BackupCrypto.encrypt(payload, "correct horse")

        assertTrue(BackupCrypto.isEncrypted(file))
        assertEquals(payload, BackupCrypto.decrypt(file, "correct horse"))
    }

    @Test
    fun theFileHoldsNoReadableNameOrAmount() {
        val file = BackupCrypto.encrypt(payload, "correct horse")

        assertFalse(file.contains("Rent"))
        assertFalse(file.contains("1200"))
        assertFalse(file.contains("Trip"))
    }

    @Test
    fun aWrongPasswordIsReportedAsAWrongPassword() {
        val file = BackupCrypto.encrypt(payload, "correct horse")

        val error = runCatching { BackupCrypto.decrypt(file, "wrong horse") }.exceptionOrNull()

        assertTrue(error is BackupCrypto.WrongPasswordException)
    }

    @Test
    fun aChangedFileIsNotAccepted() {
        val file = BackupCrypto.encrypt(payload, "correct horse")
        val lines = file.lines().toMutableList()
        val body = lines[3].toCharArray()
        body[0] = if (body[0] == 'A') 'B' else 'A'
        lines[3] = String(body)

        val error = runCatching { BackupCrypto.decrypt(lines.joinToString("\n"), "correct horse") }.exceptionOrNull()

        // The file is refused: a changed byte can never open silently.
        assertTrue(error != null)
    }

    @Test
    fun twoBackupsOfTheSameDataDiffer() {
        val first = BackupCrypto.encrypt(payload, "correct horse")
        val second = BackupCrypto.encrypt(payload, "correct horse")

        // A fresh salt and IV each time: the same data never looks the same.
        assertNotEquals(first, second)
    }

    @Test
    fun aPlainBackupIsNotSeenAsEncrypted() {
        assertFalse(BackupCrypto.isEncrypted(payload))
        assertFalse(BackupCrypto.isEncrypted(""))
    }

    @Test
    fun anEmptyPasswordIsRefused() {
        assertTrue(runCatching { BackupCrypto.encrypt(payload, "") }.isFailure)
    }

    @Test
    fun theFileHeaderIsTheFirstLine() {
        val file = BackupCrypto.encrypt(payload, "correct horse")

        assertEquals(BackupCrypto.HEADER, file.lines().first())
        assertEquals(4, file.lines().size)
    }
}
