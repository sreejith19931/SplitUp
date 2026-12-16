package com.finance.splitup.data

import android.content.Context
import java.io.File

/**
 * One full local wipe for sign-out, remote sign-out and account deletion (R20).
 * A shared phone must not leak the previous account's pending payments, receipt
 * photos, recent friends or per-user settings to the next account.
 */
object LocalDataWipe {
    /** Keys removed by the shared wipe; exposed for tests (R20). */
    internal fun shouldRemovePrefKey(key: String): Boolean =
        key in setOf(
            "recent_friends", "dismissed_notifications", "pending_personal_deletes",
            "default_currency", "theme_mode", "biometrics_enabled",
            "biometric_timeout_mins", "guest_mode", "biometric_timeout"
        ) || key.startsWith("notified_joined_") || key.startsWith("has_completed_onboarding") ||
            key.startsWith("onboarding")

    fun wipe(context: Context) {
        val app = context.applicationContext
        try { PendingPaymentStore.clearAll(app) } catch (_: Exception) {}
        try {
            val dir = File(app.filesDir, "receipts")
            dir.listFiles()?.forEach { it.delete() }
        } catch (_: Exception) {}
        try {
            File(app.filesDir, AppLog.CRASH_FILE).delete()
        } catch (_: Exception) {}
        try {
            EncryptedPrefs.getPreferences(app, "splitup_prefs").edit().clear().commit()
        } catch (_: Exception) {}
        try {
            val sync = EncryptedPrefs.getPreferences(app, SyncPrefs.FILE)
            sync.edit().clear().commit()
        } catch (_: Exception) {}
        try {
            SyncPrefs.get(app).edit().clear().commit()
        } catch (_: Exception) {}
        try {
            val prefs = EncryptedPrefs.getPreferences(app, "splitup_prefs")
            val all = prefs.all.keys.filter(::shouldRemovePrefKey)
            val editor = prefs.edit()
            all.forEach { editor.remove(it) }
            editor.commit()
        } catch (_: Exception) {}
        try { PushFailures.clearAll(app) } catch (_: Exception) {}
    }
}

/** R22: a fresh process must never restore the unlocked flag. */
object AppLockPolicy {
    fun unlockedAfterFreshProcess(lockEnabled: Boolean): Boolean = !lockEnabled
}
