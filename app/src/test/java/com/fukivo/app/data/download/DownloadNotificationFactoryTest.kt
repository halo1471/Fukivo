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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "tr-rTR")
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
        assertEquals(Notification.CATEGORY_PROGRESS, notification.category)
        assertTrue(notification.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
        assertActiveIcon(notification)
        assertEquals("Bölüm 1 · %50 (2/4)", text(notification))
        assertEquals(1, notification.actions?.size ?: 0)
        assertEquals("İptal", notification.actions?.firstOrNull()?.title?.toString())
    }

    @Test
    fun `toplam bilinmiyorken de aktif bildirim determinate kalir`() {
        val notification = build(
            DownloadState(
                chapterName = "Bölüm 1",
                phase = DownloadPhase.PREPARING,
            ),
        )

        assertEquals(0, notification.extras.getInt(Notification.EXTRA_PROGRESS_MAX))
        assertFalse(
            notification.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false),
        )
        assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertActiveIcon(notification)
        assertEquals(1, notification.actions?.size ?: 0)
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
        assertTerminalIcon(notification)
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
        assertTerminalIcon(notification)
        assertEquals("Hata: Ağ koptu", title(notification))
        assertTrue(text(notification).contains("Bölüm 1"))
    }

    @Test
    fun `iptal edilen indirme sonucu da statik ikon kullanir`() {
        val notification = build(
            DownloadState(
                chapterName = "Bölüm 1",
                phase = DownloadPhase.CANCELLED,
            ),
        )

        assertTrue(notification.flags and Notification.FLAG_AUTO_CANCEL != 0)
        assertTerminalIcon(notification)
        assertEquals("İşlem iptal edildi", title(notification))
    }

    @Test
    fun `indirme kanali kilit ekrani gorunurlugu public ve yeni kimlik kullanir`() {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            android.app.NotificationChannel(
                "chapter_downloads_v2",
                "Eski v2 kanal",
                NotificationManager.IMPORTANCE_MIN,
            ),
        )
        manager.createNotificationChannel(
            android.app.NotificationChannel(
                "chapter_downloads",
                "Eski kanal",
                NotificationManager.IMPORTANCE_MIN,
            ),
        )

        DownloadNotificationFactory.ensureChannel(context)

        assertEquals("chapter_downloads_v3", DownloadNotificationFactory.CHANNEL_ID)
        val channel = manager.getNotificationChannel(DownloadNotificationFactory.CHANNEL_ID)
        assertNotNull(channel)
        assertEquals(Notification.VISIBILITY_PUBLIC, channel.lockscreenVisibility)
        assertEquals(NotificationManager.IMPORTANCE_LOW, channel.importance)
        assertNull(channel.sound)
        assertFalse(channel.shouldVibrate())
        assertNull(manager.getNotificationChannel("chapter_downloads_v2"))
        assertNull(manager.getNotificationChannel("chapter_downloads"))
    }

    @Test
    fun `tamamlanan indirme bildirimi dusuk onemli kanal kullanir`() {
        DownloadNotificationFactory.ensureChannel(context)
        val notification = build(
            DownloadState(
                chapterName = "Bölüm 1",
                total = 4,
                completed = 4,
                phase = DownloadPhase.DONE,
            ),
        )
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = manager.getNotificationChannel(notification.channelId)
        assertNotNull(channel)
        assertEquals(NotificationManager.IMPORTANCE_LOW, channel.importance)
        assertEquals(Notification.VISIBILITY_PUBLIC, channel.lockscreenVisibility)
    }

    private fun assertActiveIcon(notification: Notification) {
        val name = context.resources.getResourceEntryName(notification.smallIcon.resId)
        assertEquals("stat_sys_download", name)
    }

    private fun assertTerminalIcon(notification: Notification) {
        val name = context.resources.getResourceEntryName(notification.smallIcon.resId)
        assertEquals("stat_sys_download_done", name)
    }
}
