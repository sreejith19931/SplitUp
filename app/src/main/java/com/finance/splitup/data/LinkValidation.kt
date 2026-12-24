package com.finance.splitup.data

/**
 * L2: validation for untrusted data that arrives through deep links. Any app
 * on the phone can launch a custom-scheme link, so the email and display name
 * are checked before they are shown in a confirmation prompt or stored.
 */
object LinkValidation {
    private val EMAIL = Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+$")

    fun isValidFriendEmail(raw: String?): Boolean {
        val email = raw?.trim().orEmpty()
        if (email.isEmpty() || email.length > 254) return false
        if (email.any { it.isWhitespace() || it.isISOControl() }) return false
        return EMAIL.matches(email)
    }

    /** Display-friendly name for a friend link: trimmed, capped, no control characters. */
    fun friendDisplayName(rawName: String?, email: String): String {
        val emailTrimmed = email.trim()
        val cleaned = rawName.orEmpty()
            .filterNot { it.isISOControl() }
            .trim()
            .take(80)
            .ifBlank { emailTrimmed.substringBefore("@") }
        return cleaned
    }
}
