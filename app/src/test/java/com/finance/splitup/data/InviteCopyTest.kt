package com.finance.splitup.data

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The two wording faults: a count of one must read "1 member", and a dead
 * invite must not say "Join ?".
 */
class InviteCopyTest {

    private fun read(path: String): String = File(path).readText()

    private val strings: String by lazy {
        listOf(
            File("src/main/res/values/strings.xml"),
            File("app/src/main/res/values/strings.xml")
        ).first { it.exists() }.readText()
    }

    private val german: String by lazy {
        listOf(
            File("src/main/res/values-de/strings.xml"),
            File("app/src/main/res/values-de/strings.xml")
        ).first { it.exists() }.readText()
    }

    @Test
    fun theMemberCountHasBothPluralForms() {
        assertTrue(
            strings.contains("<item quantity=\"one\">%1\$d member is in this group.</item>")
        )
        assertTrue(
            strings.contains("<item quantity=\"other\">%1\$d members are in this group.</item>")
        )
    }

    @Test
    fun thePreviewBodyNoLongerHardCodesThePlural() {
        val line = strings.lines().first { it.contains("name=\"invite_preview_body\"") }
        assertFalse(line.contains("members"))
    }

    @Test
    fun aDeadInviteHasItsOwnTitle() {
        assertTrue(strings.contains("<string name=\"invite_expired_title\">Invite expired</string>"))
    }

    @Test
    fun theGermanTextHasTheSameTwoFixes() {
        assertTrue(german.contains("<item quantity=\"one\">%1\$d Mitglied ist in dieser Gruppe.</item>"))
        assertTrue(german.contains("<item quantity=\"other\">%1\$d Mitglieder sind in dieser Gruppe.</item>"))
        assertTrue(german.contains("<string name=\"invite_expired_title\">Einladung abgelaufen</string>"))
    }
}
