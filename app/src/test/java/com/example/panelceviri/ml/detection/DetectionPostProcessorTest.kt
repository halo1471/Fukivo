package com.example.panelceviri.ml.detection

import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.BubbleType
import com.example.panelceviri.domain.analysis.DetectedBubble
import com.example.panelceviri.domain.analysis.DetectionSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DetectionPostProcessorTest {

    private fun bubble(
        id: String,
        box: BubbleBox,
        type: BubbleType = BubbleType.BUBBLE,
        source: DetectionSource = DetectionSource.ONNX,
        score: Float = 0.9f,
        text: String? = null,
        manual: Boolean = false,
    ) = DetectedBubble(
        id = id,
        chapterId = 1L,
        pagePath = "/tmp/page.jpg",
        pageIndex = 1,
        box = box,
        type = type,
        detectionSource = source,
        score = score,
        ocrText = text,
        isManual = manual,
    )

    @Test
    fun `NMS yuksek oncelikli ve skorlu kutuyu korur`() {
        val kept = bubble("kept", BubbleBox(0, 0, 100, 100), score = 0.95f)
        val suppressed = bubble("gone", BubbleBox(5, 5, 105, 105), score = 0.80f)
        val result = DetectionPostProcessor.applyNms(listOf(suppressed, kept))
        assertEquals(listOf("kept"), result.map { it.id })
    }

    @Test
    fun `ic ice eleme IoA 0_70 ve tire normalizasyonu ile calisir`() {
        // Küçük kutu büyük kutunun %80'inden fazlasını kapsar (IoA 0.80).
        val large = bubble(
            id = "large",
            box = BubbleBox(0, 0, 200, 200),
            manual = true,
            source = DetectionSource.MANUAL,
            text = "hello-world",
        )
        val nested = bubble(
            id = "nested",
            box = BubbleBox(50, 50, 150, 130),
            text = "helloworld",
        )
        assertTrue(nested.box.intersectionOverSmallerArea(large.box) >= 0.70f)
        val result = DetectionPostProcessor.eliminateNested(listOf(nested, large))
        assertEquals(listOf("large"), result.map { it.id })
    }

    @Test
    fun `oncelik MANUAL sonra ONNX BUBBLE sonra FREE_TEXT sonra MLKIT_RESCUE`() {
        val manual = bubble("m", BubbleBox(0, 0, 100, 100), source = DetectionSource.MANUAL, manual = true, text = "same")
        val onnxBubble = bubble("b", BubbleBox(10, 10, 90, 90), text = "same")
        val free = bubble(
            "f", BubbleBox(20, 20, 80, 80),
            type = BubbleType.FREE_TEXT, text = "same",
        )
        val rescue = bubble(
            "r", BubbleBox(30, 30, 70, 70),
            type = BubbleType.FREE_TEXT, source = DetectionSource.MLKIT_RESCUE, text = "same",
        )
        val result = DetectionPostProcessor.eliminateNested(listOf(rescue, free, onnxBubble, manual))
        assertEquals(listOf("m"), result.map { it.id })

        val withoutManual = DetectionPostProcessor.eliminateNested(listOf(rescue, free, onnxBubble))
        assertEquals(listOf("b"), withoutManual.map { it.id })
    }

    @Test
    fun `bos metinli buyuk kutu metinli kurtarma kutusunu ezmez`() {
        // ONNX başlık kutusu (OCR boş) ile içindeki metinli kurtarma kutusu:
        // kurtarma, boş koruyucu yüzünden elenmemeli.
        val giant = bubble(
            id = "giant",
            box = BubbleBox(0, 0, 400, 300),
            score = 0.8f,
            text = null,
        )
        val rescue = bubble(
            id = "rescue",
            box = BubbleBox(100, 180, 300, 260),
            source = DetectionSource.MLKIT_RESCUE,
            score = 0.25f,
            text = "I'M HER NEW SISTER-IN-LAW",
        )
        val result = DetectionPostProcessor.eliminateNested(listOf(rescue, giant), 800, 1000)
        assertEquals(listOf("giant", "rescue"), result.map { it.id }.sorted())
    }

    @Test
    fun `sinif0 icindeki sinif1 kutulari korunur dis kutu atilir`() {
        val outer = bubble("outer", BubbleBox(0, 0, 300, 300))
        val first = bubble("first", BubbleBox(30, 30, 120, 100))
        val second = bubble("second", BubbleBox(140, 30, 240, 110))

        val result = DetectionPostProcessor.preferTextBubbleRegions(
            listOf(outer to 0, first to 1, second to 1),
        ) { it }

        assertEquals(listOf("first", "second"), result.map { it.first.id })
        assertTrue("sinif1 kutulari baloncuk bolgesi tasir", result.all { it.first.hasBubbleRegion })
    }

    @Test
    fun `sinif1 yoksa sinif0 kutusu korunur`() {
        val outer = bubble("outer", BubbleBox(0, 0, 300, 300))
        val other = bubble("other", BubbleBox(400, 400, 500, 500))

        val result = DetectionPostProcessor.preferTextBubbleRegions(
            listOf(outer to 0, other to 0),
        ) { it }

        assertEquals(listOf("outer", "other"), result.map { it.first.id })
    }

    @Test
    fun `sinif0 disinda kalan sinif1 kutusu korunur`() {
        val outer = bubble("outer", BubbleBox(0, 0, 100, 100))
        val outside = bubble("outside", BubbleBox(200, 200, 260, 260))

        val result = DetectionPostProcessor.preferTextBubbleRegions(
            listOf(outer to 0, outside to 1),
        ) { it }

        assertEquals(listOf("outer", "outside"), result.map { it.first.id })
    }

    @Test
    fun `elenen dis baloncuk icindeki kurtarma kutusu baloncuga terfi eder`() {
        val rescue = bubble(
            "rescue",
            BubbleBox(60, 60, 140, 130),
            type = BubbleType.FREE_TEXT,
            source = DetectionSource.MLKIT_RESCUE,
        )
        val survivor = bubble("text", BubbleBox(0, 0, 200, 200), source = DetectionSource.ONNX_TEXT)
        val eliminatedOuter = BubbleBox(10, 10, 190, 190)

        val promoted = DetectionPostProcessor.rescueAfterPreference(
            rescue = rescue,
            survivors = listOf(survivor),
            eliminatedOuterBoxes = listOf(eliminatedOuter),
        )

        assertEquals(BubbleType.BUBBLE, promoted?.type)
        assertEquals(true, promoted?.hasBubbleRegion)

        // Dis baloncuk elenmediyse ve kutu fazlaliksa kurtarma elenir.
        val dropped = DetectionPostProcessor.rescueAfterPreference(
            rescue = rescue,
            survivors = listOf(survivor),
            eliminatedOuterBoxes = emptyList(),
        )
        assertEquals(null, dropped)

        // Ne elenmis dis baloncuk ne fazlalik: kutu oldugu gibi kalir.
        val kept = DetectionPostProcessor.rescueAfterPreference(
            rescue = bubble(
                "rescue2",
                BubbleBox(500, 500, 560, 550),
                type = BubbleType.FREE_TEXT,
                source = DetectionSource.MLKIT_RESCUE,
            ),
            survivors = listOf(survivor),
            eliminatedOuterBoxes = emptyList(),
        )
        assertEquals("rescue2", kept?.id)
        assertEquals(BubbleType.FREE_TEXT, kept?.type)
    }

    @Test
    fun `okuma sirasi satir toleransi icinde sol sag ve ust alt`() {
        val lower = bubble("lower", BubbleBox(300, 400, 500, 500))
        val right = bubble("right", BubbleBox(400, 110, 600, 210))
        val left = bubble("left", BubbleBox(50, 100, 250, 200))
        val result = DetectionPostProcessor.assignReadingOrder(listOf(lower, right, left))
        assertEquals(listOf("left", "right", "lower"), result.map { it.id })
        assertEquals(listOf(1, 2, 3), result.map { it.readingOrder })
    }

    @Test
    fun `rtl modunda ayni satirda sagdaki baloncuk once okunur`() {
        val right = bubble("right", BubbleBox(400, 110, 600, 210))
        val left = bubble("left", BubbleBox(50, 100, 250, 200))
        val result = DetectionPostProcessor.assignReadingOrder(
            listOf(left, right),
            rightToLeft = true,
        )
        assertEquals(listOf("right", "left"), result.map { it.id })
        assertEquals(listOf(1, 2), result.map { it.readingOrder })
    }
}
