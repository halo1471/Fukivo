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
    ) = SfxEvidence(
        text = text,
        detectionSource = source,
        bubbleRegionPresent = regionPresent,
        maxLineAngleDeg = angle,
        maxLineHeightPx = lineHeight,
        pageWidth = pageWidth,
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
    fun `dogrulanmis ONNX bolgesi SFX sayilmaz kurtarma sayilir`() {
        assertFalse(
            SfxClassifier.isSfx(
                evidence(source = DetectionSource.ONNX, regionPresent = true, angle = 40f),
            ),
        )
        assertTrue(
            SfxClassifier.isSfx(
                evidence(source = DetectionSource.MLKIT_RESCUE, regionPresent = true, angle = 40f),
            ),
        )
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
