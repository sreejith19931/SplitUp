package com.finance.splitup.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Version comparison used by the in-app update check. */
class UpdateCheckerVersionTest {

    @Test
    fun testNewerPatch() {
        assertTrue(UpdateChecker.isNewerVersion("1.6.2", "1.6.1-alpha"))
        assertTrue(UpdateChecker.isNewerVersion("1.6.2-alpha", "1.6.1-alpha"))
    }

    @Test
    fun testStableSupersedesSameVersionPrerelease() {
        // The old parser treated "1-alpha" as 1 and missed this case.
        assertTrue(UpdateChecker.isNewerVersion("1.6.1", "1.6.1-alpha"))
        assertTrue(UpdateChecker.isNewerVersion("1.6.1", "1.6.1-beta"))
    }

    @Test
    fun testSamePrereleaseIsUpToDate() {
        assertFalse(UpdateChecker.isNewerVersion("1.6.1-alpha", "1.6.1-alpha"))
        assertFalse(UpdateChecker.isNewerVersion("1.6.1-alpha", "1.6.1"))
        // A prerelease must never "update over" a newer stable build.
        assertFalse(UpdateChecker.isNewerVersion("1.6.1-beta", "1.6.1"))
    }

    @Test
    fun testNumericOrderingNotLexicographic() {
        assertTrue(UpdateChecker.isNewerVersion("1.6.10", "1.6.9"))
        assertTrue(UpdateChecker.isNewerVersion("1.10.0", "1.9.5"))
        assertFalse(UpdateChecker.isNewerVersion("1.6.9", "1.6.10"))
    }

    @Test
    fun testGarbageSegmentsDefaultToZero() {
        assertFalse(UpdateChecker.isNewerVersion("1.6.1", "1.6.1"))
        assertTrue(UpdateChecker.isNewerVersion("1.6.2", "1.6.x"))
    }
}
