package com.finance.splitup.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BugReportTest {

    // --- Redaction -----------------------------------------------------------

    @Test
    fun memberNameIsRemoved() {
        val out = BugReport.redact("Added Rahul to the group", memberNames = listOf("Rahul"))
        assertFalse(out.text.contains("Rahul"))
        assertTrue(out.text.contains(BugReport.NAME_MARK))
        assertTrue(out.summary.contains("1 member name"))
    }

    @Test
    fun everyPartOfAFullNameIsRemoved() {
        val out = BugReport.redact(
            "Invite for Sreejith Rajagopalan sent; Sreejith opened it",
            memberNames = listOf("Sreejith Rajagopalan")
        )
        assertFalse(out.text.contains("Sreejith"))
        assertFalse(out.text.contains("Rajagopalan"))
    }

    @Test
    fun emailIsRemoved() {
        val out = BugReport.redact("Sync failed for alice.b@example.com", memberNames = listOf("alice.b@example.com"))
        assertFalse(out.text.contains("alice.b@example.com"))
        assertFalse(out.text.contains("@example.com"))
        assertTrue(out.text.contains(BugReport.EMAIL_MARK))
    }

    @Test
    fun amountsAreRemoved() {
        val text = "Sreejith paid €30.00, the total was EUR 90, and Bob owes 12.50 USD and Rs.450"
        val out = BugReport.redact(text)
        assertFalse(out.text.contains("30.00"))
        assertFalse(out.text.contains("90"))
        assertFalse(out.text.contains("12.50"))
        assertFalse(out.text.contains("450"))
        assertTrue(out.text.contains(BugReport.AMOUNT_MARK))
    }

    @Test
    fun anIdIsNotAnAmount() {
        // "4cad" inside this id matched the CAD amount rule before the fix.
        val text = "Deleted tombstones: [078828ac-1a9a-4cad-8753-a4ce3f1123fd] and the total was 45 EUR"
        val out = BugReport.redact(text)
        assertTrue(out.text.contains("078828ac-1a9a-4cad-8753-a4ce3f1123fd"))
        assertFalse(out.text.contains("45 EUR"))
        assertTrue(out.summary.contains("1 amount"))
    }

    @Test
    fun groupNameIsRemoved() {
        val out = BugReport.redact("Opened group Goa Trip", groupNames = listOf("Goa Trip"))
        assertFalse(out.text.contains("Goa Trip"))
        assertTrue(out.text.contains(BugReport.GROUP_MARK))
        assertTrue(out.summary.contains("1 group name"))
    }

    @Test
    fun filePathsAreRemoved() {
        val text = "Read /data/user/0/com.finance.splitup/files/backup.json and /storage/emulated/0/DCIM/receipt.jpg"
        val out = BugReport.redact(text)
        assertFalse(out.text.contains("/data/user/0"))
        assertFalse(out.text.contains("/storage/emulated/0"))
        assertTrue(out.text.contains(BugReport.PATH_MARK))
        assertTrue(out.summary.contains("file paths"))
    }

    @Test
    fun deviceSerialIsRemoved() {
        val out = BugReport.redact("Device serial=SN12345678", serials = listOf("SN12345678"))
        assertFalse(out.text.contains("SN12345678"))
        assertTrue(out.text.contains(BugReport.SERIAL_MARK))
    }

    @Test
    fun fcmPushTokenIsRemoved() {
        val token = "eLkRNDQOSeuI5xc0yjl2q5:APA91bEQv6M3gY9CdYtJfRiTGqswlNrUS-fq2uwI3VUie1thkphrjNERzRXSilqTnuxtB8XIVOSWWcNOMIsZnURtQEVmkGsxgDgpQgn3XssYpt6QsELcXqs"
        val out = BugReport.redact("12:46:29.744 D/SplitUpMessagingService: Refreshed FCM token: $token")
        assertFalse(out.text.contains(token))
        assertTrue(out.text.contains("Refreshed FCM token: ${BugReport.TOKEN_MARK}"))
        assertTrue(out.summary.contains("1 token"))
        assertFalse(out.summary.startsWith("Removed: nothing"))
    }

    @Test
    fun jwtAndOtherLongTokensAreRemoved() {
        val jwt = "eyJhbGciOiJSUzI1NiJ9.eyJhdWQiOiJzcGxpdHVwIn0.c2lnbmF0dXJlX2xvbmdfdmFsdWU"
        val longOpaque = "aB3dE6gH9jK2mN5pQ8sT1vW4yZ7bC0fI3lO6rU9x".repeat(2)
        val out = BugReport.redact("Auth header: $jwt\nInvite token $longOpaque")
        assertFalse(out.text.contains("eyJhbGciOiJSUzI1NiJ9"))
        assertFalse(out.text.contains(longOpaque))
        assertEquals(2, Regex(Regex.escape(BugReport.TOKEN_MARK)).findAll(out.text).count())
        assertTrue(out.summary.contains("2 tokens"))
    }

    @Test
    fun versionNumbersAndApiLevelStay() {
        val text = "SplitUp 1.7.1 (27) on Android 14 (API 34)"
        assertEquals(text, BugReport.redact(text).text)
    }

    @Test
    fun aCleanLogSaysNothingWasRemoved() {
        val out = BugReport.redact("Sync finished with 4 changes")
        assertTrue(out.summary.startsWith("Removed: nothing private"))
    }

    @Test
    fun summaryIsOneLine() {
        val out = BugReport.redact(
            "alice@example.com read /data/data/com.finance.splitup/db and paid €5 for Goa Trip",
            memberNames = listOf("Anita"),
            groupNames = listOf("Goa Trip")
        )
        assertFalse(out.summary.contains("\n"))
        assertTrue(out.summary.startsWith("Removed: "))
        assertTrue(out.summary.endsWith("."))
    }

    // --- Report text ---------------------------------------------------------

    @Test
    fun reportTextHasEveryField() {
        val text = BugReport.build(
            whatHappened = "The balance was wrong",
            whatExpected = "The balance was 0",
            steps = "1. Open the group\n2. Pay the line",
            appVersion = "1.7.1 (27)",
            device = "Pixel 7 · Android 14 (API 34)",
            logText = "12:00:00.000 D/MainActivity: opened",
            logLabel = "last 300 lines"
        )
        assertTrue(text.contains("## What happened"))
        assertTrue(text.contains("The balance was wrong"))
        assertTrue(text.contains("## What I expected"))
        assertTrue(text.contains("The balance was 0"))
        assertTrue(text.contains("## Steps to reproduce"))
        assertTrue(text.contains("1. Open the group"))
        assertTrue(text.contains("## App version"))
        assertTrue(text.contains("1.7.1 (27)"))
        assertTrue(text.contains("## Device"))
        assertTrue(text.contains("Pixel 7 · Android 14 (API 34)"))
        assertTrue(text.contains("## Log (last 300 lines)"))
        assertTrue(text.contains("opened"))
    }

    @Test
    fun emptyFieldsGetAPlaceholder() {
        val text = BugReport.build("", "  ", "", "1.7.1 (27)", "Pixel 7", "")
        assertEquals(3, Regex("""\(not filled in\)""").findAll(text).count())
        assertTrue(text.contains("(no log lines)"))
    }
}
