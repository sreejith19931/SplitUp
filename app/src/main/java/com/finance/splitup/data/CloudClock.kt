package com.finance.splitup.data

/**
 * The phone clock, corrected against the Firestore server clock.
 *
 * A merge compares timestamps, so a phone that is two minutes slow lost every
 * conflict: its newer edit looked older. The clamp only covered a clock that
 * was ahead. Every "now" that decides a merge now comes from here, and the
 * offset is measured against a document the server stamps.
 */
object CloudClock {

    /** Measure again after this long. One small write and read per period. */
    const val MEASURE_INTERVAL_MS = 10 * 60 * 1000L

    @Volatile
    private var offset = 0L

    @Volatile
    private var measuredAt = 0L

    /** The server time, as far as this phone can tell. */
    fun now(localNow: Long = System.currentTimeMillis()): Long = localNow + offset

    /** Learns the distance between the server clock and this phone. */
    fun observeServerTime(serverMs: Long, localMs: Long = System.currentTimeMillis()) {
        if (serverMs <= 0L || localMs <= 0L) return
        offset = serverMs - localMs
        measuredAt = localMs
    }

    fun offsetMs(): Long = offset

    fun needsMeasurement(localNow: Long = System.currentTimeMillis()): Boolean =
        localNow - measuredAt > MEASURE_INTERVAL_MS

    /** Tests and a sign-out use this to forget a measured offset. */
    fun reset() {
        offset = 0L
        measuredAt = 0L
    }
}

/**
 * The merge rule for a stamp that may come from a phone with a wrong clock.
 * A stamp further ahead than [MAX_AHEAD_MS] is pulled back to the server time;
 * a stamp behind it is kept, because it is a real older edit.
 */
object SyncTime {
    const val MAX_AHEAD_MS = 5 * 60 * 1000L

    fun clamp(timestamp: Long, serverNowMs: Long, maxAheadMs: Long = MAX_AHEAD_MS): Long =
        if (timestamp > serverNowMs + maxAheadMs) serverNowMs else timestamp
}
