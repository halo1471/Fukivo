package com.example.panelceviri.ui.library

import org.junit.Assert.assertEquals
import org.junit.Test

class ChapterActionsSheetTest {

    @Test
    fun `ozet sayfa sayisini ve durum rozetini birlikte gosterir`() {
        assertEquals("12 sayfa", chapterActionsSummary(12, null))
        assertEquals(
            "12 sayfa · Analiz edildi",
            chapterActionsSummary(
                12,
                ChapterActionsStatus(label = "Analiz edildi", tone = ChapterBadgeTone.DONE),
            ),
        )
    }

    @Test
    fun `bos rozet etiketi ozete eklenmez`() {
        assertEquals(
            "3 sayfa",
            chapterActionsSummary(
                3,
                ChapterActionsStatus(label = " ", tone = ChapterBadgeTone.IDLE),
            ),
        )
    }
}
