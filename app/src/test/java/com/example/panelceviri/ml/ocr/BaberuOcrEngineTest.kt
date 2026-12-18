package com.example.panelceviri.ml.ocr

import org.junit.Assert.assertEquals
import org.junit.Test

/** FAZ B1: Baberu ön işleme (DINOv2/ImageNet normalizasyonu, CHW düzeni). */
class BaberuOcrEngineTest {

    private val plane = BaberuOcrEngine.IMAGE_SIZE * BaberuOcrEngine.IMAGE_SIZE

    @Test
    fun `beyaz piksel kanal basina dogru normalize edilir`() {
        val out = BaberuOcrEngine.preprocessPixels(IntArray(plane) { 0xFFFFFFFF.toInt() })
        assertEquals(3 * plane, out.size)
        assertEquals((1f - 0.485f) / 0.229f, out[0], 1e-4f)
        assertEquals((1f - 0.456f) / 0.224f, out[plane], 1e-4f)
        assertEquals((1f - 0.406f) / 0.225f, out[2 * plane], 1e-4f)
    }

    @Test
    fun `kirmizi piksel yalniz R duzleminde yuksek deger verir`() {
        val out = BaberuOcrEngine.preprocessPixels(IntArray(plane) { 0xFFFF0000.toInt() })
        assertEquals((1f - 0.485f) / 0.229f, out[0], 1e-4f)
        assertEquals((0f - 0.456f) / 0.224f, out[plane], 1e-4f)
        assertEquals((0f - 0.406f) / 0.225f, out[2 * plane], 1e-4f)
    }

    @Test
    fun `yanlis piksel sayisi hata verir`() {
        runCatching { BaberuOcrEngine.preprocessPixels(IntArray(4)) }
            .onSuccess { error("hata beklenirdi") }
    }

    @Test
    fun `bos parca diger parcalarin sonucunu yutmez`() {
        assertEquals(
            "LIVING ORGANISMS.\nCATEGORY: MAIN",
            BaberuOcrEngine.joinChunkTexts(
                listOf("LIVING ORGANISMS.", "  ", "CATEGORY: MAIN"),
            ),
        )
        assertEquals("", BaberuOcrEngine.joinChunkTexts(listOf("", " ")))
    }
}
