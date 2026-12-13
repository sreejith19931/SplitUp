package com.finance.splitup.data

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Password protection for the backup file.
 *
 * A backup without a password is plain JSON: every name, email address and
 * amount is readable by anyone who gets the file. With a password the same JSON
 * is encrypted with AES-256-GCM, and the key is derived from the password with
 * PBKDF2.
 *
 * File layout (text, four lines):
 *
 *   SPLITUP-ENCRYPTED-BACKUP-1
 *   <salt, base64>
 *   <iv, base64>
 *   <cipher text, base64>
 *
 * The layout is written down here so a later version can still open a file
 * made today.
 */
object BackupCrypto {
    const val HEADER = "SPLITUP-ENCRYPTED-BACKUP-1"

    /** A short password is easy to guess. The screen refuses less than this. */
    const val MIN_PASSWORD_LENGTH = 6

    private const val ITERATIONS = 120_000
    private const val KEY_BITS = 256
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val KEY_ALGORITHM = "PBKDF2WithHmacSHA256"

    class WrongPasswordException : Exception("The password is not correct for this backup file.")

    /** True when the text starts with the encrypted-backup header. */
    fun isEncrypted(text: String): Boolean =
        text.trimStart().lineSequence().firstOrNull()?.trim() == HEADER

    fun encrypt(plainText: String, password: String): String {
        require(password.isNotEmpty()) { "A password is required to encrypt a backup." }
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { random.nextBytes(it) }

        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(deriveKey(password, salt), "AES"),
            GCMParameterSpec(TAG_BITS, iv)
        )
        val cipherText = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))

        return listOf(
            HEADER,
            Base64.getEncoder().encodeToString(salt),
            Base64.getEncoder().encodeToString(iv),
            Base64.getEncoder().encodeToString(cipherText)
        ).joinToString("\n")
    }

    /**
     * Opens an encrypted backup. Throws [WrongPasswordException] when the
     * password does not match, so the screen can say exactly that instead of
     * "not a SplitUp backup".
     */
    fun decrypt(encryptedText: String, password: String): String {
        val lines = encryptedText.trim().lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.size != 4 || lines[0] != HEADER) {
            throw IllegalArgumentException("This file is not a password-protected SplitUp backup.")
        }
        val salt = Base64.getDecoder().decode(lines[1])
        val iv = Base64.getDecoder().decode(lines[2])
        val cipherText = Base64.getDecoder().decode(lines[3])

        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(deriveKey(password, salt), "AES"),
            GCMParameterSpec(TAG_BITS, iv)
        )
        return try {
            String(cipher.doFinal(cipherText), Charsets.UTF_8)
        } catch (e: AEADBadTagException) {
            throw WrongPasswordException()
        }
    }

    private fun deriveKey(password: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, ITERATIONS, KEY_BITS)
        return try {
            SecretKeyFactory.getInstance(KEY_ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
