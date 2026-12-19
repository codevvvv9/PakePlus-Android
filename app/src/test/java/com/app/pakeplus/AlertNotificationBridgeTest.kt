package com.app.pakeplus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertNotificationBridgeTest {
    @Test
    fun alertDeepLinkAcceptsOnlyServerSideAlertSymbols() {
        assertEquals(
            "https://duckstrat.com/alerts?symbol=BTCUSDT",
            AlertNotificationBridge.alertDeepLink("BTCUSDT")
        )
        assertEquals(
            "https://duckstrat.com/alerts?symbol=ETH1",
            AlertNotificationBridge.alertDeepLink("ETH1")
        )
        assertNull(AlertNotificationBridge.alertDeepLink("BTC-USDT"))
        assertNull(AlertNotificationBridge.alertDeepLink("https://evil.example"))
        assertNull(AlertNotificationBridge.alertDeepLink(""))
    }

    @Test
    fun notificationDeepLinkAcceptsOnlyDuckStratAlertPages() {
        val eventId = "8f14e45f-ceea-467f-a9f2-3c1e47b2b1aa"
        assertEquals(
            "https://duckstrat.com/alerts?symbol=BTCUSDT",
            AlertNotificationBridge.notificationDeepLink("/alerts?symbol=BTCUSDT")
        )
        assertEquals(
            "https://duckstrat.com/alerts",
            AlertNotificationBridge.notificationDeepLink("/alerts")
        )
        assertEquals(
            "https://duckstrat.com/alerts?tab=structure",
            AlertNotificationBridge.notificationDeepLink("/alerts?tab=structure")
        )
        assertEquals(
            "https://duckstrat.com/alerts?tab=structure&event=$eventId",
            AlertNotificationBridge.notificationDeepLink("/alerts?tab=structure&event=$eventId")
        )
        val rejected = listOf(
            "", "/login", "https://duckstrat.com/alerts?tab=structure", "//evil.example/alerts",
            "/alerts?symbol=../secret", "/alerts?symbol=btcusdt", "/alerts?tab=structure&event=not-a-uuid",
            "/alerts?tab=structure&event=$eventId&next=https://evil.example", "/alerts?tab=structure/",
            "/alerts?symbol=BTCUSDT#fragment", "/alerts/?tab=structure", "/alertsr"
        )
        for (path in rejected) {
            // 显式上转型为 Any?：JUnit 4.13 同时有「消息在前/在后」两组重载，两个字符串实参会产生重载歧义
            assertNull("path $path", AlertNotificationBridge.notificationDeepLink(path) as Any?)
        }
    }

    @Test
    fun urlFromNotificationRequiresExactOriginAndAllowlistedPath() {
        val eventId = "8f14e45f-ceea-467f-a9f2-3c1e47b2b1aa"
        assertEquals(
            "https://duckstrat.com/alerts?symbol=BTCUSDT",
            AlertNotificationBridge.urlFromNotification("https://duckstrat.com/alerts?symbol=BTCUSDT")
        )
        assertEquals(
            "https://duckstrat.com/alerts?tab=structure",
            AlertNotificationBridge.urlFromNotification("https://duckstrat.com/alerts?tab=structure")
        )
        assertEquals(
            "https://duckstrat.com/alerts?tab=structure&event=$eventId",
            AlertNotificationBridge.urlFromNotification("https://duckstrat.com/alerts?tab=structure&event=$eventId")
        )
        val rejected = listOf(
            null, "", "/alerts?tab=structure", "http://duckstrat.com/alerts?tab=structure",
            "https://evil.example/alerts?tab=structure", "https://duckstrat.com.evil.example/alerts?tab=structure",
            "https://duckstrat.com:8443/alerts?tab=structure", "https://user@duckstrat.com/alerts?tab=structure",
            "https://duckstrat.com/alerts?tab=structure#", "https://duckstrat.com/alerts?tab=structure&event=nope",
            "https://duckstrat.com/login?next=/alerts",
            "https://duckstrat.com/alerts?tab=structure&event=$eventId&x=1"
        )
        for (url in rejected) {
            assertNull("url $url", AlertNotificationBridge.urlFromNotification(url) as Any?)
        }
    }

    @Test
    fun notificationIdUsesStableAlertIdHash() {
        assertEquals(
            AlertNotificationBridge.notificationIdFor("alert-1"),
            AlertNotificationBridge.notificationIdFor("alert-1")
        )
        assertNotEquals(
            AlertNotificationBridge.notificationIdFor("alert-1"),
            AlertNotificationBridge.notificationIdFor("alert-2")
        )
    }

    @Test
    fun channelImportanceMustNotBeNone() {
        assertTrue(AlertNotificationBridge.channelImportanceAllowsNotifications(null))
        assertFalse(AlertNotificationBridge.channelImportanceAllowsNotifications(0))
        assertTrue(AlertNotificationBridge.channelImportanceAllowsNotifications(4))
    }

    @Test
    fun permissionStateSeparatesFirstRequestDenialAndChannelBlocking() {
        assertEquals(
            "default",
            AlertNotificationBridge.permissionStateFor(false, false, true, false, true)
        )
        assertEquals(
            "denied",
            AlertNotificationBridge.permissionStateFor(false, false, true, true, true)
        )
        assertEquals(
            "denied",
            AlertNotificationBridge.permissionStateFor(true, true, false, true, true)
        )
        assertEquals(
            "denied",
            AlertNotificationBridge.permissionStateFor(true, false, true, false, false)
        )
        assertEquals(
            "granted",
            AlertNotificationBridge.permissionStateFor(true, true, true, true, true)
        )
        assertEquals(
            "granted",
            AlertNotificationBridge.permissionStateFor(true, true, true, false, false)
        )
    }
}
