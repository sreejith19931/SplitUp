package com.finance.splitup

import android.app.Application
import com.onesignal.OneSignal
import com.onesignal.debug.LogLevel

class SplitUpApplication : Application() {

    companion object {
        @Volatile
        private var instance: SplitUpApplication? = null

        /** Application context for non-Android singletons (e.g. CurrencyApiService). */
        val appContext: android.content.Context?
            get() = instance?.applicationContext
    }

    override fun onCreate() {
        super.onCreate()
        instance = this

        // Keep the last 300 log lines, and write them to a file if the app is
        // closed by a crash, so a bug report can carry them. Nothing leaves the
        // phone here.
        try {
            com.finance.splitup.data.AppLog.installCrashHandler(this)
        } catch (_: Exception) {
        }

        // Firestore must be configured before anything else in the process uses
        // it — settings are refused once the client has started.
        try {
            com.finance.splitup.data.CloudSyncManager.configureFirestore()
        } catch (e: Exception) {
            com.finance.splitup.data.AppLog.e("SplitUpApplication", "Firestore configuration failed", e)
        }

        // L5: create every notification channel once at process start instead
        // of on every notification post.
        try {
            com.finance.splitup.data.NotificationHelper.createAllNotificationChannels(this)
        } catch (e: Exception) {
            com.finance.splitup.data.AppLog.w("SplitUpApplication", "Notification channel setup failed", e)
        }

        // Restore the last persisted exchange rates so balance computations
        // immediately after restart use the freshest known rates instead of
        // the built-in static fallbacks, before the network refresh returns.
        try {
            com.finance.splitup.data.CurrencyApiService.restorePersistedRates()
        } catch (_: Exception) {
        }

        // Verbose logging only for debug builds; keep release logs quiet.
        OneSignal.Debug.logLevel = if (BuildConfig.DEBUG) LogLevel.VERBOSE else LogLevel.WARN

        // Initialize OneSignal with App ID
        OneSignal.initWithContext(this, "607e86ec-f74c-4419-ab95-2e420c912bde")

        // Route push taps. The FCM service's extras only apply to FCM-sent
        // messages — every relay push arrives through OneSignal, whose taps
        // otherwise opened the app with no navigation at all. groupId travels
        // in the relay's whitelisted data payload; the group page's catch-up
        // fetch then surfaces the pending approval even before sync runs.
        OneSignal.Notifications.addClickListener(object : com.onesignal.notifications.INotificationClickListener {
            override fun onClick(event: com.onesignal.notifications.INotificationClickEvent) {
                try {
                    val data = event.notification.additionalData
                    val groupId = data?.optString("groupId").orEmpty().trim()
                    if (groupId.isNotBlank()) {
                        val intent = android.content.Intent(this@SplitUpApplication, com.finance.splitup.MainActivity::class.java).apply {
                            flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP
                            putExtra("extra_target_screen", "group_detail")
                            putExtra("extra_group_id", groupId)
                        }
                        startActivity(intent)
                    }
                } catch (e: Exception) {
                    com.finance.splitup.data.AppLog.w("SplitUpApplication", "Push tap routing failed", e)
                }
            }
        })
    }
}
