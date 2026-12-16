package com.finance.splitup.data

import android.content.Context

/**
 * The pushes that did not reach the cloud.
 *
 * A failed push used to be an empty catch: the row stayed on the phone and the
 * user believed it had reached the other phone. Each failure is now recorded
 * with the row it belongs to, the screens say "not yet uploaded", and the row
 * stays queued so the next sync sends it again.
 *
 * The log is a small text blob: one line per row, `key|label`.
 */
class PushFailureLog private constructor(private val entries: Map<String, String>) {

    fun keys(): Set<String> = entries.keys.toSet()

    fun labelOf(key: String): String? = entries[key]

    fun count(): Int = entries.size

    fun all(): Map<String, String> = entries.toMap()

    fun isEmpty(): Boolean = entries.isEmpty()

    /** Records a failed push. The newest label for a key wins. */
    fun record(key: String, label: String): PushFailureLog {
        if (key.isBlank()) return this
        val next = LinkedHashMap(entries)
        next[key] = label
        return PushFailureLog(next)
    }

    /** A row that reached the cloud is no longer "not yet uploaded". */
    fun clear(key: String): PushFailureLog {
        if (!entries.containsKey(key)) return this
        val next = LinkedHashMap(entries)
        next.remove(key)
        return PushFailureLog(next)
    }

    /** Rows that reached the cloud in a batch are no longer "not yet uploaded". */
    fun clear(keys: Collection<String>): PushFailureLog {
        if (keys.isEmpty() || entries.isEmpty()) return this
        val next = LinkedHashMap(entries)
        var changed = false
        for (key in keys) {
            if (next.remove(key) != null) changed = true
        }
        return if (changed) PushFailureLog(next) else this
    }

    fun clearAll(): PushFailureLog = PushFailureLog(emptyMap())

    fun encoded(): String = entries.entries.joinToString("\n") { (key, label) -> "$key|$label" }

    companion object {
        fun empty(): PushFailureLog = PushFailureLog(emptyMap())

        fun parse(text: String): PushFailureLog {
            if (text.isBlank()) return empty()
            val entries = LinkedHashMap<String, String>()
            for (line in text.lineSequence()) {
                if (line.isBlank()) continue
                val cut = line.indexOf('|')
                if (cut <= 0) continue
                entries[line.substring(0, cut)] = line.substring(cut + 1)
            }
            return PushFailureLog(entries)
        }
    }
}

/**
 * Where the log lives: the encrypted sync preferences, so it survives a restart
 * and stays readable only on this phone.
 */
object PushFailures {
    const val KEY = "push_failures"

    /** Key for one personal expense row. */
    fun expenseKey(id: String): String = "expense:$id"

    /** Key for the batched push of personal data. */
    const val PERSONAL_DATA = "personal-data"

    fun incomeKey(id: String): String = "income:$id"

    fun investmentKey(id: String): String = "investment:$id"

    fun budgetKey(category: String): String = "budget:$category"

    fun recurringKey(id: String): String = "recurring:$id"

    fun groupKey(id: String): String = "group:$id"

    fun log(context: Context?): PushFailureLog {
        val ctx = context ?: return PushFailureLog.empty()
        return try {
            PushFailureLog.parse(SyncPrefs.get(ctx).getString(KEY, "").orEmpty())
        } catch (e: Exception) {
            PushFailureLog.empty()
        }
    }

    fun record(context: Context?, key: String, label: String) {
        save(context, log(context).record(key, label))
    }

    fun clear(context: Context?, key: String) {
        val current = log(context)
        if (!current.keys().contains(key)) return
        save(context, current.clear(key))
    }

    fun clearBatch(context: Context?, keys: Collection<String>) {
        val current = log(context)
        val next = current.clear(keys)
        if (next !== current) save(context, next)
    }

    fun clearAll(context: Context?) {
        save(context, PushFailureLog.empty())
    }

    fun count(context: Context?): Int = log(context).count()

    private fun save(context: Context?, log: PushFailureLog) {
        val ctx = context ?: return
        try {
            SyncPrefs.get(ctx).edit().putString(KEY, log.encoded()).apply()
        } catch (e: Exception) {
            // A preferences fault must not stop a sync.
            AppLog.w("PushFailures", "Could not store the push failure list", e)
        }
    }
}
