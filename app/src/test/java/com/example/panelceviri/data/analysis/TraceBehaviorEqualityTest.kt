package com.example.panelceviri.data.analysis

import com.example.panelceviri.domain.analysis.BoundaryStitchScorer
import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.BubbleType
import com.example.panelceviri.domain.analysis.DetectedBubble
import com.example.panelceviri.domain.analysis.DetectionSource
import com.example.panelceviri.domain.render.RenderEligibility
import com.example.panelceviri.ml.detection.DetectionPostProcessor
import com.example.panelceviri.ml.ocr.OcrTextCleaner
import com.example.panelceviri.ml.render.InpaintCoreParams
import com.example.panelceviri.ml.render.InpaintPixelCore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ADIM 1 davranış eşitliği: teşhis observer'ları algoritmanın dönüş değerini
 * asla değiştirmez. Kancalar saf ve salt-okumadır.
 */
class TraceBehaviorEqualityTest {

    private fun bubble(
        id: String,
        box: BubbleBox,
        type: BubbleType = BubbleType.BUBBLE,
        source: DetectionSource = DetectionSource.ONNX,
        text: String? = null,
        score: Float = 0.9f,
        pageIndex: Int = 0,
    ) = DetectedBubble(
        id = id,
        chapterId = null,
        pagePath = "/p.jpg",
        pageIndex = pageIndex,
        box = box,
        type = type,
        detectionSource = source,
        score = score,
        ocrText = text,
    )

    @Test
    fun `DetectionPostProcessor observer sonucu degistirmez`() {
        val boxes = listOf(
            bubble("a", BubbleBox(10, 10, 110, 110), text = "hello"),
            bubble("b", BubbleBox(20, 20, 100, 100), text = "hello"),
            bubble("c", BubbleBox(30, 30, 90, 90)),
            bubble("d", BubbleBox(200, 10, 300, 110), type = BubbleType.FREE_TEXT, source = DetectionSource.FALLBACK),
            bubble("e", BubbleBox(12, 12, 108, 108), text = "hello"),
        )
        val events = mutableListOf<DetectionPostProcessor.StageTrace>()
        val observer = DetectionPostProcessor.StageTraceObserver { events += it }

        assertEquals(
            DetectionPostProcessor.applyNms(boxes),
            DetectionPostProcessor.applyNms(boxes, observer = observer),
        )
        assertTrue(events.any { it.stage == "nms" && it.action == "eliminated" })

        events.clear()
        assertEquals(
            DetectionPostProcessor.eliminateNested(boxes, 800, 1000),
            DetectionPostProcessor.eliminateNested(boxes, 800, 1000, observer),
        )
        assertTrue(events.any { it.stage == "nested" && it.action == "eliminated" })

        events.clear()
        assertEquals(
            DetectionPostProcessor.postProcess(boxes, 800, 1000),
            DetectionPostProcessor.postProcess(boxes, 800, 1000, observer),
        )
        assertTrue(events.any { it.stage == "reading_order" })
    }

    @Test
    fun `preferTextBubbleRegions observer sonucu degistirmez`() {
        val pairs = listOf(
            bubble("outer", BubbleBox(0, 0, 200, 200), source = DetectionSource.ONNX) to 0,
            bubble("inner1", BubbleBox(20, 20, 180, 80), source = DetectionSource.ONNX_TEXT) to 1,
            bubble("inner2", BubbleBox(20, 90, 180, 150), source = DetectionSource.ONNX_TEXT) to 1,
        )
        val events = mutableListOf<DetectionPostProcessor.StageTrace>()
        val observer = DetectionPostProcessor.StageTraceObserver { events += it }

        assertEquals(
            DetectionPostProcessor.preferTextBubbleRegions(pairs) { it },
            DetectionPostProcessor.preferTextBubbleRegions(pairs, observer) { it },
        )
        assertTrue(events.any { it.stage == "prefer_text_regions" && it.action == "eliminated" })
        assertTrue(events.any { it.stage == "prefer_text_regions" && it.action == "class1_cluster_merged" })
    }

    @Test
    fun `BoundaryStitchScorer observer skoru ve ciftleri degistirmez`() {
        val lower = bubble("lower", BubbleBox(100, 900, 300, 1000)).copy(touchesBottom = true)
        val upper = bubble("upper", BubbleBox(110, 0, 290, 90), pageIndex = 1).copy(touchesTop = true)
        val events = mutableListOf<BoundaryStitchScorer.StitchTrace>()
        val observer = BoundaryStitchScorer.StitchTraceObserver { events += it }

        assertEquals(
            BoundaryStitchScorer.score(lower, upper, 1000, 1000),
            BoundaryStitchScorer.score(lower, upper, 1000, 1000, observer),
        )
        assertTrue(events.any { it.gate == "accepted" && it.passed })

        val rejected = upper.copy(box = BubbleBox(900, 0, 950, 90))
        events.clear()
        assertEquals(
            BoundaryStitchScorer.score(lower, rejected, 1000, 1000),
            BoundaryStitchScorer.score(lower, rejected, 1000, 1000, observer),
        )
        assertTrue(events.any { it.gate == "horizontal_overlap" && !it.passed })

        val all = listOf(lower, upper, rejected)
        val heights = mapOf(0 to 1000, 1 to 1000)
        events.clear()
        assertEquals(
            BoundaryStitchScorer.findPairs(all, heights),
            BoundaryStitchScorer.findPairs(all, heights, observer),
        )
        assertTrue(events.any { it.stage == "findPairs" && it.gate == "output" })
    }

    @Test
    fun `OcrTextCleaner deterministiktir ve teşhis kancasi tasimaz`() {
        val samples = listOf("DAY", "YOU", "TS", "3oo", "Hello  world!", "", "...")
        for (sample in samples) {
            assertEquals(OcrTextCleaner.clean(sample), OcrTextCleaner.clean(sample))
        }
        assertEquals("DAY", OcrTextCleaner.clean("DAY"))
    }

    @Test
    fun `InpaintPixelCore yeni tanı alanlari maskeyi degistirmez`() {
        val width = 40
        val height = 40
        val pixels = IntArray(width * height) { index ->
            val x = index % width
            val y = index / width
            if (x in 16..24 && y in 14..26) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
        val params = InpaintCoreParams(bubbleRect = BubbleBox(5, 5, 35, 35))
        val first = InpaintPixelCore.compute(pixels, width, height, params)
        val second = InpaintPixelCore.compute(pixels, width, height, params)

        assertTrue(first.mask.contentEquals(second.mask))
        assertEquals(first.maskCount, second.maskCount)
        assertEquals(first.maskCount, first.mask.count { it })
        assertEquals(first.glyphCount, second.glyphCount)
        assertEquals(first.wallCount, second.wallCount)
        assertEquals(first.dominantBg, second.dominantBg)
        assertEquals(first.method, second.method)
        assertEquals(first.targetRect, second.targetRect)
        assertEquals(first.shape, second.shape)
        assertEquals(first.effectiveEnclosed, second.effectiveEnclosed)
        assertEquals(first.leakedIntoRect, second.leakedIntoRect)
        assertEquals(first.ignoreRectExterior, second.ignoreRectExterior)
        assertEquals(first.frameLike, second.frameLike)
        assertEquals(first.bubbleRect, second.bubbleRect)
        assertNotNull(first.wallMask)
        assertEquals(width * height, first.wallMask!!.size)
    }

    @Test
    fun `RenderEligibility ret nedeni isEligible ile tutarlidir`() {
        val cases = listOf(
            bubble("normal", BubbleBox(0, 0, 10, 10)) to (true to false),
            bubble("ignored", BubbleBox(0, 0, 10, 10)).copy(isIgnored = true) to (true to true),
            bubble("sfx", BubbleBox(0, 0, 10, 10), type = BubbleType.SFX) to (false to false),
            bubble("sfx2", BubbleBox(0, 0, 10, 10), type = BubbleType.SFX) to (true to false),
            bubble("free", BubbleBox(0, 0, 10, 10), type = BubbleType.FREE_TEXT) to (true to false),
            bubble("free2", BubbleBox(0, 0, 10, 10), type = BubbleType.FREE_TEXT) to (true to true),
        )
        for ((bubble, flags) in cases) {
            val (translateSfx, translateFreeText) = flags
            val eligible = RenderEligibility.isEligible(bubble, translateSfx, translateSfx, translateFreeText)
            val reason = RenderEligibility.ineligibilityReason(bubble, translateSfx, translateSfx, translateFreeText)
            assertEquals("${bubble.id}: $reason", eligible, reason == null)
        }
    }
}
