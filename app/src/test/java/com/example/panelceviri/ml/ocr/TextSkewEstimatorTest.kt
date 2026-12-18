package com.example.panelceviri.ml.ocr

import com.example.panelceviri.domain.analysis.BubbleBox
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertTrue
import org.junit.Test

class TextSkewEstimatorTest {

    private val white = 0xFFFFFFFF.toInt()
    private val ink = 0xFF101010.toInt()

    @Test
    fun `-22 derece egik metin satiri egimi tahmin edilir`() {
        val (pixels, w, h) = syntheticLines(angleDeg = -22f)
        val angle = TextSkewEstimator.estimateAngleDeg(pixels, w, h, BubbleBox(0, 0, w, h))
        assertTrue("angle=$angle beklenen |angle| 15..30", abs(angle) in 15f..30f)
    }

    @Test
    fun `yatay metin satiri duz kabul edilir`() {
        val (pixels, w, h) = syntheticLines(angleDeg = 0f)
        val angle = TextSkewEstimator.estimateAngleDeg(pixels, w, h, BubbleBox(0, 0, w, h))
        assertTrue("angle=$angle beklenen |angle| < 5", abs(angle) < 5f)
    }

    /** İki satır; her satır eğim boyunca dizilmiş küçük kelime/çubuk blokları. */
    private fun syntheticLines(angleDeg: Float): Triple<IntArray, Int, Int> {
        val w = 320
        val h = 180
        val pixels = IntArray(w * h) { white }
        val rad = Math.toRadians(angleDeg.toDouble())
        val dx = cos(rad).toFloat()
        val dy = sin(rad).toFloat()
        for (line in 0 until 2) {
            val startX = 40f
            val startY = 70f + line * 48f
            for (word in 0 until 4) {
                for (glyph in 0 until 4) {
                    val along = word * 62f + glyph * 11f
                    val cx = startX + along * dx
                    val cy = startY + along * dy
                    for (oy in -8..8) {
                        for (ox in -3..3) {
                            val px = (cx + ox).toInt()
                            val py = (cy + oy).toInt()
                            if (px in 0 until w && py in 0 until h) pixels[py * w + px] = ink
                        }
                    }
                }
            }
        }
        return Triple(pixels, w, h)
    }
}
