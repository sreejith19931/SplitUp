package com.finance.splitup.data

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A KeyStore fault must not delete the stored file, and must never drop the app
 * to a plain preferences file on disk.
 */
class EncryptedPrefsRecoveryTest {

    private val encrypted = InMemorySharedPreferences(mapOf("mode" to "encrypted"))
    private val memory = InMemorySharedPreferences()

    @Test
    fun aWorkingStoreIsUsedAndTheKeyIsNotReset() {
        var resets = 0

        val result = EncryptedPrefs.recover(
            createEncrypted = { encrypted },
            resetKey = { resets++ },
            memory = { memory }
        )

        assertSame(encrypted, result)
        assertEquals(0, resets)
        assertEquals("encrypted", result.getString("mode", null))
    }

    @Test
    fun aBrokenKeyIsRebuiltOnceAndTheStoreOpensAgain() {
        var attempts = 0
        var resets = 0

        val result = EncryptedPrefs.recover(
            createEncrypted = {
                attempts++
                if (attempts == 1) throw java.security.KeyStoreException("key gone") else encrypted
            },
            resetKey = { resets++ },
            memory = { memory }
        )

        assertSame(encrypted, result)
        assertEquals(1, resets)
        assertEquals(2, attempts)
    }

    @Test
    fun twoFailuresKeepTheAppInMemoryAndNeverOnDisk() {
        val failures = mutableListOf<String>()
        var resets = 0

        val result = EncryptedPrefs.recover(
            createEncrypted = { throw java.security.UnrecoverableKeyException("bad key") },
            resetKey = { resets++ },
            memory = { memory },
            onFailure = { message, _ -> failures += message }
        )

        // The result is the memory store, not a plain preferences instance.
        assertSame(memory, result)
        assertEquals(1, resets)
        assertEquals(2, failures.size)
        assertTrue(failures.first().contains("did not open"))
    }

    @Test
    fun theMemoryStoreStillWorksForTheSession() {
        val store: SharedPreferences = EncryptedPrefs.recover(
            createEncrypted = { throw IllegalStateException("no key") },
            resetKey = {},
            memory = { memory }
        )

        store.edit().putBoolean("lock", true).commit()

        assertTrue(store.getBoolean("lock", false))
    }
}
