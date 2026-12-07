package com.finance.splitup.data

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** A payment detected from a notification, waiting for the user to review
 *  (add to SplitUp or dismiss). Persisted so a lost/mishandled notification
 *  tap — especially the collapsed group summary, which carries no extras —
 *  never loses the detection. */
@Serializable
data class PendingPayment(
    val id: String,
    val title: String,
    val amount: Double,
    val isIncome: Boolean,
    val category: String,
    val currency: String,
    val detectedAt: Long
)

object PendingPaymentStore {
    private const val KEY = "pending_payment_inbox"
    private const val MAX_ITEMS = 20
    private const val STALE_MS = 7L * 24 * 60 * 60 * 1000
    private const val DEDUP_WINDOW_MS = 24L * 60 * 60 * 1000

    private val json = Json { ignoreUnknownKeys = true }

    fun load(context: Context): List<PendingPayment> = try {
        val raw = EncryptedPrefs.getPreferences(context, "splitup_prefs").getString(KEY, null)
        if (raw.isNullOrBlank()) emptyList()
        else json.decodeFromString(ListSerializer(PendingPayment.serializer()), raw)
    } catch (_: Exception) {
        emptyList()
    }

    /** Adds a detection, deduping same merchant+amount+direction within 24h,
     *  pruning entries older than 7 days and capping the inbox size. */
    fun add(context: Context, payment: PendingPayment): List<PendingPayment> {
        val current = load(context).toMutableList()
        val dupeIndex = current.indexOfFirst {
            it.title.equals(payment.title, ignoreCase = true) &&
                kotlin.math.abs(it.amount - payment.amount) < 0.005 &&
                it.isIncome == payment.isIncome &&
                payment.detectedAt - it.detectedAt < DEDUP_WINDOW_MS
        }
        if (dupeIndex >= 0) current[dupeIndex] = payment else current.add(0, payment)
        val cutoff = System.currentTimeMillis() - STALE_MS
        val pruned = current.filter { it.detectedAt >= cutoff }.take(MAX_ITEMS)
        save(context, pruned)
        return pruned
    }

    fun remove(context: Context, id: String): List<PendingPayment> {
        val remaining = load(context).filter { it.id != id }
        save(context, remaining)
        return remaining
    }

    /** Drops every detected payment (used by "delete all data"). */
    fun clearAll(context: Context) {
        save(context, emptyList())
    }

    private fun save(context: Context, list: List<PendingPayment>) {
        val editor = EncryptedPrefs.getPreferences(context, "splitup_prefs").edit()
        if (list.isEmpty()) editor.remove(KEY)
        else editor.putString(KEY, json.encodeToString(ListSerializer(PendingPayment.serializer()), list))
        editor.apply()
    }
}
