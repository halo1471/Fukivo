package com.example.panelceviri.ml.detection

import com.example.panelceviri.domain.analysis.DetectedBubble
import com.example.panelceviri.domain.analysis.DetectionSource
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SfxClassifierTest {

    private fun evidence(
        text: String? = "BAM",
        source: DetectionSource = DetectionSource.FALLBACK,
        regionPresent: Boolean = false,
        angle: Float = 0f,
        lineHeight: Int = 10,
        pageWidth: Int = 1000,
        enclosed: Boolean = false,
        interiorLum: Float? = null,
        interiorVariance: Float? = null,
    ) = SfxEvidence(
        text = text,
        detectionSource = source,
        bubbleRegionPresent = regionPresent,
        maxLineAngleDeg = angle,
        maxLineHeightPx = lineHeight,
        pageWidth = pageWidth,
        enclosedByBubble = enclosed,
        interiorLuminance = interiorLum,
        interiorVariance = interiorVariance,
    )

    @Test
    fun `aci 6 dereceden buyukse SFX`() {
        assertTrue(SfxClassifier.isSfx(evidence(angle = 7f)))
        assertFalse(SfxClassifier.isSfx(evidence(angle = 6f)))
    }

    @Test
    fun `dev punto sayfa genisliginin yuzde 4_5i ve uzeriyse SFX`() {
        assertTrue(SfxClassifier.isSfx(evidence(lineHeight = 45, pageWidth = 1000)))
        assertFalse(SfxClassifier.isSfx(evidence(lineHeight = 44, pageWidth = 1000)))
    }

    @Test
    fun `diskalifiye metin asla SFX degil`() {
        assertTrue(SfxClassifier.isDisqualifiedFromSfx("one two three"))
        assertTrue(SfxClassifier.isDisqualifiedFromSfx("bu cok uzun bir cumledir"))
        assertTrue(SfxClassifier.isDisqualifiedFromSfx("gercekten mi?"))
        assertTrue(SfxClassifier.isDisqualifiedFromSfx("dur, bekle"))
        assertFalse(SfxClassifier.isSfx(evidence(text = "one two three", angle = 40f)))
        assertFalse(SfxClassifier.isSfx(evidence(text = "bunu cok uzun bir efekt sesi yap", angle = 40f)))
    }

    @Test
    fun `dogrulanmis kapali bolge kaynaktan bagimsiz SFX sayilmaz`() {
        assertFalse(
            SfxClassifier.isSfx(
                evidence(source = DetectionSource.ONNX, regionPresent = true, angle = 40f),
            ),
        )
        assertFalse(
            SfxClassifier.isSfx(
                evidence(source = DetectionSource.MLKIT_RESCUE, regionPresent = true, angle = 40f),
            ),
        )
        assertFalse(
            SfxClassifier.isSfx(
                evidence(source = DetectionSource.FALLBACK, enclosed = true, angle = 40f),
            ),
        )
        assertFalse(
            SfxClassifier.isSfx(
                evidence(source = DetectionSource.MLKIT_RESCUE, enclosed = true, angle = 40f),
            ),
        )
    }

    @Test
    fun `genis pencerede dogrulanan kapali zemin kisa egik diyalogu SFX yapmaz`() {
        assertFalse(
            SfxClassifier.isSfx(
                evidence(text = "HER MAJESTY", angle = 20f, enclosed = true),
            ),
        )
        assertFalse(
            SfxClassifier.isSfx(
                evidence(text = "YOU!", lineHeight = 80, enclosed = true),
            ),
        )
        assertTrue(
            SfxClassifier.isSfx(
                evidence(text = "YOU!", lineHeight = 80, enclosed = false),
            ),
        )
    }

    @Test
    fun `koyu dokulu cizim uzerindeki kisa efekt yazisi SFX olur`() {
        // Bardak üstü "TAP": kapalı fincan konturu bölge kanıtı üretse de
        // interior düz açık baloncuk zemini değildir.
        assertTrue(
            SfxClassifier.isSfx(
                evidence(
                    text = "TAP",
                    regionPresent = true,
                    enclosed = true,
                    interiorLum = 72f,
                    interiorVariance = 65f,
                ),
            ),
        )
        // Düz açık baloncuk zemini korunur: kısa metin SFX olmaz.
        assertFalse(
            SfxClassifier.isSfx(
                evidence(
                    text = "TAP",
                    regionPresent = true,
                    enclosed = true,
                    interiorLum = 248f,
                    interiorVariance = 6f,
                ),
            ),
        )
    }

    @Test
    fun `wouldBeSfx bolge dogrulamasindan once metin ve tetikleri ayirir`() {
        assertFalse(SfxClassifier.wouldBeSfx("one two three", 40f, 10, 1000))
        assertFalse(SfxClassifier.wouldBeSfx("BAM", 6f, 44, 1000))
        assertTrue(SfxClassifier.wouldBeSfx("BAM", 7f, 10, 1000))
        assertTrue(SfxClassifier.wouldBeSfx("BAM", 0f, 45, 1000))
    }

    @Test
    fun `DetectedBubble tipi ile siniflandirma`() {
        val bubble = DetectedBubble(
            id = "x",
            chapterId = null,
            pagePath = "/tmp/p.jpg",
            pageIndex = 1,
            box = com.example.panelceviri.domain.analysis.BubbleBox(0, 0, 10, 10),
            type = com.example.panelceviri.domain.analysis.BubbleType.FREE_TEXT,
            detectionSource = DetectionSource.MLKIT_RESCUE,
        )
        assertTrue(bubble.effectiveType != com.example.panelceviri.domain.analysis.BubbleType.SFX)
        val classified = SfxClassifier.classify(bubble.effectiveType, evidence(angle = 10f))
        assertTrue(classified == com.example.panelceviri.domain.analysis.BubbleType.SFX)
    }
}
