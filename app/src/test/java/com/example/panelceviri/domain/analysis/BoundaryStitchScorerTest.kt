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
    fun `ardisik sayfa zorunlu yukseklik biliniyorsa yuzde iki tolerans gecerli`() {
        val notAdjacent = bubble(
            "upper3", 3, BubbleBox(100, 0, 300, 120), touchesTop = true,
        )
        assertNull(BoundaryStitchScorer.score(lower(), notAdjacent, 1000, 1000))

        // Bayrak false olsa da yükseklik biliniyorsa fiziksel tolerans yeter.
        val noTouch = bubble(
            "upperNoTouch", 2, BubbleBox(100, 0, 300, 120), touchesTop = false,
        )
        assertNotNull(BoundaryStitchScorer.score(lower(), noTouch, 1000, 1000))

        // %10 boşluk toleransın dışında kalır.
        val tooFarLower = bubble(
            "farLower", 1, BubbleBox(100, 700, 300, 900), touchesBottom = true,
        )
        assertNull(BoundaryStitchScorer.score(tooFarLower, upper(), 1000, 1000))
        val tooFarUpper = bubble(
            "farUpper", 2, BubbleBox(100, 100, 300, 220), touchesTop = true,
        )
        assertNull(BoundaryStitchScorer.score(lower(), tooFarUpper, 1000, 1000))
    }

    @Test
    fun `yukseklik sifirsa eski touches bayraklari korunur`() {
        val lowerNoFlag = bubble(
            "lowerNoFlag", 1, BubbleBox(100, 700, 300, 900), touchesBottom = false,
        )
        val upperNoFlag = bubble(
            "upperNoFlag", 2, BubbleBox(100, 100, 300, 220), touchesTop = false,
        )
        assertNull(BoundaryStitchScorer.score(lowerNoFlag, upperNoFlag, 0, 0))

        val lowerFlag = bubble(
            "lowerFlag", 1, BubbleBox(100, 700, 300, 900), touchesBottom = true,
        )
        val upperFlag = bubble(
            "upperFlag", 2, BubbleBox(100, 100, 300, 220), touchesTop = true,
        )
        assertNotNull(BoundaryStitchScorer.score(lowerFlag, upperFlag, 0, 0))
    }

    @Test
    fun `gercek dort sinir cifti yuzde iki toleransla bulunur`() {
        fun boundary(id: String, page: Int, box: BubbleBox) = bubble(
            id, page, box, type = BubbleType.FREE_TEXT, source = DetectionSource.FALLBACK,
        )
        val bubbles = listOf(
            boundary("p2lower", 2, BubbleBox(263, 1310, 581, 1394)),
            boundary("p3upper", 3, BubbleBox(266, 0, 586, 54)),
            boundary("p5lower", 5, BubbleBox(272, 1315, 523, 1407)),
            boundary("p6upper", 6, BubbleBox(294, 7, 516, 29)),
            boundary("p13lower", 13, BubbleBox(191, 1063, 568, 1223)),
            boundary("p14upper", 14, BubbleBox(237, 16, 530, 35)),
            boundary("p33lower", 33, BubbleBox(156, 1361, 489, 1435)),
            boundary("p34upper", 34, BubbleBox(143, 0, 492, 98)),
        )
        val pairs = BoundaryStitchScorer.findPairs(
            bubbles = bubbles,
            pageHeights = mapOf(
                2 to 1403, 3 to 1403,
                5 to 1411, 6 to 1411,
                13 to 1223, 14 to 1223,
                33 to 1441, 34 to 1441,
            ),
        )
        assertEquals(4, pairs.size)
        assertEquals(
            setOf("p2lower", "p5lower", "p13lower", "p33lower"),
            pairs.map { it.lower.id }.toSet(),
        )
        assertEquals(
            setOf("p3upper", "p6upper", "p14upper", "p34upper"),
            pairs.map { it.upper.id }.toSet(),
        )
    }

    @Test
    fun `ONNX_TEXT siki kutu sayfa kenarindan uzak olsa da birlestirilir`() {
        val lowerTight = bubble(
            "lowerTight", 1, BubbleBox(100, 900, 300, 960),
            source = DetectionSource.ONNX_TEXT,
        )
        val upperTight = bubble(
            "upperTight", 2, BubbleBox(100, 40, 300, 120),
            source = DetectionSource.ONNX_TEXT,
        )
        assertNotNull(BoundaryStitchScorer.score(lowerTight, upperTight, 1000, 1000))

        // ONNX sınıf-0 (sıkı) kutu da 65 px toleransıyla eşleşir; tolerans dışı kalır.
        val lowerNormal = lowerTight.copy(detectionSource = DetectionSource.ONNX)
        val upperNormal = upperTight.copy(detectionSource = DetectionSource.ONNX)
        assertNotNull(BoundaryStitchScorer.score(lowerNormal, upperNormal, 1000, 1000))

        // %5 = 50 px, 65 px tabanı kazanır; 66 px aşım iki kaynakta da reddedilir.
        val lowerBeyond = bubble(
            "lowerBeyond", 1, BubbleBox(100, 900, 300, 934),
            source = DetectionSource.ONNX_TEXT,
        )
        val upperBeyond = bubble(
            "upperBeyond", 2, BubbleBox(100, 67, 300, 120),
            source = DetectionSource.ONNX_TEXT,
        )
        assertNull(BoundaryStitchScorer.score(lowerBeyond, upperBeyond, 1000, 1000))
    }

    @Test
    fun `ONNX sinif-0 kutulari 65px toleransla eslesir`() {
        val lowerOnnx = bubble("lowerOnnx", 1, BubbleBox(100, 900, 300, 960), source = DetectionSource.ONNX)
        val upperOnnx = bubble("upperOnnx", 2, BubbleBox(100, 40, 300, 120), source = DetectionSource.ONNX)
        assertNotNull(BoundaryStitchScorer.score(lowerOnnx, upperOnnx, 1000, 1000))
    }

    @Test
    fun `parca kutulari kenarlara uzatilır`() {
        val lowerFar = bubble("l", 1, BubbleBox(100, 900, 300, 995))
        val upperFar = bubble("u", 2, BubbleBox(110, 16, 310, 40))
        val (lowerBox, upperBox) = BoundaryStitchScorer.extendedPartBoxes(
            lowerFar, upperFar, 1000, 1000,
        )
        assertEquals(1000, lowerBox.bottom)
        assertEquals(0, upperBox.top)
        assertEquals(900, lowerBox.top)
        assertEquals(40, upperBox.bottom)

        val (unchangedLower, unchangedUpper) = BoundaryStitchScorer.extendedPartBoxes(
            lowerFar, upperFar, 0, 0,
        )
        assertEquals(995, unchangedLower.bottom)
        assertEquals(16, unchangedUpper.top)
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
