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
