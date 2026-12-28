package com.fukivo.app.data.download

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.fukivo.app.domain.download.DownloadPhase
import com.fukivo.app.domain.download.DownloadState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ServiceTerminalCleanupTest {

    private lateinit var context: Context
    private lateinit var manager: NotificationManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val app = context.applicationContext as android.app.Application
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }

    private fun activeNotification(): Notification = DownloadNotificationFactory.build(
        context,
        DownloadState(
            chapterName = "Bölüm 1",
            total = 4,
            completed = 2,
            phase = DownloadPhase.DOWNLOADING,
        ),
    )

    private fun terminalNotification(phase: DownloadPhase): Notification =
        DownloadNotificationFactory.build(
            context,
            DownloadState(
                chapterName = "Bölüm 1",
                total = 4,
                completed = 4,
                phase = phase,
                message = if (phase == DownloadPhase.FAILED) "Ağ koptu" else null,
            ),
        )

    private class Callbacks {
        var foregroundStops = 0
        var lockReleases = 0
        var selfStops = 0
    }

    private fun cleanup(
        callbacks: Callbacks,
        stopForeground: () -> Unit = { callbacks.foregroundStops++ },
    ) = ServiceTerminalCleanup(
        notificationManager = manager,
        activeNotificationId = ACTIVE_ID,
        resultNotificationId = RESULT_ID,
        stopForeground = stopForeground,
        releaseLocks = { callbacks.lockReleases++ },
        stopSelf = { callbacks.selfStops++ },
    )

    @Test
    fun `tamamlaninca aktif bildirim kaldirilir sonuc kalir kilit ve servis birakilir`() {
        manager.notify(ACTIVE_ID, activeNotification())
        val callbacks = Callbacks()
        val cleanup = cleanup(callbacks)

        cleanup.finish(terminalNotification(DownloadPhase.DONE))

        assertTrue(cleanup.isFinished)
        assertNull(shadowOf(manager).getNotification(ACTIVE_ID))
        assertNotNull(shadowOf(manager).getNotification(RESULT_ID))
        assertEquals(1, callbacks.foregroundStops)
        assertEquals(1, callbacks.lockReleases)
        assertEquals(1, callbacks.selfStops)

        // Ikinci cagri kaynaklari tekrar birakmaz veya bildirim uretmez.
        cleanup.finish(terminalNotification(DownloadPhase.DONE))
        assertEquals(1, callbacks.lockReleases)
        assertEquals(1, callbacks.selfStops)
    }

    @Test
    fun `iptal ve hata sonuclarinda da ayni temizlik yapilir`() {
        listOf(DownloadPhase.CANCELLED, DownloadPhase.FAILED).forEach { phase ->
            manager.cancelAll()
            manager.notify(ACTIVE_ID, activeNotification())
            val callbacks = Callbacks()
            val cleanup = cleanup(callbacks)

            cleanup.finish(terminalNotification(phase))

            assertNull(shadowOf(manager).getNotification(ACTIVE_ID))
            assertNotNull(shadowOf(manager).getNotification(RESULT_ID))
            assertEquals(1, callbacks.foregroundStops)
            assertEquals(1, callbacks.lockReleases)
            assertEquals(1, callbacks.selfStops)
        }
    }

    @Test
    fun `sonuc yoksa da aktif bildirim kaldirilir kilit ve servis birakilir`() {
        manager.notify(ACTIVE_ID, activeNotification())
        val callbacks = Callbacks()
        val cleanup = cleanup(callbacks)

        cleanup.finish(null)

        assertNull(shadowOf(manager).getNotification(ACTIVE_ID))
        assertNull(shadowOf(manager).getNotification(RESULT_ID))
        assertEquals(1, callbacks.foregroundStops)
        assertEquals(1, callbacks.lockReleases)
        assertEquals(1, callbacks.selfStops)
    }

    @Test
    fun `stopForeground hata verse de kilitler birakilir ve servis durur`() {
        manager.notify(ACTIVE_ID, activeNotification())
        val callbacks = Callbacks()
        val cleanup = cleanup(callbacks, stopForeground = {
            callbacks.foregroundStops++
            throw IllegalStateException("foreground zaten durmus")
        })

        cleanup.finish(terminalNotification(DownloadPhase.DONE))

        assertEquals(1, callbacks.lockReleases)
        assertEquals(1, callbacks.selfStops)
        assertNull(shadowOf(manager).getNotification(ACTIVE_ID))
        assertNotNull(shadowOf(manager).getNotification(RESULT_ID))
    }

    private companion object {
        const val ACTIVE_ID = 9101
        const val RESULT_ID = 9102
    }
}
