package com.fukivo.app.data.analysis

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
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
class TranslationNotificationFactoryTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun build(state: TranslationNotificationState): Notification =
        TranslationNotificationFactory.build(context, state)

    private fun title(notification: Notification): String =
        notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()

    private fun text(notification: Notification): String =
        notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()

    @Test
    fun `devam ederken gercek ilerleme public gorunurluk ve iptal aksiyonu`() {
        val notification = build(
            TranslationNotificationState(
                phase = TranslationNotificationPhase.RUNNING,
                stage = "Çevriliyor",
                percent = 40,
                current = 2,
                total = 5,
                chapterTitle = "Bölüm 1",
            ),
        )

        assertEquals(5, notification.extras.getInt(Notification.EXTRA_PROGRESS_MAX))
        assertEquals(2, notification.extras.getInt(Notification.EXTRA_PROGRESS))
        assertFalse(
            notification.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false),
        )
        assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue(notification.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
        assertEquals(0, notification.flags and Notification.FLAG_AUTO_CANCEL)
        assertEquals(Notification.VISIBILITY_PUBLIC, notification.visibility)
        assertEquals(Notification.CATEGORY_PROGRESS, notification.category)
        assertActiveIcon(notification)
        assertEquals("Baloncuk analizi / çeviri", title(notification))
        assertEquals("Çevriliyor · %40 (2/5) · Bölüm 1", text(notification))
        assertNotNull(notification.actions)
        assertEquals(1, notification.actions.size)
        assertEquals("İptal", notification.actions.first().title.toString())
    }

    @Test
    fun `toplam bilinmiyorsa da determinate ilerleme ve iptal aksiyonu gosterir`() {
        val notification = build(
            TranslationNotificationState(
                phase = TranslationNotificationPhase.RUNNING,
                stage = "Sırada",
                percent = 0,
                current = 0,
                total = 0,
            ),
        )

        assertFalse(
            notification.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false),
        )
        assertEquals(0, notification.extras.getInt(Notification.EXTRA_PROGRESS_MAX))
        assertActiveIcon(notification)
        assertEquals(1, notification.actions.size)
    }

    @Test
    fun `tamamlaninca temiz sonuc bildirimi kalir`() {
        val notification = build(
            TranslationNotificationState(
                phase = TranslationNotificationPhase.COMPLETED,
                completionTitle = "Çeviri tamamlandı",
                detail = "Bölüm 1",
            ),
        )
        assertTerminal(notification)
        assertEquals("Çeviri tamamlandı", title(notification))
        assertEquals("Bölüm 1", text(notification))
    }

    @Test
    fun `iptal edilince temiz sonuc bildirimi kalir`() {
        val notification = build(
            TranslationNotificationState(
                phase = TranslationNotificationPhase.CANCELLED,
                detail = "Bölüm 1",
            ),
        )
        assertTerminal(notification)
        assertEquals("İşlem iptal edildi", title(notification))
        assertEquals("Bölüm 1", text(notification))
    }

    @Test
    fun `hata durumunda hata baslikli temiz sonuc bildirimi kalir`() {
        val notification = build(
            TranslationNotificationState(
                phase = TranslationNotificationPhase.FAILED,
                detail = "Bölüm 1",
                errorMessage = "Ağ hatası",
            ),
        )
        assertTerminal(notification)
        assertEquals("Hata: Ağ hatası", title(notification))
        assertEquals("Bölüm 1", text(notification))
    }

    private fun assertTerminal(notification: Notification) {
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
    }

    private fun assertActiveIcon(notification: Notification) {
        val name = context.resources.getResourceEntryName(notification.smallIcon.resId)
        assertEquals("stat_sys_download", name)
    }

    private fun assertTerminalIcon(notification: Notification) {
        val name = context.resources.getResourceEntryName(notification.smallIcon.resId)
        assertEquals("ic_stat_fukivo", name)
    }

    @Test
    fun `kanal kilit ekrani gorunurlugu public ve yeni kimlik kullanir`() {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            android.app.NotificationChannel(
                "translation_queue_v2",
                "Eski v2 kanal",
                NotificationManager.IMPORTANCE_MIN,
            ),
        )
        manager.createNotificationChannel(
            android.app.NotificationChannel(
                "translation_queue",
                "Eski kanal",
                NotificationManager.IMPORTANCE_MIN,
            ),
        )

        TranslationNotificationFactory.ensureChannel(context)

        assertEquals("translation_queue_v3", TranslationNotificationFactory.CHANNEL_ID)
        val channel = manager.getNotificationChannel(TranslationNotificationFactory.CHANNEL_ID)
        assertNotNull(channel)
        assertEquals(Notification.VISIBILITY_PUBLIC, channel.lockscreenVisibility)
        assertEquals(NotificationManager.IMPORTANCE_LOW, channel.importance)
        assertNull(channel.sound)
        assertFalse(channel.shouldVibrate())
        assertNull(manager.getNotificationChannel("translation_queue_v2"))
        assertNull(manager.getNotificationChannel("translation_queue"))
    }

    @Test
    fun `tamamlanan bildirim dusuk onemli kanal kullanir`() {
        TranslationNotificationFactory.ensureChannel(context)
        val notification = build(
            TranslationNotificationState(
                phase = TranslationNotificationPhase.COMPLETED,
                completionTitle = "Analiz tamamlandı",
                detail = "Bölüm 1",
            ),
        )
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = manager.getNotificationChannel(notification.channelId)
        assertNotNull(channel)
        assertEquals(NotificationManager.IMPORTANCE_LOW, channel.importance)
        assertEquals(Notification.VISIBILITY_PUBLIC, channel.lockscreenVisibility)
    }
}
