package com.finance.splitup.data

/**
 * Bounded, private user discovery under the R54 rules.
 *
 * The client cannot list the `user_lookup` or `users` collections. It can read
 * one `user_lookup/{email}` document by its exact id. These helpers pick the
 * small set of addresses the phone already knows (device contacts, existing
 * group members and recent friends), so each check is a single exact read.
 */
object ContactDiscoveryPolicy {
    const val MAX_EMAIL_LOOKUPS = 200

    /** Lowercase, trimmed email address, or "" when [value] is not an address. */
    fun normalizeEmail(value: String): String {
        val email = value.trim().lowercase()
        if (email.isEmpty() || email.length > 254) return ""
        if (email.any { it.isWhitespace() }) return ""
        val at = email.indexOf('@')
        if (at <= 0 || at != email.lastIndexOf('@')) return ""
        val domain = email.substring(at + 1)
        if (domain.isEmpty() || domain.startsWith('.') || domain.endsWith('.')) return ""
        return email
    }

    /**
     * Emails to look up for the registered-users list. Only addresses already
     * known to this phone are included: no directory scan and no guessing.
     */
    fun candidateEmails(
        contacts: List<AppContact> = emptyList(),
        groups: List<Group> = emptyList(),
        recentFriends: List<AppContact> = emptyList(),
        selfEmail: String = "",
        limit: Int = MAX_EMAIL_LOOKUPS
    ): List<String> {
        if (limit <= 0) return emptyList()
        val self = normalizeEmail(selfEmail)
        val result = LinkedHashSet<String>()

        fun add(raw: String?) {
            val email = normalizeEmail(raw.orEmpty())
            if (email.isNotEmpty() && email != self) result += email
        }

        contacts.forEach { add(it.email) }
        recentFriends.forEach { add(it.email) }
        for (group in groups) {
            group.memberEmails.forEach { add(it) }
            group.members.forEach { add(it) }
            group.pendingMembers.forEach { add(it) }
            group.memberAccounts.forEach { add(it.email) }
        }
        return result.take(limit)
    }

    /**
     * Contacts that still need a "friend joined" check: one per email, not
     * ourselves, not a phone number, and not already notified before.
     */
    fun pendingChecks(
        contacts: List<AppContact>,
        selfEmail: String,
        alreadyNotified: (String) -> Boolean
    ): List<AppContact> {
        val self = normalizeEmail(selfEmail)
        val seen = mutableSetOf<String>()
        return contacts.filter { contact ->
            val email = normalizeEmail(contact.email)
            if (email.isEmpty() || email == self) return@filter false
            if (!seen.add(email)) return@filter false
            !alreadyNotified(email)
        }
    }

    /**
     * Pending contacts whose exact `user_lookup/{email}` document exists.
     * Used to post the "friend joined" note once.
     */
    fun contactsToNotify(
        pending: List<AppContact>,
        registeredEmails: Set<String>,
        alreadyNotified: (String) -> Boolean
    ): List<AppContact> {
        val registered = registeredEmails
            .map { normalizeEmail(it) }
            .filter { it.isNotEmpty() }
            .toSet()
        return pending.filter { contact ->
            val email = normalizeEmail(contact.email)
            email.isNotEmpty() && email in registered && !alreadyNotified(email)
        }
    }
}
