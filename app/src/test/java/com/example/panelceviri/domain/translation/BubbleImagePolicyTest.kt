package com.example.panelceviri.domain.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Test

class BubbleImagePolicyTest {

    private val image = TranslationImage(
        bytes = byteArrayOf(1, 2, 3),
        width = 320,
        height = 480,
    )

    private fun settings(
        mode: TranslationMode = TranslationMode.TEXT_ONLY,
        enabled: Boolean = false,
        consent: Boolean = false,
    ) = TranslationSettings(
        mode = mode,
        imageSendingEnabled = enabled,
        imageSendingConsent = consent,
    )

    @Test
    fun `varsayilan olarak gorsel gonderilmez`() {
        val bubble = TranslationBubble(1, "selam", croppedImage = image)
        val sanitized = BubbleImagePolicy.sanitize(bubble, settings(), supportsVision = true)
        assertNull(sanitized.croppedImage)
    }

    @Test
    fun `izinli goruntu modunda kirpilmis gorsel kalir`() {
        val bubble = TranslationBubble(1, "selam", croppedImage = image)
        val sanitized = BubbleImagePolicy.sanitize(
            bubble,
            settings(TranslationMode.IMAGE_AND_TEXT, enabled = true, consent = true),
            supportsVision = true,
        )
        assertNotNull(sanitized.croppedImage)
    }

    @Test
    fun `gorsel desteklemeyen motora gorsel gitmez`() {
        val bubble = TranslationBubble(1, "selam", croppedImage = image)
        val sanitized = BubbleImagePolicy.sanitize(
            bubble,
            settings(TranslationMode.IMAGE_AND_TEXT, enabled = true, consent = true),
            supportsVision = false,
        )
        assertNull(sanitized.croppedImage)
    }

    @Test
    fun `auto fallback yalnizca dusuk guvende gorsel gonderir`() {
        val low = TranslationBubble(1, "a", ocrConfidence = 0.2f, croppedImage = image)
        val high = TranslationBubble(2, "b", ocrConfidence = 0.9f, croppedImage = image)
        val config = settings(TranslationMode.AUTO_FALLBACK, enabled = true, consent = true)
        assertNotNull(BubbleImagePolicy.sanitize(low, config, supportsVision = true).croppedImage)
        assertNull(BubbleImagePolicy.sanitize(high, config, supportsVision = true).croppedImage)
    }

    @Test
    fun `768 piksel sinirini asan gorsel gonderilmez`() {
        val large = TranslationImage(bytes = byteArrayOf(1), width = 1000, height = 700)
        val bubble = TranslationBubble(1, "a", croppedImage = large)
        val sanitized = BubbleImagePolicy.sanitize(
            bubble,
            settings(TranslationMode.IMAGE_AND_TEXT, enabled = true, consent = true),
            supportsVision = true,
        )
        assertNull(sanitized.croppedImage)
        assertEquals(768, BubbleImagePolicy.MAX_LONG_EDGE)
    }
}
