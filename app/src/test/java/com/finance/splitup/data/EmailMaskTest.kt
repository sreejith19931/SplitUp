package com.finance.splitup.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Audit: the profile QR screen shows the address in public. */
class EmailMaskTest {

    @Test
    fun theLocalPartIsHiddenButTheDomainStays() {
        val masked = EmailMask.mask("sreejith@example.com")
        assertEquals("s•••••••@example.com", masked)
    }

    @Test
    fun aShortLocalPartLeavesOneLetter() {
        assertEquals("a•@x.io", EmailMask.mask("ab@x.io"))
    }

    @Test
    fun theWholeAddressIsGone() {
        assertFalse(EmailMask.mask("sreejith@example.com").contains("sreejith"))
    }

    @Test
    fun textThatIsNotAnAddressGetsHiddenToo() {
        assertTrue(EmailMask.mask("no-at-sign").all { it == '•' })
        assertEquals("", EmailMask.mask(""))
    }
}
