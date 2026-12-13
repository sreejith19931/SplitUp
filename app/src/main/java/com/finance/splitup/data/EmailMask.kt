package com.finance.splitup.data

/**
 * A short form of an address for a screen that is held up in public.
 *
 * "sreejith@example.com" becomes "s•••••••@example.com". The domain stays, so
 * the owner still recognises the account.
 */
object EmailMask {

    fun mask(email: String): String {
        val trimmed = email.trim()
        if (trimmed.isEmpty()) return trimmed
        val at = trimmed.indexOf('@')
        if (at <= 0 || at == trimmed.length - 1) return "•".repeat(trimmed.length.coerceAtMost(8))
        val local = trimmed.substring(0, at)
        val domain = trimmed.substring(at + 1)
        val visible = local.first().toString()
        val hidden = "•".repeat(local.length - 1)
        return "$visible$hidden@$domain"
    }
}
