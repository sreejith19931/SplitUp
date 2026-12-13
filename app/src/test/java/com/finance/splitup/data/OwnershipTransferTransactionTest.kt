package com.finance.splitup.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A transfer runs inside a transaction that checks the owner the device
 * expected. Two transfers at the same time must not overwrite each other.
 */
class OwnershipTransferTransactionTest {

    @Test
    fun theExpectedOwnerWins() {
        assertTrue(OwnershipTransfer.isExpectedOwner("owner@x.com", "owner@x.com"))
    }

    @Test
    fun theCheckIgnoresCaseAndSpaces() {
        assertTrue(OwnershipTransfer.isExpectedOwner(" Owner@X.com ", "owner@x.com"))
    }

    @Test
    fun aStaleDeviceLoses() {
        // Another device already handed the group to pooja; this one still
        // believes it is the owner and must not overwrite that.
        assertFalse(OwnershipTransfer.isExpectedOwner("pooja@x.com", "owner@x.com"))
    }

    @Test
    fun aGroupWithNoOwnerYetAcceptsTheFirstTransfer() {
        assertTrue(OwnershipTransfer.isExpectedOwner(null, "owner@x.com"))
        assertTrue(OwnershipTransfer.isExpectedOwner("", "owner@x.com"))
    }

    @Test
    fun aBlankExpectationCannotMatchARealOwner() {
        assertFalse(OwnershipTransfer.isExpectedOwner("pooja@x.com", "  "))
    }
}
