package com.example.panelceviri.ml.ocr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CtcDecoderTest {

    private fun row(vararg values: Float): FloatArray = values

    @Test
    fun `blank atlanir ve ardisik tekrarlar tekillestirilir`() {
        val rows = listOf(
            row(1f, 0f, 0f, 0f), // blank
            row(0f, 0.9f, 0f, 0f), // A
            row(0f, 0.8f, 0f, 0f), // A (tekrar -> daralt)
            row(1f, 0f, 0f, 0f), // blank
            row(0f, 0f, 0.7f, 0f), // B
            row(1f, 0f, 0f, 0f), // blank
        )
        val decoded = CtcDecoder.decode(rows, listOf("A", "B", "C"))
        assertEquals("AB", decoded.text)
        assertEquals(2, decoded.charCount)
        assertEquals((0.9f + 0.7f) / 2f, decoded.confidence, 0.0001f)
    }

    @Test
    fun `bos girdi bos sonuc doner`() {
        val decoded = CtcDecoder.decode(emptyList(), listOf("A"))
        assertEquals("", decoded.text)
        assertEquals(0f, decoded.confidence, 0.0001f)
        assertEquals(0, decoded.charCount)
    }

    @Test
    fun `bosluk sinifi son indeksten cozulur`() {
        // C = dict + 2: index 0 blank, 1..3 dict, 4 bosluk.
        val rows = listOf(
            row(0f, 0.9f, 0f, 0f, 0f), // A
            row(0f, 0f, 0f, 0f, 0.8f), // bosluk
        )
        val decoded = CtcDecoder.decode(rows, listOf("A", "B", "C"), appendTrailingSpace = true)
        assertEquals("A ", decoded.text)
        assertEquals(2, decoded.charCount)
        assertTrue(decoded.confidence > 0.7f)
    }

    @Test
    fun `tum satirlar blank ise metin bos kalir`() {
        val rows = listOf(row(1f, 0f), row(1f, 0f))
        val decoded = CtcDecoder.decode(rows, listOf("A"))
        assertEquals("", decoded.text)
        assertEquals(0f, decoded.confidence, 0.0001f)
    }
}
