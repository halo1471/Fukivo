package com.example.panelceviri.ml.ocr.paddle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Paddle ön işleme: 32'nin katı det boyutu, rec yüksekliği 48, BGR CHW normalize. */
class PaddlePreprocessTest {

    @Test
    fun `det kucuk kenari 960 a olcekler ve 32 nin kati`() {
        val size = PaddlePreprocess.detResize(480, 720)
        assertEquals(0, size.width % PaddlePreprocess.SIZE_MULTIPLE)
        assertEquals(0, size.height % PaddlePreprocess.SIZE_MULTIPLE)
        assertTrue(size.width >= PaddlePreprocess.DET_MIN_SIDE)
        assertEquals(1440, size.height)
        assertEquals(960, size.width)
        assertEquals(2f, size.scaleX, 0.0001f)
        assertEquals(2f, size.scaleY, 0.0001f)
    }

    @Test
    fun `det uzun kenar siniri asmaz`() {
        val size = PaddlePreprocess.detResize(1000, 20_000, maxSide = 4000)
        assertTrue(size.height <= 4000)
        assertTrue(size.width <= 4000)
        assertEquals(0, size.height % PaddlePreprocess.SIZE_MULTIPLE)
    }

    @Test
    fun `rec yuksekligi 48 genislik orana gore`() {
        val size = PaddlePreprocess.recResize(400, 100)
        assertEquals(48, size.height)
        assertEquals(320, size.width) // 400*0.48=192 -> min 320

        val wide = PaddlePreprocess.recResize(40_000, 100)
        assertEquals(48, wide.height)
        assertEquals(PaddlePreprocess.REC_MAX_WIDTH, wide.width)
    }

    @Test
    fun `bgr chw normalizasyon`() {
        // ARGB: R=255, G=0, B=0
        val pixels = intArrayOf((0xFF shl 24) or (255 shl 16))
        val out = PaddlePreprocess.toChwBgr(
            pixels = pixels,
            width = 1,
            height = 1,
            mean = floatArrayOf(0f, 0f, 0f),
            std = floatArrayOf(1f, 1f, 1f),
        )
        assertEquals(3, out.size)
        assertEquals(0f, out[0], 0.0001f) // B
        assertEquals(0f, out[1], 0.0001f) // G
        assertEquals(1f, out[2], 0.0001f) // R
    }

    @Test
    fun `normalizasyon mean std uygular`() {
        val pixels = intArrayOf((0xFF shl 24) or (255 shl 16) or (255 shl 8) or 255)
        val out = PaddlePreprocess.toChwBgr(
            pixels = pixels,
            width = 1,
            height = 1,
            mean = floatArrayOf(0.5f, 0.5f, 0.5f),
            std = floatArrayOf(0.5f, 0.5f, 0.5f),
        )
        out.forEach { value -> assertEquals(1f, value, 0.0001f) }
    }

    @Test
    fun `gecersiz boyut hata verir`() {
        assertTrue(runCatching { PaddlePreprocess.detResize(0, 100) }.isFailure)
        assertTrue(runCatching { PaddlePreprocess.recResize(100, 0) }.isFailure)
    }
}
