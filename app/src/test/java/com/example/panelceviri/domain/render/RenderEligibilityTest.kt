package com.example.panelceviri.domain.render

import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.BubbleType
import com.example.panelceviri.domain.analysis.DetectedBubble
import com.example.panelceviri.domain.analysis.DetectionSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RenderEligibilityTest {

    private fun bubble(
        type: BubbleType = BubbleType.BUBBLE,
        manualType: BubbleType? = null,
        isIgnored: Boolean = false,
        ocrText: String? = "orijinal",
        translatedText: String? = null,
        translateOverride: String? = null,
    ) = DetectedBubble(
        id = "b1",
        chapterId = 1L,
        pagePath = "/p/1.jpg",
        pageIndex = 1,
        box = BubbleBox(0, 0, 10, 10),
        type = type,
        manualType = manualType,
        detectionSource = DetectionSource.ONNX,
        ocrText = ocrText,
        translatedText = translatedText,
        translateOverride = translateOverride,
        isIgnored = isIgnored,
    )

    @Test
    fun `sfx cevirisi kapaliyken sfx hic girmez`() {
        val sfx = bubble(type = BubbleType.SFX)
        assertFalse(RenderEligibility.isEligible(sfx, translateSfx = false, replaceSfx = false))
        assertFalse(RenderEligibility.isEligible(sfx, translateSfx = true, replaceSfx = false))
        assertFalse(RenderEligibility.isEligible(sfx, translateSfx = false, replaceSfx = true))
        assertTrue(RenderEligibility.isEligible(sfx, translateSfx = true, replaceSfx = true))
    }

    @Test
    fun `baloncuk disi yazi varsayilan kapaliyken girmez`() {
        val free = bubble(type = BubbleType.FREE_TEXT)
        assertFalse(RenderEligibility.isEligible(free, translateSfx = false, replaceSfx = false))
        assertTrue(
            RenderEligibility.isEligible(
                free, translateSfx = false, replaceSfx = false, translateFreeText = true,
            ),
        )
        // hasBubbleRegion istisnası kaldırıldı: ayar kapalıyken serbest metin işlenmez.
        assertFalse(
            RenderEligibility.isEligible(
                free.copy(hasBubbleRegion = true),
                translateSfx = false,
                replaceSfx = false,
            ),
        )
    }

    @Test
    fun `normal baloncuk ve yoksayilan davranisi`() {
        assertTrue(RenderEligibility.isEligible(bubble(), translateSfx = false, replaceSfx = false))
        assertFalse(
            RenderEligibility.isEligible(bubble(isIgnored = true), translateSfx = true, replaceSfx = true),
        )
        // Manuel olarak SFX yapılan kutu da korunur (effectiveType).
        assertFalse(
            RenderEligibility.isEligible(
                bubble(manualType = BubbleType.SFX),
                translateSfx = false,
                replaceSfx = false,
            ),
        )
    }

    @Test
    fun `gosterilecek metin onceligi duzeltme ceviri ocr`() {
        assertEquals(
            "duzeltme",
            RenderEligibility.displayText(bubble(translatedText = "ceviri", translateOverride = "duzeltme")),
        )
        assertEquals("ceviri", RenderEligibility.displayText(bubble(translatedText = "ceviri")))
        assertEquals("orijinal", RenderEligibility.displayText(bubble()))
    }
}
