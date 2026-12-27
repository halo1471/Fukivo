package com.fukivo.app.data.download

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.fukivo.app.domain.download.DownloadPhase
import com.fukivo.app.domain.download.DownloadState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DownloadNotificationFactoryTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun build(state: DownloadState): Notification =
        DownloadNotificationFactory.build(context, state)

    private fun title(notification: Notification): String =
        notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()

    private fun text(notification: Notification): String =
        notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()

    @Test
    fun `indirme surerken gercek ilerleme ve iptal aksiyonu gosterir`() {
        val notification = build(
            DownloadState(
                chapterName = "Bölüm 1",
                total = 4,
                completed = 2,
                failed = 0,
                phase = DownloadPhase.DOWNLOADING,
            ),
        )

        assertEquals(4, notification.extras.getInt(Notification.EXTRA_PROGRESS_MAX))
        assertEquals(2, notification.extras.getInt(Notification.EXTRA_PROGRESS))
        assertFalse(
            notification.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false),
        )
        assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertEquals(Notification.VISIBILITY_PUBLIC, notification.visibility)
        assertTrue(text(notification).contains("2/4"))
        assertEquals(1, notification.actions?.size ?: 0)
        assertEquals("İptal", notification.actions?.firstOrNull()?.title?.toString())
    }

    @Test
    fun `indirme tamamlaninca sonuc bildirimi temizlenir`() {
        val notification = build(
            DownloadState(
                chapterName = "Bölüm 1",
                total = 4,
                completed = 4,
                phase = DownloadPhase.DONE,
            ),
        )

        assertEquals(0, notification.extras.getInt(Notification.EXTRA_PROGRESS_MAX))
        assertEquals(0, notification.extras.getInt(Notification.EXTRA_PROGRESS))
        assertFalse(
            notification.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false),
        )
        assertEquals(0, notification.flags and Notification.FLAG_ONGOING_EVENT)
        assertTrue(notification.flags and Notification.FLAG_AUTO_CANCEL != 0)
        assertTrue(notification.actions.isNullOrEmpty())
        assertEquals(Notification.VISIBILITY_PUBLIC, notification.visibility)
        assertEquals("İndirme tamamlandı", title(notification))
        assertTrue(text(notification).contains("Bölüm 1"))
    }

    @Test
    fun `indirme hatasinda hata bildirimi kalir`() {
        val notification = build(
            DownloadState(
                chapterName = "Bölüm 1",
                phase = DownloadPhase.FAILED,
                message = "Ağ koptu",
            ),
        )

        assertTrue(notification.actions.isNullOrEmpty())
        assertTrue(notification.flags and Notification.FLAG_AUTO_CANCEL != 0)
        assertEquals("Hata: Ağ koptu", title(notification))
        assertTrue(text(notification).contains("Bölüm 1"))
    }

    @Test
    fun `indirme kanali kilit ekrani gorunurlugu public`() {
        DownloadNotificationFactory.ensureChannel(context)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = manager.getNotificationChannel(DownloadNotificationFactory.CHANNEL_ID)
        assertNotNull(channel)
        assertEquals(Notification.VISIBILITY_PUBLIC, channel.lockscreenVisibility)
    }
}
