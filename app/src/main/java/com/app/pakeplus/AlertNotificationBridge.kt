package com.app.pakeplus

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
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

    @JavascriptInterface
    fun areNotificationsEnabled(): Boolean {
        val runtimeGranted = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(
                activity,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        return runtimeGranted && NotificationManagerCompat.from(activity).areNotificationsEnabled()
    }

    @JavascriptInterface
    fun requestNotificationPermission(requestId: String) {
        val normalizedId = requestId.trim()
        if (normalizedId.isEmpty() || normalizedId.length > 80) return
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
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    @JavascriptInterface
    fun showNotification(id: String, title: String, body: String, symbol: String) {
        if (!areNotificationsEnabled()) return
        val deepLink = alertDeepLink(symbol) ?: return
        ensureChannel()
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
        NotificationManagerCompat.from(activity).createNotificationChannel(channel)
    }

    companion object {
        private const val CHANNEL_ID = "price_alerts"
        private val ALERT_SYMBOL = Regex("^[A-Z0-9]{4,20}$")

        internal fun alertDeepLink(symbol: String): String? {
            if (!ALERT_SYMBOL.matches(symbol)) return null
            return "https://duckstrat.com/alerts?symbol=$symbol"
        }

        internal fun notificationIdFor(id: String): Int = id.hashCode()
    }
}
