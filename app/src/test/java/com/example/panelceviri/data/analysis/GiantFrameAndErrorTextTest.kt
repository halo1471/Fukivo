package com.example.panelceviri.data.analysis

import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.BubbleType
import com.example.panelceviri.domain.analysis.DetectedBubble
import com.example.panelceviri.domain.analysis.DetectionSource
import com.example.panelceviri.ml.detection.DetectionPostProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tur 1 kalan-4: dev panel-boyu çerçeve küçük baloncukları yutmaz;
 * hata metni gerçek konumu gösterir ("bilinmeyen hata" yerine).
 */
class GiantFrameAndErrorTextTest {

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
        // Sayfa 800x1500; dev cerceve alanin %45'inden buyuk.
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
        assertTrue(
            DetectionPostProcessor.isGiantFrame(giant.box, 800, 1500),
        )
        assertFalse(
            DetectionPostProcessor.isGiantFrame(small1.box, 800, 1500),
        )
    }

    @Test
    fun `normal ice ice kutularda nested eleme aynen calisir`() {
        // Dev olmayan durumda eski davranıs: icteki kucuk kutu elenir.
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
    fun `hata metni sinif mesaj ve konum icerir bilinmeyen hata yazmaz`() {
        val error = IllegalStateException("InputImage width and height should be at least 32!")
        val text = ChapterAnalysisRepository.describeThrowable(error)
        assertTrue(text.contains("IllegalStateException"))
        assertTrue(text.contains("at least 32"))
        assertTrue(text.contains("@"))
        assertTrue(!text.contains("bilinmeyen hata"))

        val noMessage = ChapterAnalysisRepository.describeThrowable(
            IllegalStateException(),
        )
        assertTrue(noMessage.contains("IllegalStateException"))
        assertTrue(!noMessage.contains("bilinmeyen hata"))
    }
}
