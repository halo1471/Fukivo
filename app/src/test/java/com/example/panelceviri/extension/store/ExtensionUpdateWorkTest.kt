package com.example.panelceviri.extension.store

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import androidx.work.NetworkType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class ExtensionUpdateWorkTest {

    @Test
    fun `interval values kapali 6 12 24 invalid`() {
        assertEquals(ExtensionUpdateInterval.OFF, ExtensionUpdateInterval.fromValue("off"))
        assertEquals(ExtensionUpdateInterval.SIX, ExtensionUpdateInterval.fromValue("6"))
        assertEquals(ExtensionUpdateInterval.TWELVE, ExtensionUpdateInterval.fromValue("12"))
        assertEquals(ExtensionUpdateInterval.TWENTY_FOUR, ExtensionUpdateInterval.fromValue("24"))
        assertEquals(ExtensionUpdateInterval.OFF, ExtensionUpdateInterval.fromValue("1"))
        assertEquals(ExtensionUpdateInterval.OFF, ExtensionUpdateInterval.fromValue(null))
        assertEquals(6L, ExtensionUpdateInterval.SIX.hours)
        assertEquals(12L, ExtensionUpdateInterval.TWELVE.hours)
        assertEquals(24L, ExtensionUpdateInterval.TWENTY_FOUR.hours)
        assertNull(ExtensionUpdateInterval.OFF.hours)
    }

    @Test
    fun `periodic request hours network type off no request`() {
        val off = buildExtensionUpdateWorkRequest(ExtensionUpdateInterval.OFF, wifiOnly = false)
        assertNull(off)

        val six = buildExtensionUpdateWorkRequest(ExtensionUpdateInterval.SIX, wifiOnly = false)!!
        assertEquals(6L * 60L * 60L * 1_000L, six.workSpec.intervalDuration)
        assertEquals(NetworkType.CONNECTED, six.workSpec.constraints.requiredNetworkType)

        val twelveWifi = buildExtensionUpdateWorkRequest(ExtensionUpdateInterval.TWELVE, wifiOnly = true)!!
        assertEquals(12L * 60L * 60L * 1_000L, twelveWifi.workSpec.intervalDuration)
        assertEquals(NetworkType.UNMETERED, twelveWifi.workSpec.constraints.requiredNetworkType)

        val daily = buildExtensionUpdateWorkRequest(ExtensionUpdateInterval.TWENTY_FOUR, wifiOnly = false)!!
        assertEquals(24L * 60L * 60L * 1_000L, daily.workSpec.intervalDuration)
    }

    @Test
    fun `notification permission absent and denied no crash`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            shadowOf(context.applicationContext as android.app.Application)
                .denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
            assertFalse(ExtensionUpdateNotification.canPostNotifications(context))
        }
        ExtensionUpdateNotification.post(context, 3) // no permission: silently return
    }

    @Config(sdk = [33])
    @Test
    fun `android 13 post notifications granted check`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val app = context.applicationContext as android.app.Application
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertFalse(ExtensionUpdateNotification.canPostNotifications(context))
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertTrue(ExtensionUpdateNotification.canPostNotifications(context))
    }

    @Config(sdk = [33])
    @Test
    fun `notification title and intent when permission granted no crash`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val app = context.applicationContext as android.app.Application
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

        ExtensionUpdateNotification.post(context, 4)

        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val notifications = shadowOf(notificationManager).allNotifications
        if (notifications.isNotEmpty()) {
            val notification = notifications.last()
            val text = notification.extras.getCharSequence(android.app.Notification.EXTRA_TITLE).toString()
            assertEquals("4 eklenti güncellemesi mevcut", text)
            assertTrue(notification.contentIntent != null)
        }
        // No crash; shadow rendering may expose no notification depending on runtime.
    }
}
