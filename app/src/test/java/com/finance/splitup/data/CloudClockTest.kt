package com.finance.splitup.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * A phone with a wrong clock must not decide a merge on its own. The clamp uses
 * the server time, measured once and corrected.
 */
class CloudClockTest {

    @Before
    fun setUp() = CloudClock.reset()

    @After
    fun tearDown() = CloudClock.reset()

    @Test
    fun theServerClockCorrectsASlowPhone() {
        // The phone thinks it is 1:00; the server says 1:02.
        CloudClock.observeServerTime(serverMs = 120_000L, localMs = 60_000L)

        assertEquals(60_000L, CloudClock.offsetMs())
        // 1:00 on the phone is 1:02 on the server.
        assertEquals(120_000L, CloudClock.now(localNow = 60_000L))
    }

    @Test
    fun theServerClockCorrectsAFastPhone() {
        CloudClock.observeServerTime(serverMs = 60_000L, localMs = 180_000L)

        assertEquals(-120_000L, CloudClock.offsetMs())
        // 3:00 on the phone is 1:00 on the server.
        assertEquals(60_000L, CloudClock.now(localNow = 180_000L))
    }

    @Test
    fun aStampFromTheFutureIsPulledBackToTheServerTime() {
        val serverNow = 1_000_000L

        assertEquals(
            serverNow,
            SyncTime.clamp(timestamp = serverNow + 10 * 60 * 1000L, serverNowMs = serverNow)
        )
    }

    @Test
    fun aSmallLeadIsTolerated() {
        val serverNow = 1_000_000L

        assertEquals(serverNow + 1_000L, SyncTime.clamp(timestamp = serverNow + 1_000L, serverNowMs = serverNow))
    }

    @Test
    fun aSlowPhoneKeepsItsOlderStamp() {
        val serverNow = 1_000_000L

        // A row written five minutes ago is a real older edit, not a bad clock.
        assertEquals(serverNow - 300_000L, SyncTime.clamp(serverNow - 300_000L, serverNow))
    }

    @Test
    fun aZeroServerTimeIsIgnored() {
        CloudClock.observeServerTime(serverMs = 0L, localMs = 60_000L)

        assertEquals(0L, CloudClock.offsetMs())
    }

    @Test
    fun theOffsetIsMeasuredAgainAfterTheInterval() {
        CloudClock.observeServerTime(serverMs = 120_000L, localMs = 60_000L)

        assertFalse(CloudClock.needsMeasurement(localNow = 60_000L + 1_000L))
        assertTrue(CloudClock.needsMeasurement(localNow = 60_000L + CloudClock.MEASURE_INTERVAL_MS + 1L))
    }
}
