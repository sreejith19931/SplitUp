package com.finance.splitup.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SignOutPolicyTest {

    @Test
    fun successfulSyncAlwaysAllowsWipe() {
        assertTrue(SignOutPolicy.canWipeLocalData(syncSucceeded = true, hasUnsyncedLocalData = true))
        assertTrue(SignOutPolicy.canWipeLocalData(syncSucceeded = true, hasUnsyncedLocalData = false))
    }

    @Test
    fun failedSyncWithUnsyncedDataKeepsLocalData() {
        assertFalse(SignOutPolicy.canWipeLocalData(syncSucceeded = false, hasUnsyncedLocalData = true))
    }

    @Test
    fun failedSyncWithoutUnsyncedDataAllowsWipe() {
        assertTrue(SignOutPolicy.canWipeLocalData(syncSucceeded = false, hasUnsyncedLocalData = false))
    }
}
