package com.example.panelceviri.ml.detection

import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.DetectionPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockMergerTest {

    private fun line(text: String, top: Int, height: Int = 20, left: Int = 100, right: Int = 400) =
        TextLineBox(text, BubbleBox(left, top, right, top + height))

    @Test
    fun `birlestirme esigi 1_45 avgLineHeight kullanir`() {
        // avgH = 20, eşik = 29. dy=20 birleşir, dy=30 birleşmez.
        val blocks = BlockMerger.merge(
            listOf(
                line("ilk", top = 100),
                line("ikinci", top = 140),
                line("ucuncu", top = 190),
            ),
        )
        assertEquals(2, blocks.size)
        assertEquals("ilk\nikinci", blocks[0].text)
        assertEquals("ucuncu", blocks[1].text)
    }

    @Test
    fun `surekli cizgi bariyeri birlestirmeyi keser`() {
        val blocks = BlockMerger.merge(
            listOf(line("ust", top = 100), line("alt", top = 140)),
            barrierY = listOf(130),
        )
        assertEquals(2, blocks.size)
    }

    @Test
    fun `ayri sutunlar birlestirilmez`() {
        val blocks = BlockMerger.merge(
            listOf(
                line("sol", top = 100, left = 0, right = 200),
                line("sag", top = 110, left = 600, right = 900),
            ),
        )
        assertEquals(2, blocks.size)
    }

    @Test
    fun `yedek aktifken kurtarma calismaz`() {
        assertFalse(DetectionPolicy.shouldRunMlKitRescue(fallbackActive = true))
        assertTrue(DetectionPolicy.shouldRunMlKitRescue(fallbackActive = false))
    }
}
