package com.finance.splitup.data

import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The sync worker runs without the activity and cannot open the encrypted
 * preferences. It must keep its own file, or it writes plain keys into the
 * file EncryptedPrefs opens with a Keystore key.
 */
class CloudSyncWorkerPrefsTest {

    @Test
    fun theWorkerKeepsItsOwnPreferencesFile() {
        assertNotEquals(CloudSyncWorker.ENCRYPTED_PREFS_NAME, CloudSyncWorker.PREFS_NAME)
        assertTrue(CloudSyncWorker.PREFS_NAME.isNotBlank())
    }

    @Test
    fun theEncryptedFileNameIsStillTheOneTheAppUses() {
        // If this name changes, the worker guard above must change with it.
        assertTrue(CloudSyncWorker.ENCRYPTED_PREFS_NAME == "splitup_sync_prefs")
    }
}
