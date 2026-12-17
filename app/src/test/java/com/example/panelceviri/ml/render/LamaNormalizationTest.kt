package com.example.panelceviri.ml.render

import android.graphics.Bitmap
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * FAZ A3: LaMa 0..1f giriş/çıkış normalizasyonu. Model `image` girişini
 * 0..1f bekler ve `inpainted` çıkışı 0..1f üretir; eski 0..255 yolu
 * masked bölgede ~1.0 (siyah) üretiyordu.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LamaNormalizationTest {

    private fun solidBitmap(width: Int, height: Int, color: Int): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { it.eraseColor(color) }

    @Test
    fun `normalizedImage 0-255 pikselleri 0-1f araligina olcekler`() {
        val white = solidBitmap(2, 2, 0xFFFFFFFF.toInt())
        try {
            val out = LamaInpaintEngine.normalizedImage(white)
            assertEquals(2 * 2 * 3, out.size)
            for (channel in 0 until 3) {
                for (i in 0 until 4) assertEquals(1f, out[channel * 4 + i], 1e-4f)
            }
        } finally {
            white.recycle()
        }

        val gray = solidBitmap(1, 1, 0xFF808080.toInt())
        try {
            val out = LamaInpaintEngine.normalizedImage(gray)
            assertEquals(128 / 255f, out[0], 1e-3f)
            assertEquals(128 / 255f, out[1], 1e-3f)
            assertEquals(128 / 255f, out[2], 1e-3f)
        } finally {
            gray.recycle()
        }
    }

    @Test
    fun `outputToBitmap 0-1f ciktiyi 0-255 piksele cevirir ve kirpar`() {
        // 1x1: R=0.87 (~222), G=-0.5 (0), B=1.5 (255).
        val out = LamaInpaintEngine.outputToBitmap(floatArrayOf(0.87f, -0.5f, 1.5f), 1, 1)
        try {
            assertEquals(222, (out.getPixel(0, 0) shr 16) and 0xFF)
            assertEquals(0, (out.getPixel(0, 0) shr 8) and 0xFF)
            assertEquals(255, out.getPixel(0, 0) and 0xFF)
        } finally {
            out.recycle()
        }
    }
}
