package com.finance.splitup

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A notification built by a service and a line drawn into the PDF must read
 * their words from strings.xml, like a screen does. These checks fail when
 * English prose is hard-coded there again.
 */
class ServiceTextTest {

    private val dataDir: File by lazy {
        var dir = File("").absoluteFile
        while (dir.parentFile != null) {
            val candidate = File(dir, "src/main/java/com/finance/splitup/data")
            if (candidate.isDirectory) return@lazy candidate
            val nested = File(dir, "app/src/main/java/com/finance/splitup/data")
            if (nested.isDirectory) return@lazy nested
            dir = dir.parentFile
        }
        error("cannot find the data source folder from ${File("").absolutePath}")
    }

    /** The code that draws the PDF and the code that posts a notification. */
    private val files = listOf(
        "PdfGenerator.kt",
        "PaymentNotificationListenerService.kt",
        "CloudSyncWorker.kt",
        "RecurringExpenseWorker.kt",
        "ApprovalActionWorker.kt",
        "SplitUpMessagingService.kt",
        "PaymentDeepLinkHelper.kt",
        "UpdateChecker.kt"
    )

    /** Calls that put words in front of the user. */
    private val displayCalls = listOf(
        "drawText(", "setContentTitle(", "setContentText(", "bigText(",
        "setTicker(", "Toast.makeText(", "UiMessage.show(", "UiMessage.showLong("
    )

    /**
     * Values that stay as they are: words the app stores or parses, not words
     * it shows. Every entry is a keyword, a sample, a pattern or a stored value.
     */
    private val allowed = setOf(
        // Stored values the code compares.
        "Auto Debit", "up to date",
        // Stored date pattern.
        "MMM dd, yyyy",
        // Sample names in the parser comments and tests.
        "Anna Müller", "Anna Schmidt", "Anna M.",
        // Payment-detection keywords and samples (input, never output).
        "google wallet", "you won", "added to cart", "Guthaben erhalten",
        "You paid Amazon 45.90", "bezahlt REWE 12,50",
        "Kartenzahlung 12,50 EUR REWE Markt GmbH", "PayPal: 12,50 EUR an Amazon",
        "trade republic", "signed in", "new sign-in", "invoice available",
        "guthaben beträgt", "neues guthaben", "payment of", "zahlung über"
    )

    /** A regular expression reads text, it does not show text. */
    private fun isRegex(literal: String): Boolean =
        literal.contains("(?i)") || literal.contains("(?:") ||
            literal.contains("|") || literal.startsWith("^") || literal.endsWith("$")

    private fun source(name: String): File {
        val file = File(dataDir, name)
        assertTrue("missing source: $file", file.isFile)
        return file
    }

    @Test
    fun displayCallsTakeTheirTextFromResources() {
        val problems = mutableListOf<String>()
        for (name in files) {
            source(name).readLines().forEachIndexed { index, line ->
                val trimmed = line.trim()
                if (trimmed.startsWith("//") || trimmed.startsWith("*")) return@forEachIndexed
                if (displayCalls.none { line.contains(it) }) return@forEachIndexed
                literalsIn(line)
                    .filter { it.any { ch -> ch == ' ' } && Regex("[A-Za-z]{2}\\s+[A-Za-z]{2}").containsMatchIn(it) }
                    .filter { it !in allowed }
                    .forEach { problems += "$name:${index + 1}: $it" }
            }
        }
        assertTrue(
            "notification or PDF text is hard-coded, read it from strings.xml:\n" +
                problems.joinToString("\n"),
            problems.isEmpty()
        )
    }

    @Test
    fun noEnglishProseIsLeftInServiceOrPdfCode() {
        val problems = mutableListOf<String>()
        for (name in files) {
            source(name).readLines().forEachIndexed { index, line ->
                val trimmed = line.trim()
                // A log line is for a developer, not for the user.
                if (trimmed.startsWith("//") || trimmed.startsWith("*") || line.contains("AppLog.") || line.contains("Log.")) {
                    return@forEachIndexed
                }
                literalsIn(line)
                    .filter { it !in allowed && !isRegex(it) }
                    .filter { literal -> Regex("[A-Za-z]{2,}\\s+[A-Za-z]{2,}").containsMatchIn(literal) }
                    .forEach { problems += "$name:${index + 1}: $it" }
            }
        }
        assertTrue(
            "English text is hard-coded in a service or in the PDF code:\n" + problems.joinToString("\n"),
            problems.isEmpty()
        )
    }

    @Test
    fun thePdfPrintsRealDatesNotRelativeWords() {
        // "Today" is English and means nothing in a statement read next month.
        val source = source("PdfGenerator.kt").readText()
        assertTrue(
            "PDF dates must use LocaleFormats.mediumDate, not the relative screen label",
            !source.contains("formatDisplayDate")
        )
    }

    /** The text of every double-quoted literal on one line. */
    private fun literalsIn(line: String): List<String> =
        Regex("\"((?:[^\"\\\\]|\\\\.)*)\"").findAll(line).map { it.groupValues[1] }.toList()
}
