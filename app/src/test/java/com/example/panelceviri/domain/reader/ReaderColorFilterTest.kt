package com.example.panelceviri.domain.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderColorFilterTest {

    private fun apply(values: FloatArray, r: Float, g: Float, b: Float, a: Float = 255f): FloatArray {
        val input = floatArrayOf(r, g, b, a)
        return FloatArray(4) { row ->
            var sum = 0f
            for (column in 0 until 4) sum += values[row * 5 + column] * input[column]
            sum += values[row * 5 + 4]
            sum
        }.map { it.coerceIn(0f, 255f) }.toFloatArray()
    }

    @Test
    fun `notr filtre identity matrisidir`() {
        val values = readerColorMatrixValues(ReaderSettings.DEFAULTS)
        assertEquals(20, values.size)
        val out = apply(values, 12f, 34f, 56f)
        assertEquals(12f, out[0], 0.001f)
        assertEquals(34f, out[1], 0.001f)
        assertEquals(56f, out[2], 0.001f)
        assertTrue(ReaderSettings.DEFAULTS.hasNeutralColorFilter())
        assertFalse(ReaderSettings.DEFAULTS.copy(brightness = 0.1f).hasNeutralColorFilter())
    }

    @Test
    fun `parlaklik offseti 0-255 olcegindedir`() {
        val values = readerColorMatrixValues(ReaderSettings(brightness = 0.5f))
        assertEquals(127.5f, values[0 * 5 + 4], 0.001f)
        assertEquals(127.5f, values[1 * 5 + 4], 0.001f)
        assertEquals(127.5f, values[2 * 5 + 4], 0.001f)
        assertEquals(0f, values[3 * 5 + 4], 0.001f)
        assertEquals(1f, values[0], 0.001f)

        val dark = readerColorMatrixValues(ReaderSettings(brightness = -1f))
        assertEquals(-255f, dark[4], 0.001f)
        val out = apply(dark, 100f, 200f, 255f)
        assertEquals(0f, out[0], 0.001f)
        assertEquals(0f, out[2], 0.001f)
    }

    @Test
    fun `gri tonlama luma katsayilarini kullanir`() {
        val values = readerColorMatrixValues(ReaderSettings(grayscale = true))
        assertEquals(0.2126f, values[0], 0.0001f)
        assertEquals(0.7152f, values[1], 0.0001f)
        assertEquals(0.0722f, values[2], 0.0001f)
        assertEquals(0.2126f, values[5], 0.0001f)
        val out = apply(values, 255f, 0f, 0f)
        assertEquals(54.213f, out[0], 0.01f)
        assertEquals(54.213f, out[1], 0.01f)
        assertEquals(54.213f, out[2], 0.01f)
    }

    @Test
    fun `ters cevirme scale -1 translation 255 yapar`() {
        val values = readerColorMatrixValues(ReaderSettings(invertColors = true))
        assertEquals(-1f, values[0], 0.001f)
        assertEquals(255f, values[4], 0.001f)
        val out = apply(values, 10f, 200f, 0f)
        assertEquals(245f, out[0], 0.001f)
        assertEquals(55f, out[1], 0.001f)
        assertEquals(255f, out[2], 0.001f)
    }

    @Test
    fun `RGB alfa bindirmesi blend formuluyle calisir alfa korunur`() {
        val values = readerColorMatrixValues(
            ReaderSettings(overlayRed = 1f, overlayGreen = 0f, overlayBlue = 0f, overlayAlpha = 0.25f),
        )
        assertEquals(0.75f, values[0], 0.0001f)
        assertEquals(63.75f, values[4], 0.001f)
        assertEquals(0.75f, values[5 + 1], 0.0001f)
        assertEquals(0f, values[5 + 4], 0.001f)
        val out = apply(values, 100f, 100f, 100f, a = 128f)
        assertEquals(138.75f, out[0], 0.001f)
        assertEquals(75f, out[1], 0.001f)
        assertEquals(128f, out[3], 0.001f)
    }

    @Test
    fun `birlesik filtre sirayla uygulanir`() {
        val values = readerColorMatrixValues(
            ReaderSettings(
                brightness = 0.2f,
                grayscale = true,
                invertColors = true,
                overlayRed = 1f,
                overlayAlpha = 0.5f,
            ),
        )
        val out = apply(values, 255f, 0f, 0f)
        // Luma 54.213 -> invert 200.787 -> parlaklik +51 = 251.787
        // Kirmizi: %50*255 + %50*251.787 = 253.39; diger kanallar %50*251.787 = 125.89
        assertEquals(253.39f, out[0], 0.05f)
        assertEquals(125.89f, out[1], 0.05f)
        assertEquals(125.89f, out[2], 0.05f)
    }
}
