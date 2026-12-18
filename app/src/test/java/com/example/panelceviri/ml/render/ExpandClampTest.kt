package com.example.panelceviri.data.analysis

import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.BubbleType
import com.example.panelceviri.ml.render.InpaintPixelCore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * expandWithinFlatBg sızıntı sınırı: genişletme bubbleRect + max(4px, %15) ile sınırlı.
 */
class ExpandClampTest {

    @Test
    fun `genisletme bubbleRect cevresi ile sinirli kalir`() {
        val bubble = BubbleBox(100, 100, 300, 200) // 200x100
        val huge = BubbleBox(0, 0, 800, 1500)

        val clamped = InpaintPixelCore.clampExpansionToBubble(huge, bubble)

        // maxGrow = max(4, 200*0.15=30) yatay, max(4, 100*0.15=15) dikey.
        assertEquals(70, clamped.left)   // 100-30
        assertEquals(85, clamped.top)    // 100-15
        assertEquals(330, clamped.right) // 300+30
        assertEquals(215, clamped.bottom) // 200+15
    }

    @Test
    fun `icerdeki genisletme aynen kalir`() {
        val bubble = BubbleBox(100, 100, 300, 200)
        val inside = BubbleBox(90, 90, 310, 210)

        val clamped = InpaintPixelCore.clampExpansionToBubble(inside, bubble)

        assertEquals(inside, clamped)
    }

    @Test
    fun `kucuk kutuda en az 4px pay birakilir`() {
        val bubble = BubbleBox(50, 50, 60, 60) // 10x10
        val huge = BubbleBox(0, 0, 200, 200)

        val clamped = InpaintPixelCore.clampExpansionToBubble(huge, bubble)

        assertTrue(clamped.left >= 46)
        assertTrue(clamped.top >= 46)
        assertTrue(clamped.right <= 64)
        assertTrue(clamped.bottom <= 64)
    }

    @Test
    fun `koharu temiz kirpim 24px payla genisler ve sayfaya kenetlenir`() {
        assertEquals(
            BubbleBox(14, 26, 114, 126),
            com.example.panelceviri.ml.render.CropBitmaps.koharuCleanCropRect(
                BubbleBox(38, 50, 90, 102), 800, 1200,
            ),
        )
        // Sayfa kenarında taşma kenetlenir.
        assertEquals(
            BubbleBox(0, 0, 40, 40),
            com.example.panelceviri.ml.render.CropBitmaps.koharuCleanCropRect(
                BubbleBox(10, 10, 20, 20), 40, 40,
            ),
        )
    }
}
