package com.example.panelceviri.ml.ocr

import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OcrVariantsMaxChannelTest {

    @Test
    fun `koyu kirmizi harf max kanal invert ile acilir`() {
        // Koyu kırmızı (120,20,20): max=120 -> gri 135; siyah zemin 0 -> 255.
        val letter = OcrVariants.invertedMaxChannelPixel(Color.rgb(120, 20, 20))
        assertEquals(135, Color.red(letter))
        val bg = OcrVariants.invertedMaxChannelPixel(Color.rgb(0, 0, 0))
        assertEquals(255, Color.red(bg))
    }
}
