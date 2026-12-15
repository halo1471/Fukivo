package com.example.panelceviri.ml.detection

import android.graphics.Color
import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.DetectionPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Tur 1 kalan zemin kapısı: hasFlatLightInterior crop-local koordinatlarla
 * hesaplanır. Düz açık baloncuk zemini yükseltilir; siyah kartvizit ve neon
 * tabela asla yükseltilmez. Saf istatistik ([MlKitBlockDetector.dominantInside])
 * üzerinden numerik doğrulama yapılır.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FlatLightInteriorTest {

    private fun canvas(width: Int, height: Int, argb: Int): IntArray =
        IntArray(width * height) { argb }

    private fun fillRect(
        pixels: IntArray,
        width: Int,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        argb: Int,
    ) {
        for (y in top..bottom) for (x in left..right) pixels[y * width + x] = argb
    }

    private fun statsOf(pixels: IntArray, width: Int, height: Int): Triple<Float, Float, Float> {
        val stats = MlKitBlockDetector.dominantInside(
            pixels,
            width,
            height,
            BubbleBox.of(0, 0, width, height),
        )!!
        return Triple(stats.lum, stats.variance, stats.saturation)
    }

    @Test
    fun `duz acik baloncuk zemini yukselme kosulunu saglar`() {
        val w = 60
        val h = 40
        val pixels = canvas(w, h, Color.WHITE)
        fillRect(pixels, w, 10, 15, 25, 25, Color.BLACK) // glifler
        val stats = statsOf(pixels, w, h)
        assertTrue(stats.first >= 165f)
        assertTrue(stats.second < 55f)
        assertTrue(stats.third < 0.25f)
        // Kutu crop-local (0,0,w,h) ile ayni karar gercek kosulla ayni olmali.
        assertTrue(
            stats.first >= 165f && stats.second < 55f && stats.third < 0.25f,
        )
    }

    @Test
    fun `siyah kartvizit zemini yukselme kosulunu saglamaz`() {
        val w = 60
        val h = 40
        val pixels = canvas(w, h, 0xFF141414.toInt())
        fillRect(pixels, w, 10, 15, 25, 25, Color.WHITE)
        val stats = statsOf(pixels, w, h)
        assertFalse(stats.first >= 165f)
    }

    @Test
    fun `neon tabela zemini yukselme kosulunu saglamaz`() {
        val w = 60
        val h = 40
        // Neon pembe zemin: doygunluk yuksek.
        val pixels = canvas(w, h, 0xFFFF2E88.toInt())
        val stats = statsOf(pixels, w, h)
        assertTrue(stats.third >= 0.25f)
    }

    @Test
    fun `dikdortgen menu cerceve kapisi korunur`() {
        // contourRatio>0.95 ve alan kutunun 4 katindan buyukse red (saf olcut).
        assertFalse(
            ContourVerification.verifyClosedBubbleContour(
                contourArea = 60_000.0,
                centerInside = true,
                textBoxCovered = true,
                boundingBoxArea = 61_856.0,
                boxArea = 10_000.0,
            ),
        )
        // detectionPolicy isTiny: yukseltilmeyen adaylar text_free=false iken elenir.
        assertFalse(
            DetectionPolicy.isTinyImplausibleBox(
                BubbleBox.of(0, 0, 44, 20),
                hasBubbleRegion = false,
                ocrText = "MY CARD.",
            ),
        )
    }
}
