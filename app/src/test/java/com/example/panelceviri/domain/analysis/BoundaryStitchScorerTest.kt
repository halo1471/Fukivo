package com.example.panelceviri.domain.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BoundaryStitchScorerTest {

    private fun bubble(
        id: String,
        pageIndex: Int,
        box: BubbleBox,
        type: BubbleType = BubbleType.BUBBLE,
        source: DetectionSource = DetectionSource.ONNX,
        touchesTop: Boolean = false,
        touchesBottom: Boolean = false,
        manual: Boolean = false,
    ) = DetectedBubble(
        id = id,
        chapterId = 1L,
        pagePath = "/tmp/page$pageIndex.jpg",
        pageIndex = pageIndex,
        box = box,
        type = type,
        detectionSource = source,
        touchesTop = touchesTop,
        touchesBottom = touchesBottom,
        isManual = manual,
    )

    private fun lower(width: Int = 200, type: BubbleType = BubbleType.BUBBLE, source: DetectionSource = DetectionSource.ONNX) =
        bubble(
            "lower", 1, BubbleBox(100, 900, 100 + width, 1000),
            type = type, source = source, touchesBottom = true,
        )

    private fun upper(width: Int = 200, type: BubbleType = BubbleType.BUBBLE, source: DetectionSource = DetectionSource.ONNX) =
        bubble(
            "upper", 2, BubbleBox(100, 0, 100 + width, 120),
            type = type, source = source, touchesTop = true,
        )

    @Test
    fun `gecis cifti puanlanir`() {
        val score = BoundaryStitchScorer.score(lower(), upper(), 1000, 1000)
        assertNotNull(score)
        assertTrue(score!! > 0f)
    }

    @Test
    fun `SFX asla birlestirilmez`() {
        assertNull(
            BoundaryStitchScorer.score(
                lower(type = BubbleType.SFX),
                upper(),
                1000, 1000,
            ),
        )
        assertNull(
            BoundaryStitchScorer.score(
                lower(),
                upper(type = BubbleType.SFX),
                1000, 1000,
            ),
        )
    }

    @Test
    fun `capraz turde genislik orani 0_35 ile 2_85 arasinda olmali`() {
        // Oran 3.0 > 2.85: reddedilir.
        assertNull(
            BoundaryStitchScorer.score(
                lower(width = 100),
                upper(width = 300, type = BubbleType.FREE_TEXT),
                1000, 1000,
            ),
        )
        // Oran 2.8: kabul edilir.
        assertNotNull(
            BoundaryStitchScorer.score(
                lower(width = 100),
                upper(width = 280, type = BubbleType.FREE_TEXT),
                1000, 1000,
            ),
        )
        // Aynı tür ONNX'te oran kapısı uygulanmaz.
        assertNotNull(
            BoundaryStitchScorer.score(
                lower(width = 100),
                upper(width = 300),
                1000, 1000,
            ),
        )
        // Kurtarılmış kutuda oran kapısı uygulanır.
        assertNull(
            BoundaryStitchScorer.score(
                lower(width = 100, source = DetectionSource.MLKIT_RESCUE),
                upper(width = 300),
                1000, 1000,
            ),
        )
    }

    @Test
    fun `ardisik sayfa ve kenar temasi zorunlu`() {
        val notAdjacent = bubble(
            "upper3", 3, BubbleBox(100, 0, 300, 120), touchesTop = true,
        )
        assertNull(BoundaryStitchScorer.score(lower(), notAdjacent, 1000, 1000))

        val noTouch = bubble(
            "upperNoTouch", 2, BubbleBox(100, 0, 300, 120), touchesTop = false,
        )
        assertNull(BoundaryStitchScorer.score(lower(), noTouch, 1000, 1000))
    }

    @Test
    fun `pasife alma IoA 0_35 veya IoU 0_25 ortusen manuel olmayan kutulari alir`() {
        val parts = listOf(lower(), upper())
        val duplicate = bubble(
            "dup", 1, BubbleBox(110, 910, 290, 990),
        )
        val manualOverlap = bubble(
            "manualDup", 1, BubbleBox(110, 910, 290, 990), manual = true,
        )
        val distant = bubble("far", 1, BubbleBox(600, 100, 700, 200))
        val passive = BoundaryStitchScorer.passiveBubbleIds(
            parts,
            listOf(lower(), upper(), duplicate, manualOverlap, distant),
        )
        assertEquals(setOf("lower", "upper", "dup"), passive)
    }

    @Test
    fun `findPairs her kutuyu bir kez kullanir`() {
        val pairs = BoundaryStitchScorer.findPairs(
            bubbles = listOf(lower(), upper()),
            pageHeights = mapOf(1 to 1000, 2 to 1000),
        )
        assertEquals(1, pairs.size)
        assertEquals("lower", pairs.single().lower.id)
        assertEquals("upper", pairs.single().upper.id)
    }
}
