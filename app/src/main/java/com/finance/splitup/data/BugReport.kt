package com.finance.splitup.data

/**
 * Builds the text of a bug report and removes private data from the log.
 *
 * Nothing here talks to Android or the network, so both rules are unit-tested.
 * The rules are deliberately narrow: they remove what the app itself writes
 * (paths, addresses, names, amounts, serial numbers, push tokens) and leave the
 * rest of the text readable.
 */
object BugReport {

    /** The web form the app opens. It opens a GitHub issue; nothing is sent by the app. */
    const val REPORT_PAGE = "https://splitupfin.vercel.app/report"

    /** Placeholder for a removed file path. */
    const val PATH_MARK = "<path>"
    const val EMAIL_MARK = "<email>"
    const val NAME_MARK = "<name>"
    const val GROUP_MARK = "<group>"
    const val AMOUNT_MARK = "<amount>"
    const val SERIAL_MARK = "<serial>"
    const val TOKEN_MARK = "<token>"

    /** A text with private data removed, plus one line that says what went. */
    data class Redacted(val text: String, val summary: String)

    private const val CURRENCY_CODES =
        "EUR|USD|GBP|INR|CHF|JPY|AUD|CAD|SEK|NOK|DKK|PLN|CZK|HUF|RON|BRL|MXN|SGD|HKD|NZD|ZAR|AED|SAR|TRY|RUB|CNY|KRW"

    /** /data/user/0/com.finance.splitup/... and C:\Users\... */
    private val PATH = Regex(
        """(?:[A-Za-z]:\\|/)(?:data|storage|sdcard|mnt|system|proc|dev|vendor|product|cache|config|files|external_[A-Za-z0-9_]+)/[^\s"'<>)]*"""
    )

    private val EMAIL = Regex("""[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}""")

    /**
     * A long opaque token, like an FCM push token (150+ URL-safe characters)
     * or a JWT (three dot-separated parts that start with "eyJ"). Plain words
     * have spaces and class names have short dot-separated parts, so they stay.
     */
    private val TOKEN = Regex(
        """(?:[A-Za-z0-9_\-:+/=]{40,}|eyJ[A-Za-z0-9_\-]{10,}\.[A-Za-z0-9_\-]{10,}\.[A-Za-z0-9_\-]{10,})"""
    )

    /** A UUID is an id, not an amount: "4cad" in it is not a currency code. */
    private val UUID = Regex("""[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}""")

    private val UUID_SLOT = Regex("\u0000(\\d+)\u0000")

    /** serial=SN123456, "Serial No: AB12CD34", android_id=... */
    private val SERIAL_LABEL = Regex(
        """(?i)\b(?:serial(?:\s*(?:no\.?|number))?|android_id)\s*[=:]?\s*[A-Za-z0-9]{4,}"""
    )

    private val SYMBOL_AMOUNT = Regex("""(?:[${'$'}€£₹¥₩₽₺]|\bRs\.?)\s?\d[\d.,]*""")

    private val CODE_AMOUNT = Regex("""(?i)\b(?:$CURRENCY_CODES)\s?\d[\d.,]*""")

    private val CODE_AFTER_AMOUNT = Regex("""(?i)\b\d[\d.,]*\s?(?:$CURRENCY_CODES)\b""")

    /**
     * Remove private data from [input].
     *
     * @param memberNames display names of the people in the user's groups.
     * @param groupNames names of the user's groups.
     * @param serials the device serial (and any other exact value to hide).
     */
    fun redact(
        input: String,
        memberNames: List<String> = emptyList(),
        groupNames: List<String> = emptyList(),
        serials: List<String> = emptyList()
    ): Redacted {
        var pathHits = 0
        var emailHits = 0
        var amountHits = 0
        var serialHits = 0
        var nameHits = 0
        var groupHits = 0
        var tokenHits = 0

        // Hold the ids aside while the amount rules run, then put them back.
        val ids = mutableListOf<String>()
        var text = UUID.replace(input) { found ->
            ids += found.value
            "\u0000${ids.size - 1}\u0000"
        }

        text = PATH.replace(text) { pathHits++; PATH_MARK }

        text = EMAIL.replace(text) { emailHits++; EMAIL_MARK }

        text = TOKEN.replace(text) { tokenHits++; TOKEN_MARK }

        val exactSerials = serials.map { it.trim() }.filter { it.length >= 4 }.distinct()
        for (serial in exactSerials) {
            text = replaceLiteral(text, serial, SERIAL_MARK) { serialHits++ }
        }
        text = SERIAL_LABEL.replace(text) { serialHits++; SERIAL_MARK }

        for (name in nameCandidates(memberNames)) {
            text = replaceLiteral(text, name, NAME_MARK) { nameHits++ }
        }
        for (name in nameCandidates(groupNames)) {
            text = replaceLiteral(text, name, GROUP_MARK) { groupHits++ }
        }

        text = SYMBOL_AMOUNT.replace(text) { amountHits++; AMOUNT_MARK }
        text = CODE_AMOUNT.replace(text) { amountHits++; AMOUNT_MARK }
        text = CODE_AFTER_AMOUNT.replace(text) { amountHits++; AMOUNT_MARK }

        if (ids.isNotEmpty()) {
            text = UUID_SLOT.replace(text) { slot ->
                ids.getOrNull(slot.groupValues[1].toIntOrNull() ?: -1) ?: slot.value
            }
        }

        return Redacted(text = text, summary = summaryLine(pathHits, emailHits, nameHits, groupHits, amountHits, serialHits, tokenHits))
    }

    /**
     * The report text. The section names match the fields on the web form, so a
     * report from the app pastes into it without edits.
     */
    fun build(
        whatHappened: String,
        whatExpected: String,
        steps: String,
        appVersion: String,
        device: String,
        logText: String,
        logLabel: String = "last ${AppLog.MAX_LINES} lines"
    ): String = buildString {
        appendLine("## What happened")
        appendLine(orPlaceholder(whatHappened))
        appendLine()
        appendLine("## What I expected")
        appendLine(orPlaceholder(whatExpected))
        appendLine()
        appendLine("## Steps to reproduce")
        appendLine(orPlaceholder(steps))
        appendLine()
        appendLine("## App version")
        appendLine(appVersion)
        appendLine()
        appendLine("## Device")
        appendLine(device)
        appendLine()
        appendLine("## Log ($logLabel)")
        appendLine("```")
        appendLine(logText.trim().ifBlank { "(no log lines)" })
        appendLine("```")
    }

    private fun orPlaceholder(value: String): String = value.trim().ifBlank { "(not filled in)" }

    /** Whole names first, then single-name parts, longest first, so no leftover bits stay. */
    private fun nameCandidates(names: List<String>): List<String> {
        val parts = mutableListOf<String>()
        for (raw in names) {
            val name = raw.trim()
            if (name.length < 3) continue
            parts += name
            if (name.contains(' ') && name.length > 3) {
                name.split(' ').forEach { piece ->
                    if (piece.length >= 3 && !piece.contains('@')) parts += piece
                }
            }
        }
        return parts
            .filter { it.length >= 3 && !it.contains('@') }
            .filterNot { it.equals("you", true) || it.equals("guest", true) }
            .distinct()
            .sortedByDescending { it.length }
    }

    private fun replaceLiteral(input: String, needle: String, replacement: String, onHit: () -> Unit): String {
        if (needle.isBlank()) return input
        val pattern = Regex(
            "(?<![\\p{L}\\p{N}])" + Regex.escape(needle) + "(?![\\p{L}\\p{N}])",
            RegexOption.IGNORE_CASE
        )
        return pattern.replace(input) { onHit(); replacement }
    }

    private fun summaryLine(
        paths: Int,
        emails: Int,
        names: Int,
        groups: Int,
        amounts: Int,
        serials: Int,
        tokens: Int
    ): String {
        val parts = mutableListOf<String>()
        if (paths > 0) parts += count(paths, "file path", "file paths")
        if (emails > 0) parts += count(emails, "email address", "email addresses")
        if (names > 0) parts += count(names, "member name", "member names")
        if (groups > 0) parts += count(groups, "group name", "group names")
        if (amounts > 0) parts += count(amounts, "amount", "amounts")
        if (serials > 0) parts += count(serials, "device serial", "device serials")
        if (tokens > 0) parts += count(tokens, "token", "tokens")
        return if (parts.isEmpty()) {
            "Removed: nothing private was found in the log."
        } else {
            "Removed: " + parts.joinToString(", ") + "."
        }
    }

    private fun count(value: Int, one: String, many: String): String =
        "$value " + if (value == 1) one else many
}
