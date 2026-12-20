package com.example.panelceviri.ui.library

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
        assertEquals("Sayfa 3 / 10 tamamlandı · %50", koharuProgressText(progress, 0.5f))
        assertEquals(
            0f,
            koharuProgressFraction(progress.copy(totalCount = 0)),
        )
        assertEquals(
            1f,
            koharuProgressFraction(progress.copy(completedCount = 99)),
        )
    }
}
