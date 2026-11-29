package com.app.pakeplus

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.webkit.JavascriptInterface
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

class AlertNotificationBridge(private val activity: MainActivity) {
    private val notificationManager = NotificationManagerCompat.from(activity)
    private val permissionPreferences = activity.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val pendingRequestIds = linkedSetOf<String>()
    private val permissionLauncher = activity.registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val requestIds = pendingRequestIds.toList()
        pendingRequestIds.clear()
        for (requestId in requestIds) {
            activity.dispatchNotificationPermissionResult(requestId, granted)
        }
    }

    init {
        ensureChannel()
    }

    @JavascriptInterface
    fun areNotificationsEnabled(): Boolean {
        val runtimeGranted = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(
                activity,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        val channelEnabled = Build.VERSION.SDK_INT < 26 || channelImportanceAllowsNotifications(
            notificationManager.getNotificationChannel(CHANNEL_ID)?.importance
        )
        return runtimeGranted && notificationManager.areNotificationsEnabled() && channelEnabled
    }

    @JavascriptInterface
    fun notificationPermissionState(): String {
        val needsRuntimePermission = Build.VERSION.SDK_INT >= 33
        val runtimeGranted = !needsRuntimePermission ||
            ContextCompat.checkSelfPermission(
                activity,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        val channelEnabled = Build.VERSION.SDK_INT < 26 || channelImportanceAllowsNotifications(
            notificationManager.getNotificationChannel(CHANNEL_ID)?.importance
        )
        if (runtimeGranted) {
            permissionPreferences.edit().putBoolean(KEY_PERMISSION_REQUESTED, true).apply()
        }
        return permissionStateFor(
            runtimeGranted,
            notificationManager.areNotificationsEnabled(),
            channelEnabled,
            permissionPreferences.getBoolean(KEY_PERMISSION_REQUESTED, false),
            needsRuntimePermission
        )
    }

    @JavascriptInterface
    fun requestNotificationPermission(requestId: String) {
        val normalizedId = requestId.trim()
        if (normalizedId.isEmpty() || normalizedId.length > 80) {
            activity.dispatchNotificationPermissionResult(requestId, false)
            return
        }
        activity.runOnUiThread {
            if (areNotificationsEnabled()) {
                activity.dispatchNotificationPermissionResult(normalizedId, true)
                return@runOnUiThread
            }
            if (Build.VERSION.SDK_INT < 33) {
                activity.dispatchNotificationPermissionResult(normalizedId, false)
                return@runOnUiThread
            }
            pendingRequestIds.add(normalizedId)
            permissionPreferences.edit().putBoolean(KEY_PERMISSION_REQUESTED, true).apply()
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    @JavascriptInterface
    fun showNotification(id: String, title: String, body: String, symbol: String) {
        if (!areNotificationsEnabled()) return
        val deepLink = alertDeepLink(symbol) ?: return
        val clickIntent = Intent(activity, MainActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = Uri.parse(deepLink)
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            activity,
            notificationIdFor(id),
            clickIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val safeBody = body.take(1500)
        val notification = NotificationCompat.Builder(activity, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_alert)
            .setContentTitle(title.take(160))
            .setContentText(safeBody)
            .setStyle(NotificationCompat.BigTextStyle().bigText(safeBody))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()
        NotificationManagerCompat.from(activity).notify(notificationIdFor(id), notification)
    }

    @JavascriptInterface
    fun openNotificationSettings() {
        activity.runOnUiThread {
            val intent = if (Build.VERSION.SDK_INT >= 26) {
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName)
            } else {
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:${activity.packageName}")
                )
            }
            try {
                activity.startActivity(intent)
            } catch (error: Exception) {
                Log.w("AlertNotifications", "Unable to open notification settings", error)
            }
        }
    }

    fun release() {
        val requestIds = pendingRequestIds.toList()
        pendingRequestIds.clear()
        for (requestId in requestIds) {
            activity.dispatchNotificationPermissionResult(requestId, false)
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            activity.getString(R.string.notification_channel_alerts_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = activity.getString(R.string.notification_channel_alerts_description)
            enableLights(true)
            enableVibration(true)
        }
        notificationManager.createNotificationChannel(channel)
    }

    companion object {
        private const val CHANNEL_ID = "price_alerts"
        private const val PREFERENCES_NAME = "duckstrat_notifications"
        private const val KEY_PERMISSION_REQUESTED = "permission_requested"
        private val ALERT_SYMBOL = Regex("^[A-Z0-9]{4,20}$")

        internal fun alertDeepLink(symbol: String): String? {
            if (!ALERT_SYMBOL.matches(symbol)) return null
            return "https://duckstrat.com/alerts?symbol=$symbol"
        }

        internal fun notificationIdFor(id: String): Int = id.hashCode()

        internal fun channelImportanceAllowsNotifications(importance: Int?): Boolean =
            importance == null || importance != NotificationManager.IMPORTANCE_NONE

        internal fun permissionStateFor(
            runtimeGranted: Boolean,
            appEnabled: Boolean,
            channelEnabled: Boolean,
            requested: Boolean,
            needsRuntimePermission: Boolean
        ): String {
            if (needsRuntimePermission && !runtimeGranted) {
                return if (requested) "denied" else "default"
            }
            return if (appEnabled && channelEnabled) "granted" else "denied"
        }
    }
}
