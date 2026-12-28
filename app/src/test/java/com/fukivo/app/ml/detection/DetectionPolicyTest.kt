package com.fukivo.app.ml.detection

import com.fukivo.app.data.analysis.DetectionSettingsStore
import com.fukivo.app.domain.analysis.BubbleBox
import com.fukivo.app.domain.analysis.BubbleType
import com.fukivo.app.domain.analysis.DetectionPolicy
import com.fukivo.app.domain.analysis.DetectionSource
import com.fukivo.app.domain.analysis.SourceLang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DetectionPolicyTest {

    @Test
    fun `cop OCR metni sembol uydurmasini yakalar kisa gercek tepkileri korur`() {
        assertTrue(DetectionPolicy.isGarbageOcrText("3]\" 二I ▲hIA-I"))
        assertFalse(DetectionPolicy.isGarbageOcrText("OK!"))
        assertFalse(DetectionPolicy.isGarbageOcrText("NO?"))
        assertFalse(DetectionPolicy.isGarbageOcrText("...M-ME??"))
        assertFalse(DetectionPolicy.isGarbageOcrText("I DIDN'T MEAN"))
        assertFalse(DetectionPolicy.isGarbageOcrText("I"))
        assertFalse(DetectionPolicy.isGarbageOcrText("A?"))
        assertFalse(DetectionPolicy.isGarbageOcrText("에ATTER"))
        assertFalse(DetectionPolicy.isGarbageOcrText(""))
        assertFalse(DetectionPolicy.isGarbageOcrText(null))
    }

    @Test
    fun `yedek dedektor zorlama anahtari varsayilan false`() {
        assertFalse(DetectionSettingsStore.DEFAULT_USE_FALLBACK)
    }

    @Test
    fun `cift esik 0_38 primary 0_20 rescue`() {
        assertEquals(DetectionPolicy.Acceptance.PRIMARY, DetectionPolicy.acceptanceForScore(0.38f))
        assertEquals(DetectionPolicy.Acceptance.PRIMARY, DetectionPolicy.acceptanceForScore(0.90f))
        assertEquals(DetectionPolicy.Acceptance.RESCUE, DetectionPolicy.acceptanceForScore(0.20f))
        assertEquals(DetectionPolicy.Acceptance.RESCUE, DetectionPolicy.acceptanceForScore(0.37f))
        assertEquals(DetectionPolicy.Acceptance.REJECT, DetectionPolicy.acceptanceForScore(0.19f))
    }

    @Test
    fun `free text dusuk skorla kabul edilir baloncuk edilmez`() {
        // SFX / serbest metin (ONNX sınıf-2): 0.26 eşiği, kenara değmese de kabul.
        assertTrue(
            DetectionPolicy.acceptsOnnxRaw(BubbleType.FREE_TEXT, 0.267f, touchesEdge = false),
        )
        assertTrue(
            DetectionPolicy.acceptsOnnxRaw(
                BubbleType.FREE_TEXT,
                DetectionPolicy.FREE_TEXT_CONFIDENCE,
                touchesEdge = false,
            ),
        )
        assertFalse(
            DetectionPolicy.acceptsOnnxRaw(BubbleType.FREE_TEXT, 0.25f, touchesEdge = false),
        )
        // Baloncuk sınıfı eski çift eşik davranışını korur.
        assertFalse(DetectionPolicy.acceptsOnnxRaw(BubbleType.BUBBLE, 0.30f, touchesEdge = false))
        assertTrue(
            DetectionPolicy.acceptsOnnxRaw(
                BubbleType.BUBBLE,
                DetectionPolicy.RESCUE_CONFIDENCE,
                touchesEdge = true,
            ),
        )
        assertFalse(
            DetectionPolicy.acceptsOnnxRaw(
                BubbleType.BUBBLE,
                DetectionPolicy.RESCUE_CONFIDENCE,
                touchesEdge = false,
            ),
        )
        assertTrue(
            DetectionPolicy.acceptsOnnxRaw(
                BubbleType.BUBBLE,
                DetectionPolicy.PRIMARY_CONFIDENCE,
                touchesEdge = false,
            ),
        )
    }

    @Test
    fun `kurtarma kapsama yuzde55 veya IoA 0_40 ise gereksiz`() {
        val candidate = BubbleBox(0, 0, 100, 100)
        // Kapsama %60
        assertTrue(
            DetectionPolicy.isRescueRedundantWithExisting(
                candidate,
                listOf(BubbleBox(0, 0, 60, 100)),
            ),
        )
        // IoA 0.45 (kapsama %45 < %55 ama IoA eşiği aşılır)
        assertTrue(
            DetectionPolicy.isRescueRedundantWithExisting(
                candidate,
                listOf(BubbleBox(55, 0, 155, 100)),
            ),
        )
        // Örtüşme %30: kurtarma gerekli
        assertFalse(
            DetectionPolicy.isRescueRedundantWithExisting(
                candidate,
                listOf(BubbleBox(70, 0, 170, 100)),
            ),
        )
    }

    @Test
    fun `latin harf orani esigi`() {
        assertEquals(0.5f, DetectionPolicy.latinLetterRatio("abc123"), 0.001f)
        assertTrue(DetectionPolicy.isRescueTextPlausible("abcd", SourceLang.LATIN))
        assertFalse(DetectionPolicy.isRescueTextPlausible("1234", SourceLang.LATIN))
        assertFalse(DetectionPolicy.isRescueTextPlausible("", SourceLang.LATIN))
        assertTrue(DetectionPolicy.isRescueTextPlausible("한글텍스트", SourceLang.KOREAN))
    }

    @Test
    fun `tek token agirlikli cop metin elenir`() {
        assertFalse(
            DetectionPolicy.isRescueTextPlausible(
                "cay cay cay cay cay cay cay cay cay cay",
                SourceLang.LATIN,
            ),
        )
        assertTrue(
            DetectionPolicy.isRescueTextPlausible(
                "bu cok normal bir cumle ve tamamen farkli kelimeler iceriyor",
                SourceLang.LATIN,
            ),
        )
    }

    @Test
    fun `yalniz noktalama tepki metni ayirt edilir`() {
        assertTrue(DetectionPolicy.isPunctuationOnly("...?!"))
        assertTrue(DetectionPolicy.isPunctuationOnly("~"))
        assertFalse(DetectionPolicy.isPunctuationOnly("Ne?"))
        assertFalse(DetectionPolicy.isPunctuationOnly(""))
        assertFalse(DetectionPolicy.isPunctuationOnly(null))
    }

    @Test
    fun `ONNX_TEXT onceligi ONNX BUBBLE ile ayni`() {
        assertEquals(
            DetectionPolicy.priorityRank(DetectionSource.ONNX, BubbleType.BUBBLE, false, null),
            DetectionPolicy.priorityRank(DetectionSource.ONNX_TEXT, BubbleType.BUBBLE, false, null),
        )
    }

    @Test
    fun `ONNX_TEXT depolamadan geri okunur`() {
        assertEquals(DetectionSource.ONNX_TEXT, DetectionSource.fromStorage("ONNX_TEXT"))
    }

    @Test
    fun `ipucu gruplama yakin paragraf blogunu tek lob sayar uzak blogu ayirir`() {
        // Aynı sütunda hizalı satırlar paragraf boşluğunda bile tek grupta kalır.
        val near = DetectionPolicy.groupHintBoxes(
            listOf(
                BubbleBox(100, 100, 300, 114),
                BubbleBox(100, 120, 320, 134),
                BubbleBox(100, 140, 320, 154),
                BubbleBox(100, 160, 320, 174),
                BubbleBox(100, 200, 320, 260),
            ),
        )
        assertEquals(1, near.size)
        assertEquals(BubbleBox(100, 100, 320, 260), near[0])

        // Yatayda hizalı ama dikeyde çok uzak blok ayrı lobdur.
        val far = DetectionPolicy.groupHintBoxes(
            listOf(
                BubbleBox(100, 100, 300, 140),
                BubbleBox(100, 160, 320, 200),
                BubbleBox(100, 500, 320, 540),
            ),
        )
        assertEquals(2, far.size)
        assertEquals(BubbleBox(100, 100, 320, 200), far[0])
        assertEquals(BubbleBox(100, 500, 320, 540), far[1])
    }

    @Test
    fun `siyah altigen baloncukta kirmizi yazi korunur`() {
        for (hasBubble in listOf(true, false)) {
            assertFalse(
                "hasBubbleRegion=$hasBubble",
                DetectionPolicy.shouldIgnoreBackgroundText(
                    hasBubbleRegion = hasBubble,
                    bgVariance = 4f,
                    bgSaturation = 0.1f,
                    boxWidth = 300,
                    boxHeight = 120,
                    bgLum = 5f,
                    fgSaturation = 0.85f,
                    pageWidthPx = 1280,
                    maxLineHeightPx = 40,
                    isBubbleClass = true,
                ),
            )
        }
    }

    @Test
    fun `dokulu neon duvar yazisi elenir`() {
        assertTrue(
            DetectionPolicy.shouldIgnoreBackgroundText(
                hasBubbleRegion = false,
                bgVariance = 90f,
                bgSaturation = 0.6f,
                boxWidth = 300,
                boxHeight = 120,
                bgLum = 60f,
                fgSaturation = 0.8f,
                pageWidthPx = 1280,
                maxLineHeightPx = 40,
                isBubbleClass = false,
            ),
        )
    }

    @Test
    fun `koyu kucuk kafe menusu elenmeye devam eder`() {
        assertTrue(
            DetectionPolicy.shouldIgnoreBackgroundText(
                hasBubbleRegion = false,
                bgVariance = 4f,
                bgSaturation = 0.1f,
                boxWidth = 300,
                boxHeight = 120,
                bgLum = 40f,
                fgSaturation = 0.1f,
                pageWidthPx = 1280,
                maxLineHeightPx = 20,
                isBubbleClass = false,
            ),
        )
    }

    @Test
    fun `yalniz alan adi olan filigran metni yakalanir normal cumle korunur`() {
        assertTrue(DetectionPolicy.isWatermarkOnlyText("Athreascans.com"))
        assertTrue(DetectionPolicy.isWatermarkOnlyText("www.example.net"))
        assertTrue(DetectionPolicy.isWatermarkOnlyText("https://scans.io/chapter-1"))
        assertTrue(DetectionPolicy.isWatermarkOnlyText("Athreascans. com"))
        assertFalse(DetectionPolicy.isWatermarkOnlyText("Hey, go to my site!"))
        assertFalse(DetectionPolicy.isWatermarkOnlyText("Visit example.com today"))
        assertFalse(DetectionPolicy.isWatermarkOnlyText("HELLO THERE"))
        assertFalse(DetectionPolicy.isWatermarkOnlyText(null))
    }

    @Test
    fun `ipucu gruplama yakin satirlari birlestirir uzak lobu ayirir`() {
        val groups = DetectionPolicy.groupHintBoxes(
            listOf(
                BubbleBox(100, 100, 300, 140),
                BubbleBox(100, 160, 320, 200),
                BubbleBox(120, 300, 340, 340),
                BubbleBox(120, 360, 300, 400),
            ),
        )
        assertEquals(2, groups.size)
        assertEquals(BubbleBox(100, 100, 320, 200), groups[0])
        assertEquals(BubbleBox(120, 300, 340, 400), groups[1])
    }
}
