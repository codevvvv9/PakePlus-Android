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
import java.net.URI
import java.net.URISyntaxException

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
        show(id, title, body, alertDeepLink(symbol))
    }

    /** 按站内路径深链（结构预警列表 / 单条命中）；网页传入的路径不在白名单内时不发通知 */
    @JavascriptInterface
    fun showNotificationForPath(id: String, title: String, body: String, path: String) {
        show(id, title, body, notificationDeepLink(path))
    }

    private fun show(id: String, title: String, body: String, deepLink: String?) {
        if (!areNotificationsEnabled()) return
        deepLink ?: return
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
        private const val SITE_ORIGIN = "https://duckstrat.com"
        private const val ALERT_SYMBOL_PATTERN = "[A-Z0-9]{4,20}"
        private const val EVENT_ID_PATTERN =
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"
        private val ALERT_SYMBOL = Regex("^$ALERT_SYMBOL_PATTERN$")
        private val PRICE_ALERT_PATH = Regex("^/alerts\\?symbol=$ALERT_SYMBOL_PATTERN$")
        private val STRUCTURE_EVENT_PATH = Regex("^/alerts\\?tab=structure&event=$EVENT_ID_PATTERN" + "$")

        internal fun alertDeepLink(symbol: String): String? {
            if (!ALERT_SYMBOL.matches(symbol)) return null
            return notificationDeepLink("/alerts?symbol=$symbol")
        }

        /**
         * 通知只允许跳回 DuckStrat 站内的预警页面：价格预警（按交易对）、结构预警列表与单条命中。
         * 登录页、站外地址、带额外参数或片段的拼接 URL 一律拒绝，避免 WebView 被通知深链带到别处。
         */
        internal fun notificationDeepLink(path: String): String? {
            val allowed = path == "/alerts" ||
                path == "/alerts?tab=structure" ||
                PRICE_ALERT_PATH.matches(path) ||
                STRUCTURE_EVENT_PATH.matches(path)
            return if (allowed) SITE_ORIGIN + path else null
        }

        /** 冷启动 / 热启动收到通知点击时校验完整地址：必须与白名单路径拼出的地址逐字一致 */
        internal fun urlFromNotification(url: String?): String? {
            if (url.isNullOrEmpty()) return null
            val uri = try {
                URI(url)
            } catch (error: URISyntaxException) {
                return null
            }
            if (uri.scheme != "https" || uri.host != "duckstrat.com" || uri.rawUserInfo != null ||
                uri.port != -1 || uri.rawFragment != null
            ) {
                return null
            }
            val expected = notificationDeepLink(uri.rawPath + (uri.rawQuery?.let { "?$it" } ?: "")) ?: return null
            return if (url == expected) expected else null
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
