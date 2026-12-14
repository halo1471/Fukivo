package com.example.panelceviri.ml.detection

import com.example.panelceviri.domain.analysis.BubbleBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** SFX öncesi geniş pencerenin saf geometrisi. */
class SfxEnclosureWindowTest {

    @Test
    fun `kenar payi kutunun buyuk kenarinin yuzde 90i`() {
        val window = SfxEnclosureWindow.around(
            BubbleBox(100, 100, 200, 160),
            pageWidth = 1000,
            pageHeight = 1000,
        )
        // max(100, 60) * 0.90 = 90
        assertEquals(BubbleBox(10, 10, 290, 250), window)
    }

    @Test
    fun `kucuk kutuda en az 64px pay`() {
        val window = SfxEnclosureWindow.around(
            BubbleBox(100, 100, 120, 120),
            pageWidth = 1000,
            pageHeight = 1000,
        )
        assertEquals(BubbleBox(36, 36, 184, 184), window)
    }

    @Test
    fun `buyuk kutuda pay 400px ile sinirlanir`() {
        val window = SfxEnclosureWindow.around(
            BubbleBox(100, 100, 900, 700),
            pageWidth = 2000,
            pageHeight = 2000,
        )
        assertEquals(BubbleBox(0, 0, 1300, 1100), window)
    }

    @Test
    fun `pencere sayfaya kenetlenir`() {
        val window = SfxEnclosureWindow.around(
            BubbleBox(0, 0, 50, 50),
            pageWidth = 100,
            pageHeight = 100,
        )
        assertEquals(BubbleBox(0, 0, 100, 100), window)
        assertTrue(window.right <= 100)
        assertTrue(window.bottom <= 100)
    }
}
