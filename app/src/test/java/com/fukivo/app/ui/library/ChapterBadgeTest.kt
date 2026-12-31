package com.fukivo.app.ui.library

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.fukivo.app.data.analysis.TranslationQueueEntry
import com.fukivo.app.data.analysis.TranslationQueueMode
import com.fukivo.app.domain.model.ChapterStatus
import com.fukivo.app.domain.settings.AppLanguage
import com.fukivo.app.ui.locale.AppLocaleManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ChapterBadgeTest {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        AppLocaleManager.update(AppLanguage.TR)
    }

    @After
    fun tearDown() {
        AppLocaleManager.update(AppLanguage.SYSTEM)
    }

    @Test
    fun `toplam sayfa bilinmeyen canli is hazirlaniyor gosterir`() {
        assertEquals(
            "Yerel · Hazırlanıyor…",
            localWorkStatusText(
                context = context,
                engineLabel = "Yerel",
                paused = false,
                percent = 0,
                completedPages = 0,
                totalPages = 0,
                hasLiveEntry = true,
                chapterPageCount = 41,
            ),
        )
    }

    @Test
    fun `toplam sayfa yoksa gercek bolum sayfa sayisi kullanilir`() {
        assertEquals(
            "Yerel · %0 · 0/41",
            localWorkStatusText(
                context = context,
                engineLabel = "Yerel",
                paused = false,
                percent = 0,
                completedPages = 0,
                totalPages = 0,
                hasLiveEntry = false,
                chapterPageCount = 41,
            ),
        )
    }

    @Test
    fun `bilinen ilerleme aynen gosterilir`() {
        assertEquals(
            "Yerel · %40 · 6/41",
            localWorkStatusText(
                context = context,
                engineLabel = "Yerel",
                paused = false,
                percent = 40,
                completedPages = 6,
                totalPages = 41,
                hasLiveEntry = true,
                chapterPageCount = 41,
            ),
        )
    }

    @Test
    fun `ham sayfa durumunda idle rozet olur`() {
        val badge = chapterBadge(context, ChapterStatus.RAW, null)
        assertTrue(badge != null)
        assertEquals(ChapterBadgeTone.IDLE, badge!!.tone)
        assertEquals("Ham sayfalar", badge.label)
        assertNull(badge.percent)
    }

    @Test
    fun `duraklatilmis giris rozeti Duraklatildi ve X-Y gosterir`() {
        val entry = TranslationQueueEntry(
            chapterId = 1L,
            mode = TranslationQueueMode.SCAN,
            stage = "Duraklatıldı",
            percent = 40,
            completedPages = 2,
            totalPages = 5,
            active = false,
            paused = true,
        )
        val badge = chapterBadge(context, ChapterStatus.RAW, entry)
        assertTrue(badge != null)
        assertEquals("Yerel · Duraklatıldı", badge!!.label)
        assertEquals(ChapterBadgeTone.PAUSED, badge.tone)
        assertEquals("2/5", badge.pageProgressText)
    }

    @Test
    fun `bilinmeyen durumda rozet olmadan null doner`() {
        assertNull(chapterBadge(context, "BİZİ", null))
    }

    @Test
    fun `kuyruk girisi aktif ayrildirma gosterir`() {
        val entry = TranslationQueueEntry(
            chapterId = 1L,
            mode = TranslationQueueMode.SCAN,
            stage = "Analiz ediliyor",
            percent = 45,
            completedPages = 3,
            totalPages = 10,
            active = true,
        )
        val badge = chapterBadge(context, ChapterStatus.RAW, entry)
        assertTrue(badge != null)
        assertEquals(ChapterBadgeTone.ACTIVE, badge!!.tone)
        assertEquals("Yerel · Analiz ediliyor", badge.label)
        assertEquals(45, badge.percent)
        assertEquals("3/10", badge.pageProgressText)
    }

    @Test
    fun `kuyruk hatasinda hata rozeti ve detay olur`() {
        val entry = TranslationQueueEntry(
            chapterId = 1L,
            mode = TranslationQueueMode.SCAN,
            stage = "Hata",
            percent = 0,
            error = "boom",
        )
        val badge = chapterBadge(context, ChapterStatus.RAW, entry)
        assertTrue(badge != null)
        assertEquals(ChapterBadgeTone.ERROR, badge!!.tone)
        assertEquals("Hata", badge.label)
        assertEquals("boom", badge.detail)
    }

    @Test
    fun `analiz tamami durumunda done rozet olur`() {
        val badge = chapterBadge(context, ChapterStatus.ANALYZED, null)
        assertTrue(badge != null)
        assertEquals(ChapterBadgeTone.DONE, badge!!.tone)
        assertEquals("Analiz edildi", badge.label)
    }

    @Test
    fun `hazir ceviri durumunda done rozet olur`() {
        val badge = chapterBadge(context, ChapterStatus.TRANSLATED, null)
        assertTrue(badge != null)
        assertEquals(ChapterBadgeTone.DONE, badge!!.tone)
        assertEquals("Çeviri tamam", badge.label)
    }

    @Test
    fun `bilinmeyen hata durumu hata rozeti olur`() {
        val badge = chapterBadge(context, ChapterStatus.FAILED, null)
        assertTrue(badge != null)
        assertEquals(ChapterBadgeTone.ERROR, badge!!.tone)
        assertEquals("Hata", badge.label)
    }

    @Test
    fun `algila cevir girisinde asama yuzde ve sayfa ilerlemesi gorunur`() {
        val entry = TranslationQueueEntry(
            chapterId = 1L,
            mode = TranslationQueueMode.ANALYZE_AND_TRANSLATE,
            stage = "Algıla + Çevir · Algılanıyor",
            percent = 40,
            completedPages = 2,
            totalPages = 5,
            active = true,
        )
        val badge = chapterBadge(context, ChapterStatus.RAW, entry)
        assertTrue(badge != null)
        assertEquals(ChapterBadgeTone.ACTIVE, badge!!.tone)
        assertEquals("Algıla + Çevir · Algılanıyor", badge.label)
        assertEquals(40, badge.percent)
        assertEquals("2/5", badge.pageProgressText)
    }

    @Test
    fun `algila cevir duraklatildi rozeti yerel yazmaz`() {
        val entry = TranslationQueueEntry(
            chapterId = 1L,
            mode = TranslationQueueMode.ANALYZE_AND_TRANSLATE,
            stage = "Duraklatıldı",
            percent = 60,
            completedPages = 3,
            totalPages = 5,
            active = false,
            paused = true,
        )
        val badge = chapterBadge(context, ChapterStatus.RAW, entry)
        assertTrue(badge != null)
        assertEquals(ChapterBadgeTone.PAUSED, badge!!.tone)
        assertEquals("Algıla + Çevir · Duraklatıldı", badge.label)
        assertEquals("3/5", badge.pageProgressText)
    }
}
