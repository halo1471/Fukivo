package com.example.panelceviri.ml.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrSecondPassSelectorTest {

    @Test
    fun `rakam gurultulu aday temiz adaya karsi cezalandirilir`() {
        val noisy = OcrResult("YoU BE 60 SURE THAT TRAITOR I5 ME!?", 0.9f)
        val clean = OcrResult("YOU BE SO SURE THAT TRAITOR IS ME!?", 0.9f)

        assertTrue(OcrSecondPassSelector.score(clean) > OcrSecondPassSelector.score(noisy))
        assertSame(clean, OcrSecondPassSelector.chooseBest(listOf(noisy, clean)))
        assertEquals(clean, OcrSecondPassSelector.chooseBest(listOf(clean, noisy)))
    }

    @Test
    fun `supheli ipucu metni ikinci gecis gerektirir`() {
        assertEquals(true, OcrTextCleaner.hasSuspiciousDigitNoise("YoU BE 60 SURE THAT TRAITOR I5 ME!?"))
        assertEquals(false, OcrTextCleaner.hasSuspiciousDigitNoise("YOU BE SO SURE THAT TRAITOR IS ME!?"))
    }

    @Test
    fun `karisik latin ve hangul tokeni cezalandirilir`() {
        val clean = OcrResult("HATTER", 0.8f)
        val mixed = OcrResult("에ATTER", 0.8f)

        assertTrue(OcrSecondPassSelector.hasMixedScriptToken(mixed.text))
        assertTrue(!OcrSecondPassSelector.hasMixedScriptToken(clean.text))
        assertTrue(OcrSecondPassSelector.score(clean) > OcrSecondPassSelector.score(mixed))
        assertSame(clean, OcrSecondPassSelector.chooseBest(listOf(mixed, clean)))
    }
}
