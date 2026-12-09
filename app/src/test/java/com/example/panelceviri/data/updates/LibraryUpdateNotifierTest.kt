package com.example.panelceviri.data.updates

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LibraryUpdateNotifierTest {

    @Test
    fun `bildirim izni reddedildiyse sessizce atlar cokme uretmez`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Shadows.shadowOf(context.applicationContext as android.app.Application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        // On kosul: izin gercekten reddedilmis olmali.
        assertTrue(
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED,
        )

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val shadow = Shadows.shadowOf(manager)

        // Hata firlatmadan donmeli ve bildirim yayinlanmamali.
        LibraryUpdateNotifierImpl(context).notify("Seri", 3)

        assertEquals(0, shadow.allNotifications.size)
    }
}
