package com.finance.splitup.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The three values that used to be written with plain SharedPreferences:
 * the guest-transfer flag, the cached exchange rates and the clear on sign
 * out. Each one is checked through the SyncPrefs accessors.
 */
class SyncPrefsTest {

    @Test
    fun theSyncFileHasOneName() {
        assertEquals("splitup_sync_prefs", SyncPrefs.FILE)
    }

    @Test
    fun guestTransferFlagRoundTrips() {
        val prefs = FakeSharedPreferences()
        assertFalse(SyncPrefs.isGuestTransferPending(prefs))

        SyncPrefs.setGuestTransferPending(prefs, true)
        assertTrue(SyncPrefs.isGuestTransferPending(prefs))

        SyncPrefs.setGuestTransferPending(prefs, false)
        assertFalse(SyncPrefs.isGuestTransferPending(prefs))
    }

    @Test
    fun cachedExchangeRatesRoundTrip() {
        val prefs = FakeSharedPreferences()
        assertNull(SyncPrefs.rate(prefs, "USD"))
        assertEquals(0L, SyncPrefs.ratesUpdatedAt(prefs))

        SyncPrefs.saveRate(prefs, "USD", 1.0876, 1_700_000_000_000L)

        assertEquals(1.0876, SyncPrefs.rate(prefs, "USD")!!, 1e-9)
        assertEquals(1_700_000_000_000L, SyncPrefs.ratesUpdatedAt(prefs))
        // A rate that was never saved stays absent.
        assertNull(SyncPrefs.rate(prefs, "GBP"))
    }

    @Test
    fun clearRemovesEveryValueInTheFile() {
        val prefs = FakeSharedPreferences()
        SyncPrefs.setGuestTransferPending(prefs, true)
        SyncPrefs.setLastSyncUid(prefs, "uid-1")
        SyncPrefs.saveRate(prefs, "EUR", 1.0, 42L)

        SyncPrefs.clear(prefs)

        assertFalse(SyncPrefs.isGuestTransferPending(prefs))
        assertNull(SyncPrefs.lastSyncUid(prefs))
        assertNull(SyncPrefs.rate(prefs, "EUR"))
        assertEquals(0L, SyncPrefs.ratesUpdatedAt(prefs))
    }

    @Test
    fun lastSyncUidRoundTrips() {
        val prefs = FakeSharedPreferences()
        assertNull(SyncPrefs.lastSyncUid(prefs))
        SyncPrefs.setLastSyncUid(prefs, "uid-9")
        assertEquals("uid-9", SyncPrefs.lastSyncUid(prefs))
    }
}
