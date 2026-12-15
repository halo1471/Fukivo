package com.example.panelceviri.ml.ocr.paddle

import com.example.panelceviri.domain.analysis.BubbleBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * DB (det) olasılık haritası post-process'i: eşik üstü bileşenler kutuya
 * çevrilir, `unclip` ile genişletilir. Döndürülen kutular sayfa piksel
 * koordinatındadır.
 */
class PaddleDbPostProcessTest {

    private fun map(
        width: Int,
        height: Int,
        blobs: List<Triple<IntRange, IntRange, Float>>,
    ): FloatArray {
        val probability = FloatArray(width * height)
        for ((xs, ys, value) in blobs) {
            for (y in ys) {
                for (x in xs) {
                    probability[y * width + x] = value
                }
            }
        }
        return probability
    }

    @Test
    fun `tek blob unclip ile genisletilir`() {
        val probability = map(20, 20, listOf(Triple(5..12, 5..10, 0.9f)))
        val boxes = PaddleDbPostProcess.process(probability, 20, 20)
        assertEquals(1, boxes.size)
        assertEquals(BubbleBox(3, 3, 15, 13), boxes[0].box)
        assertEquals(0.9f, boxes[0].score, 0.0001f)
    }

    @Test
    fun `iki ayri blob iki kutu`() {
        val probability = map(
            30, 20,
            listOf(
                Triple(2..8, 2..8, 0.9f),
                Triple(20..27, 2..8, 0.9f),
            ),
        )
        val boxes = PaddleDbPostProcess.process(probability, 30, 20)
        assertEquals(2, boxes.size)
        assertTrue(boxes[0].box.left < boxes[1].box.left)
    }

    @Test
    fun `box thresh alti blob elenir`() {
        // 0.3 > thresh(0.2) ama < boxThresh(0.45)
        val probability = map(20, 20, listOf(Triple(5..12, 5..10, 0.3f)))
        assertTrue(PaddleDbPostProcess.process(probability, 20, 20).isEmpty())
    }

    @Test
    fun `thresh alti pikseller hic aday olmaz`() {
        val probability = map(20, 20, listOf(Triple(5..12, 5..10, 0.15f)))
        assertTrue(PaddleDbPostProcess.process(probability, 20, 20).isEmpty())
    }

    @Test
    fun `min boyuttan kucuk blob elenir`() {
        val probability = map(20, 20, listOf(Triple(5..5, 5..5, 0.9f)))
        assertTrue(PaddleDbPostProcess.process(probability, 20, 20).isEmpty())
    }

    @Test
    fun `gecersiz girdi bos liste`() {
        assertTrue(PaddleDbPostProcess.process(FloatArray(0), 0, 10).isEmpty())
        assertTrue(PaddleDbPostProcess.process(FloatArray(10), 10, 10).isEmpty())
    }

    @Test
    fun `kutular okuma sirasina dizilir`() {
        val probability = map(
            40, 40,
            listOf(
                Triple(2..8, 20..26, 0.9f),
                Triple(20..28, 2..9, 0.9f),
            ),
        )
        val boxes = PaddleDbPostProcess.process(probability, 40, 40)
        assertEquals(2, boxes.size)
        assertTrue(boxes[0].box.centerY < boxes[1].box.centerY)
    }
}
