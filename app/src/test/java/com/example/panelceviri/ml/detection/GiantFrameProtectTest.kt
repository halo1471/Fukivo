package com.example.panelceviri.ml.detection

import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.BubbleType
import com.example.panelceviri.domain.analysis.DetectedBubble
import com.example.panelceviri.domain.analysis.DetectionSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * e5e7735 tabanı düzeltmeleri: dev çerçeve nested koruması + hata metni formatı.
 */
class GiantFrameAndDescribeTest {

    private fun bubble(
        id: String,
        box: BubbleBox,
        type: BubbleType = BubbleType.BUBBLE,
        score: Float = 0.9f,
    ) = DetectedBubble(
        id = id,
        chapterId = 1L,
        pagePath = "/p.png",
        pageIndex = 0,
        box = box,
        type = type,
        detectionSource = DetectionSource.ONNX,
        score = score,
    )

    @Test
    fun `dev cerceve icindeki kucuk baloncuklar korunur`() {
        val giant = bubble("giant", BubbleBox(10, 10, 790, 1490), score = 0.95f)
        val small1 = bubble("s1", BubbleBox(100, 200, 400, 350))
        val small2 = bubble("s2", BubbleBox(400, 600, 700, 750))

        val result = DetectionPostProcessor.eliminateNested(
            boxes = listOf(giant, small1, small2),
            pageWidth = 800,
            pageHeight = 1500,
        )

        assertEquals(3, result.size)
        assertTrue(result.any { it.id == "s1" })
        assertTrue(result.any { it.id == "s2" })
        assertTrue(result.any { it.id == "giant" })
        assertTrue(DetectionPostProcessor.isGiantFrame(giant.box, 800, 1500))
        assertFalse(DetectionPostProcessor.isGiantFrame(small1.box, 800, 1500))
    }

    @Test
    fun `normal ice ice kutularda nested eleme aynen calisir`() {
        val outer = bubble("outer", BubbleBox(100, 100, 400, 300), score = 0.95f)
        val inner = bubble("inner", BubbleBox(150, 150, 350, 250), score = 0.85f)

        val result = DetectionPostProcessor.eliminateNested(
            boxes = listOf(outer, inner),
            pageWidth = 800,
            pageHeight = 1500,
        )

        assertEquals(1, result.size)
        assertEquals("outer", result[0].id)
    }

    @Test
    fun `sayfa boyutu bilinmiyorsa eski davranis korunur`() {
        val outer = bubble("outer", BubbleBox(100, 100, 400, 300), score = 0.95f)
        val inner = bubble("inner", BubbleBox(150, 150, 350, 250), score = 0.85f)

        val result = DetectionPostProcessor.eliminateNested(listOf(outer, inner))

        assertEquals(1, result.size)
        assertEquals("outer", result[0].id)
    }
}
