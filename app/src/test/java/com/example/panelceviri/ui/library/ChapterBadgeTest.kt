package com.example.panelceviri.ui.library

import com.example.panelceviri.data.analysis.TranslationQueueEntry
import com.example.panelceviri.data.analysis.TranslationQueueMode
import com.example.panelceviri.domain.model.ChapterStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterBadgeTest {

    @Test
    fun `ham sayfa durumunda idle rozet olur`() {
        val badge = chapterBadge(ChapterStatus.RAW, null)
        assertTrue(badge != null)
        assertEquals(ChapterBadgeTone.IDLE, badge!!.tone)
        assertEquals("Ham sayfalar", badge.label)
        assertNull(badge.percent)
    }

    @Test
    fun `bilinmeyen durumda rozet olmadan null doner`() {
        assertNull(chapterBadge("BİZİ", null))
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
        val badge = chapterBadge(ChapterStatus.RAW, entry)
        assertTrue(badge != null)
        assertEquals(ChapterBadgeTone.ACTIVE, badge!!.tone)
        assertEquals("Analiz ediliyor", badge.label)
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
        val badge = chapterBadge(ChapterStatus.RAW, entry)
        assertTrue(badge != null)
        assertEquals(ChapterBadgeTone.ERROR, badge!!.tone)
        assertEquals("Hata", badge.label)
        assertEquals("boom", badge.detail)
    }

    @Test
    fun `analiz tamami durumunda done rozet olur`() {
        val badge = chapterBadge(ChapterStatus.ANALYZED, null)
        assertTrue(badge != null)
        assertEquals(ChapterBadgeTone.DONE, badge!!.tone)
        assertEquals("Analiz edildi", badge.label)
    }

    @Test
    fun `hazir ceviri durumunda done rozet olur`() {
        val badge = chapterBadge(ChapterStatus.TRANSLATED, null)
        assertTrue(badge != null)
        assertEquals(ChapterBadgeTone.DONE, badge!!.tone)
        assertEquals("Çeviri tamam", badge.label)
    }

    @Test
    fun `bilinmeyen hata durumu hata rozeti olur`() {
        val badge = chapterBadge(ChapterStatus.FAILED, null)
        assertTrue(badge != null)
        assertEquals(ChapterBadgeTone.ERROR, badge!!.tone)
        assertEquals("Hata", badge.label)
    }
}
