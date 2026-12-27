package com.fukivo.app.data.analysis

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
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
        assertEquals("Baloncuk analizi / çeviri", title(notification))
        assertTrue(text(notification).contains("2/5"))
        assertTrue(text(notification).contains("%40"))
        assertNotNull(notification.actions)
        assertEquals(1, notification.actions.size)
        assertEquals("İptal", notification.actions.first().title.toString())
    }

    @Test
    fun `toplam bilinmiyorsa ilerleme belirsiz kalir`() {
        val notification = build(
            TranslationNotificationState(
                phase = TranslationNotificationPhase.RUNNING,
                stage = "Sırada",
                percent = 0,
                current = 0,
                total = 0,
            ),
        )

        assertTrue(
            notification.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false),
        )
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
    }

    @Test
    fun `kanal kilit ekrani gorunurlugu public ve kimlik korunur`() {
        TranslationNotificationFactory.ensureChannel(context)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = manager.getNotificationChannel(TranslationNotificationFactory.CHANNEL_ID)
        assertNotNull(channel)
        assertEquals(Notification.VISIBILITY_PUBLIC, channel.lockscreenVisibility)
        assertEquals(NotificationManager.IMPORTANCE_LOW, channel.importance)
    }
}
