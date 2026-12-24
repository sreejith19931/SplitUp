package com.finance.splitup.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.finance.splitup.MainActivity
import com.finance.splitup.R

/**
 * System notification posting, extracted from FinanceViewModel so the
 * viewmodel stays focused on state and business logic. Channel ids are
 * mirrored as constants in FinanceViewModel's companion for compatibility.
 */
object NotificationHelper {
    // QA defect #6: one group event used to post the same text 3 times because
    // several paths (client notify, sync merge, push) saw the same change.
    // Identical content inside a short window is dropped, and the id is derived
    // from the content so a repeat replaces the shade entry instead of stacking.
    private val recentPosts = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private const val DEDUPE_WINDOW_MS = 20_000L

    const val CHANNEL_GROUP_ACTIVITY = "splitup_group_activity"
    const val CHANNEL_FINANCIAL_ALERTS = "splitup_financial_alerts"
    const val CHANNEL_RECURRING_BILLS = "splitup_recurring_bills"
    const val CHANNEL_PAYMENT_DETECTION = "splitup_payment_detection"
    const val CHANNEL_EXPORTS_INSIGHTS = "splitup_exports_insights"
    const val CHANNEL_SECURITY_ALERTS = "splitup_security_alerts"

    /** Group pushes and the sync worker share this channel. */
    const val CHANNEL_CLOUD_SYNC = "splitup_cloud_sync_notifications"

    // The FCM channels and the payment-detection channel used to be created by
    // their own services. They are created here now, with the same ids, so one
    // place names every channel.
    const val CHANNEL_FCM_BUDGET = "splitup_budget_alerts"
    const val CHANNEL_FCM_APPROVALS = "splitup_group_approvals"
    const val CHANNEL_FCM_PAYMENTS = "splitup_payments"
    const val CHANNEL_FCM_SUBSCRIPTIONS = "splitup_subscriptions"
    const val CHANNEL_FCM_DEFAULT = "splitup_fcm_notifications"
    // Kept as an alias: the payment listener still uses the old channel id.
    const val CHANNEL_PAYMENT_DETECTION_CHANNEL = CHANNEL_PAYMENT_DETECTION

    /**
     * The ONE place that creates a channel. A second creator in a worker could
     * rename a channel or add a duplicate with another importance, and the name
     * here comes from a string resource so it follows the device language.
     */
    fun createAllNotificationChannels(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channels = listOf(
                NotificationChannel(
                    CHANNEL_GROUP_ACTIVITY,
                    context.getString(R.string.channel_group_activity_name),
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = context.getString(R.string.channel_group_activity_desc)
                    enableVibration(true)
                    enableLights(true)
                },
                NotificationChannel(
                    CHANNEL_FINANCIAL_ALERTS,
                    context.getString(R.string.channel_financial_alerts_name),
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = context.getString(R.string.channel_financial_alerts_desc)
                    enableVibration(true)
                    enableLights(true)
                },
                NotificationChannel(
                    CHANNEL_RECURRING_BILLS,
                    context.getString(R.string.channel_recurring_bills_name),
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = context.getString(R.string.channel_recurring_bills_desc)
                    enableVibration(true)
                },
                NotificationChannel(
                    CHANNEL_PAYMENT_DETECTION,
                    context.getString(R.string.channel_payment_detection_name),
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = context.getString(R.string.channel_payment_detection_desc)
                    enableVibration(true)
                },
                NotificationChannel(
                    CHANNEL_EXPORTS_INSIGHTS,
                    context.getString(R.string.channel_exports_name),
                    NotificationManager.IMPORTANCE_LOW
                ).apply { description = context.getString(R.string.channel_exports_desc) },
                NotificationChannel(
                    CHANNEL_SECURITY_ALERTS,
                    context.getString(R.string.channel_security_name),
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = context.getString(R.string.channel_security_desc)
                    enableVibration(true)
                },
                NotificationChannel(
                    CHANNEL_CLOUD_SYNC,
                    context.getString(R.string.channel_cloud_sync_name),
                    NotificationManager.IMPORTANCE_HIGH
                ).apply { description = context.getString(R.string.channel_cloud_sync_desc) }
        )
        for (ch in channels) {
            manager.createNotificationChannel(ch)
        }
        val extras = listOf(
            Triple(CHANNEL_FCM_BUDGET, R.string.channel_financial_alerts_name, NotificationManager.IMPORTANCE_HIGH),
            Triple(CHANNEL_FCM_APPROVALS, R.string.channel_group_activity_name, NotificationManager.IMPORTANCE_HIGH),
            Triple(CHANNEL_FCM_PAYMENTS, R.string.channel_payment_detection_name, NotificationManager.IMPORTANCE_HIGH),
            Triple(CHANNEL_FCM_SUBSCRIPTIONS, R.string.channel_recurring_bills_name, NotificationManager.IMPORTANCE_DEFAULT),
            Triple(CHANNEL_FCM_DEFAULT, R.string.channel_cloud_sync_name, NotificationManager.IMPORTANCE_DEFAULT)
        )
        for ((id, nameRes, importance) in extras) {
            manager.createNotificationChannel(
                NotificationChannel(id, context.getString(nameRes), importance)
            )
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    fun post(
        context: Context,
        title: String,
        message: String,
        channelId: String = CHANNEL_FINANCIAL_ALERTS,
        targetScreen: String? = null,
        groupId: String? = null,
        category: String? = null,
        pendingIntent: PendingIntent? = null,
        requestId: String? = null
    ) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                if (ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) != PackageManager.PERMISSION_GRANTED
                ) {
                    return
                }
            }

            // L5: channels are created once in SplitUpApplication.onCreate; a
            // per-post create call re-created them on every notification.

            val finalTargetScreen = targetScreen ?: when {
                !groupId.isNullOrBlank() -> "group_detail"
                !category.isNullOrBlank() -> "personal_expenses"
                channelId == CHANNEL_GROUP_ACTIVITY -> "groups"
                channelId == CHANNEL_SECURITY_ALERTS -> "settings"
                channelId == CHANNEL_FINANCIAL_ALERTS -> "personal_expenses"
                else -> "dashboard"
            }

            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("extra_target_screen", finalTargetScreen)
                if (!groupId.isNullOrBlank()) putExtra("extra_group_id", groupId)
                if (!category.isNullOrBlank()) putExtra("extra_category", category)
            }

            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

            // Stable request codes keyed on the target/request, not the clock:
            // a timestamp code overwrote unrelated notifications under
            // FLAG_UPDATE_CURRENT and a repeat stacked a duplicate.
            val contentCode = "content|$finalTargetScreen|${groupId.orEmpty()}|${category.orEmpty()}".hashCode()
            val effectivePendingIntent = pendingIntent ?: PendingIntent.getActivity(
                context,
                contentCode,
                intent,
                flags
            )

            // L5: monochrome status-bar icon; no per-post BitmapFactory decode
            // and no setDefaults(DEFAULT_ALL), which duplicated the sound and
            // vibration already owned by the HIGH-importance channel.
            val builder = NotificationCompat.Builder(context, channelId)
                .setSmallIcon(R.drawable.ic_stat_notify)
                .setContentTitle(title)
                .setContentText(message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .setAutoCancel(true)
                .setContentIntent(effectivePendingIntent)
                .setPriority(NotificationCompat.PRIORITY_HIGH)

            val dedupeKey = "$channelId|$title|$message|${requestId.orEmpty()}"
            val now = System.currentTimeMillis()
            if (recentPosts.size > 64) {
                recentPosts.entries.removeAll { now - it.value > DEDUPE_WINDOW_MS }
            }
            val lastPost = recentPosts[dedupeKey]
            if (lastPost != null && now - lastPost < DEDUPE_WINDOW_MS) return
            recentPosts[dedupeKey] = now

            // A request keeps ONE notification id, so a repeat from another
            // sync path replaces the shade entry instead of stacking.
            val notificationId = (if (!requestId.isNullOrBlank()) "req|$requestId" else dedupeKey)
                .hashCode() and 0x7FFFFFFF

            // Action availability depends on the channel/request, never on the
            // English title text (which is localized).
            val hasApprovalActions = !requestId.isNullOrBlank() &&
                (channelId == CHANNEL_GROUP_ACTIVITY || channelId == CHANNEL_FCM_APPROVALS)
            if (hasApprovalActions) {
                val approveIntent = Intent(context, NotificationActionReceiver::class.java).apply {
                    action = ApprovalActionWorker.ACTION_APPROVE
                    putExtra("request_id", requestId)
                    if (!groupId.isNullOrBlank()) putExtra("group_id", groupId)
                    putExtra("notification_id", notificationId)
                }
                val approvePendingIntent = PendingIntent.getBroadcast(
                    context,
                    "approve|$requestId".hashCode(),
                    approveIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                builder.addAction(
                    NotificationCompat.Action(
                        android.R.drawable.ic_input_add,
                        context.getString(R.string.notification_action_approve),
                        approvePendingIntent
                    )
                )

                val declineIntent = Intent(context, NotificationActionReceiver::class.java).apply {
                    action = ApprovalActionWorker.ACTION_DECLINE
                    putExtra("request_id", requestId)
                    if (!groupId.isNullOrBlank()) putExtra("group_id", groupId)
                    putExtra("notification_id", notificationId)
                }
                val declinePendingIntent = PendingIntent.getBroadcast(
                    context,
                    "decline|$requestId".hashCode(),
                    declineIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                builder.addAction(
                    NotificationCompat.Action(
                        android.R.drawable.ic_delete,
                        context.getString(R.string.notification_action_decline),
                        declinePendingIntent
                    )
                )
            }

            NotificationManagerCompat.from(context).notify(notificationId, builder.build())
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}
