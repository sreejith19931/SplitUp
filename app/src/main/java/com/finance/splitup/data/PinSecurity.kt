package com.finance.splitup.data

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * PIN hashing for the app's fallback unlock PIN.
 *
 * History: PINs were stored as an unsalted SHA-256 hex digest. A 4-digit PIN
 * space is only 10,000 values, so an unsalted hash is trivially brute-forceable
 * if the preferences file is ever exposed. New PINs use PBKDF2-HMAC-SHA256 with
 * a random per-PIN salt; legacy hashes are transparently verified and upgraded
 * to the new format on the next successful unlock.
 */
object PinSecurity {

    private const val PREFIX = "pbkdf2"
    private const val ITERATIONS = 120_000
    private const val KEY_LENGTH_BITS = 256
    private const val SALT_BYTES = 16

    /** Hashes a PIN in the current (salted PBKDF2) format. Returns null on crypto failure or blank pin. */
    fun hash(pin: String): String? {
        if (pin.isBlank()) return null
        return try {
            val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
            val digest = pbkdf2(pin, salt, ITERATIONS)
            // Format: pbkdf2$<iterations>$<saltB64>$<hashB64>
            PREFIX + "$" + ITERATIONS + "$" + b64(salt) + "$" + b64(digest)
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Verifies a PIN against the stored value. Understands the current PBKDF2
     * format, the legacy unsalted SHA-256 hex format, and (for the oldest
     * installs) a plaintext stored PIN.
     */
    fun verify(pin: String, stored: String?): Boolean {
        if (pin.isBlank() || stored.isNullOrBlank()) return false
        return try {
            when {
                stored.startsWith(PREFIX + "$") -> {
                    val parts = stored.split("$")
                    // Expected: [pbkdf2, iterations, salt, hash]
                    if (parts.size != 4) return false
                    val iterations = parts[1].toInt()
                    val salt = unb64(parts[2])
                    val expected = unb64(parts[3])
                    val actual = pbkdf2(pin, salt, iterations)
                    // Constant-time comparison
                    MessageDigest.isEqual(expected, actual)
                }
                stored == legacyHash(pin) -> true
                else -> pin == stored // oldest format: plaintext
            }
        } catch (_: Exception) {
            false
        }
    }

    /** True when [stored] is a legacy (unsalted SHA-256 or plaintext) value that should be upgraded. */
    fun needsUpgrade(stored: String?): Boolean {
        return stored != null && !stored.startsWith(PREFIX + "$")
    }

    private val COMMON_WEAK_PINS = setOf(
        "0000", "1111", "2222", "3333", "4444", "5555", "6666", "7777", "8888", "9999",
        "1234", "4321", "0123", "9876", "6789", "1212", "2121", "1122", "1313",
        "2580", "0852", "2468", "8642", "1004", "2000", "6969", "0420"
    )

    /**
     * True when a 4-digit PIN is easy to guess: a common PIN, one repeated digit,
     * or four digits in a row (1234, 6789, 3210). Anything that is not 4 digits
     * is rejected elsewhere, so this returns false for it.
     */
    fun isWeakPin(pin: String): Boolean {
        if (pin.length != 4 || pin.any { !it.isDigit() }) return false
        if (pin in COMMON_WEAK_PINS) return true
        val digits = pin.map { it - '0' }
        if (digits.toSet().size == 1) return true
        val ascending = digits.zipWithNext().all { (a, b) -> b == (a + 1) % 10 }
        val descending = digits.zipWithNext().all { (a, b) -> b == (a + 9) % 10 }
        return ascending || descending
    }

    /**
     * Seconds to wait after [failedAttempts] wrong PIN entries. The first four
     * tries are free, then the wait backs off from 30 s up to 5 minutes.
     */
    fun lockoutSeconds(failedAttempts: Int): Long = when {
        failedAttempts < 5 -> 0L
        failedAttempts == 5 -> 30L
        failedAttempts == 6 -> 60L
        failedAttempts == 7 -> 120L
        failedAttempts == 8 -> 240L
        else -> 300L
    }

    /** Message shown on the lock screen after a wrong PIN. */
    fun lockoutMessage(failedAttempts: Int): String {
        val seconds = lockoutSeconds(failedAttempts)
        if (seconds <= 0L) return "Incorrect PIN"
        return if (seconds < 60L) "Too many attempts. Try again in $seconds seconds."
        else "Too many attempts. Try again in ${seconds / 60} minutes."
    }

    /** Legacy unsalted SHA-256 hex digest — kept only for verifying/migrating old stored PINs. */
    fun legacyHash(pin: String): String {
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            val bytes = digest.digest(pin.toByteArray(Charsets.UTF_8))
            bytes.joinToString("") { "%02x".format(it) }
        } catch (_: Exception) {
            pin
        }
    }

    private fun pbkdf2(pin: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, KEY_LENGTH_BITS)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }

    private fun b64(bytes: ByteArray): String =
        java.util.Base64.getEncoder().encodeToString(bytes)

    private fun unb64(value: String): ByteArray =
        java.util.Base64.getDecoder().decode(value)
}
