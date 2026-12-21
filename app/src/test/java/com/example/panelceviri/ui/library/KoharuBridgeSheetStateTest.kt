package com.example.panelceviri.ui.library

import com.example.panelceviri.data.analysis.KoharuProgress
import com.example.panelceviri.data.analysis.koharuPercent
import com.example.panelceviri.data.analysis.paused
import com.example.panelceviri.data.analysis.resumed
import org.junit.Assert.assertEquals
import org.junit.Test

class KoharuBridgeSheetStateTest {

    @Test
    fun `baslangic sayfa numarasi gecerli araliga kirpilir`() {
        assertEquals(1, koharuInitialPageNumber(0, 10))
        assertEquals(1, koharuInitialPageNumber(-5, 10))
        assertEquals(10, koharuInitialPageNumber(11, 10))
        assertEquals(4, koharuInitialPageNumber(4, 10))
        assertEquals(1, koharuInitialPageNumber(3, 0))
    }

    @Test
    fun `tek sayfa kapsami sifir tabanli dizin verir`() {
        assertEquals(0, koharuSelectedPageIndex(KoharuPageScope.SINGLE, 1, 10))
        assertEquals(6, koharuSelectedPageIndex(KoharuPageScope.SINGLE, 7, 10))
        assertEquals(9, koharuSelectedPageIndex(KoharuPageScope.SINGLE, 99, 10))
    }

    @Test
    fun `tum sayfalar kapsami dizin gondermez`() {
        assertEquals(null, koharuSelectedPageIndex(KoharuPageScope.ALL, 4, 10))
    }

    @Test
    fun `ilerleme orani ve metni sinirli hesaplanir`() {
        val progress = com.example.panelceviri.data.analysis.KoharuProgress(
            currentPageNumber = 3,
            completedCount = 5,
            totalCount = 10,
            stageLabel = "Koharu · Tüm Hat",
        )
        assertEquals(0.5f, koharuProgressFraction(progress))
        assertEquals("5 / 10 sayfa (%50)", koharuProgressText(progress, 0.5f))
        assertEquals(
            0f,
            koharuProgressFraction(progress.copy(totalCount = 0)),
        )
        assertEquals(
            1f,
            koharuProgressFraction(progress.copy(completedCount = 99)),
        )
    }

    @Test
    fun `duraklatma sayilari korur devam ayni asamalarla surer`() {
        val progress = KoharuProgress(
            currentPageNumber = 4,
            completedCount = 3,
            totalCount = 9,
            stageLabel = "Koharu · Tüm Hat",
            chapterId = 7L,
            stageSet = setOf("detect", "recognize"),
            pageIndex = null,
        )
        val paused = progress.paused()
        assertEquals(true, paused.isPaused)
        assertEquals(3, paused.completedCount)
        assertEquals(9, paused.totalCount)
        assertEquals(koharuPercent(3, 9), koharuPercent(paused.completedCount, paused.totalCount))
        val resumed = paused.resumed()
        assertEquals(false, resumed.isPaused)
        assertEquals(progress.stageSet, resumed.stageSet)
        assertEquals(progress.pageIndex, resumed.pageIndex)
        assertEquals(progress.completedCount, resumed.completedCount)
        assertEquals(38, koharuPercent(3, 8))
    }
}
