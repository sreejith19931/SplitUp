package com.finance.splitup.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * The encrypted preferences of this app.
 *
 * Two rules:
 *  - The stored file is never deleted because of one error. A key that can be
 *    rebuilt may still read it later.
 *  - When the store cannot be opened, the app never falls back to a plain
 *    preferences file. It keeps working in memory for this session instead.
 *    A failed decrypt must not silently drop to unencrypted storage.
 */
object EncryptedPrefs {

    fun getPreferences(context: Context, name: String = "splitup_prefs"): SharedPreferences =
        recover(
            createEncrypted = { createEncryptedPrefs(context, name) },
            resetKey = { resetMasterKey() },
            memory = { InMemorySharedPreferences() },
            onFailure = { message, error -> AppLog.w("EncryptedPrefs", message, error) }
        )

    /**
     * One encrypted try, one try after rebuilding the key, then memory only.
     * Split out so the order can be tested without a KeyStore.
     */
    internal fun recover(
        createEncrypted: () -> SharedPreferences,
        resetKey: () -> Unit,
        memory: () -> SharedPreferences,
        onFailure: (String, Throwable?) -> Unit = { _, _ -> }
    ): SharedPreferences {
        try {
            return createEncrypted()
        } catch (e: Throwable) {
            onFailure("Encrypted preferences did not open", e)
        }
        try {
            // A broken KeyStore key is rebuilt. The stored file is kept.
            resetKey()
            return createEncrypted()
        } catch (e: Throwable) {
            onFailure("Encrypted preferences did not open after a key reset", e)
        }
        // Fail closed: memory only, never plain storage on disk.
        return memory()
    }

    private fun createEncryptedPrefs(context: Context, name: String): SharedPreferences {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        return EncryptedSharedPreferences.create(
            context,
            name,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    /** Removes only the KeyStore key, so it is rebuilt on the next attempt. */
    private fun resetMasterKey() {
        val keyStore = java.security.KeyStore.getInstance("AndroidKeyStore")
        keyStore.load(null)
        if (keyStore.containsAlias("_androidx_security_master_key_")) {
            keyStore.deleteEntry("_androidx_security_master_key_")
        }
    }
}
