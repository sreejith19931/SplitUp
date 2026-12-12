package com.finance.splitup.data

import android.content.Context
import android.content.SharedPreferences

/**
 * The one owner of the "splitup_sync_prefs" file.
 *
 * Every read and write goes through [EncryptedPrefs], so the file never holds
 * a mix of plain and encrypted values. A plain [Context.getSharedPreferences]
 * call on this file name is a bug: the values would be unreadable to the
 * encrypted reader and the other way round.
 */
object SyncPrefs {
    const val FILE = "splitup_sync_prefs"

    const val KEY_GUEST_TRANSFER = "pending_guest_transfer"
    const val KEY_LAST_SYNC_UID = "last_sync_uid"
    const val KEY_FX_PREFIX = "fx_rate_"
    const val KEY_FX_UPDATED = "fx_rates_updated_at"

    fun get(context: Context): SharedPreferences = EncryptedPrefs.getPreferences(context, FILE)

    /** Set when a guest leaves guest mode, so the uid-change wipe does not run. */
    fun setGuestTransferPending(prefs: SharedPreferences, pending: Boolean) {
        prefs.edit().putBoolean(KEY_GUEST_TRANSFER, pending).apply()
    }

    fun isGuestTransferPending(prefs: SharedPreferences): Boolean =
        prefs.getBoolean(KEY_GUEST_TRANSFER, false)

    fun setLastSyncUid(prefs: SharedPreferences, uid: String) {
        prefs.edit().putString(KEY_LAST_SYNC_UID, uid).apply()
    }

    fun lastSyncUid(prefs: SharedPreferences): String? = prefs.getString(KEY_LAST_SYNC_UID, null)

    /** One cached exchange rate, with the time it was fetched. */
    fun saveRate(prefs: SharedPreferences, code: String, value: Double, updatedAt: Long) {
        prefs.edit()
            .putString(KEY_FX_PREFIX + code, value.toString())
            .putLong(KEY_FX_UPDATED, updatedAt)
            .apply()
    }

    fun rate(prefs: SharedPreferences, code: String): Double? =
        prefs.getString(KEY_FX_PREFIX + code, null)?.toDoubleOrNull()

    fun ratesUpdatedAt(prefs: SharedPreferences): Long = prefs.getLong(KEY_FX_UPDATED, 0L)

    fun clear(prefs: SharedPreferences) {
        prefs.edit().clear().apply()
    }
}
