package com.example.panelceviri.data.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ImageTypeDetectorTest {

    @Test
    fun `detects jpeg magic number`() {
        val bytes = pad(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()))
        assertEquals(ImageFormat.JPEG, ImageTypeDetector.detect(bytes))
    }

    @Test
    fun `detects png signature`() {
        val bytes = pad(
            byteArrayOf(
                0x89.toByte(), 0x50, 0x4E, 0x47,
                0x0D, 0x0A, 0x1A, 0x0A,
            ),
        )
        assertEquals(ImageFormat.PNG, ImageTypeDetector.detect(bytes))
    }

    @Test
    fun `detects webp riff wrapper`() {
        val bytes = pad("RIFF".toByteArray(Charsets.US_ASCII) + byteArrayOf(0, 0, 0, 0) + "WEBP".toByteArray(Charsets.US_ASCII))
        assertEquals(ImageFormat.WEBP, ImageTypeDetector.detect(bytes))
    }

    @Test
    fun `detects avif ftyp brand`() {
        val bytes = pad(byteArrayOf(0, 0, 0, 0) + "ftyp".toByteArray(Charsets.US_ASCII) + "avif".toByteArray(Charsets.US_ASCII))
        assertEquals(ImageFormat.AVIF, ImageTypeDetector.detect(bytes))
    }

    @Test
    fun `detects gif`() {
        val bytes = pad("GIF89a".toByteArray(Charsets.US_ASCII))
        assertEquals(ImageFormat.GIF, ImageTypeDetector.detect(bytes))
    }

    @Test
    fun `rejects html content`() {
        val html = pad("<!DOCTYPE html><html><body>not an image</body></html>".toByteArray(Charsets.UTF_8))
        assertNull(ImageTypeDetector.detect(html))
    }

    @Test
    fun `rejects empty and too short data`() {
        assertNull(ImageTypeDetector.detect(ByteArray(0)))
        assertNull(ImageTypeDetector.detect(byteArrayOf(0xFF.toByte(), 0xD8.toByte())))
    }

    @Test
    fun `content type matching is separate from magic numbers`() {
        assertEquals(ImageFormat.PNG, ImageFormat.fromContentType("image/png; charset=binary"))
        assertEquals(ImageFormat.JPEG, ImageFormat.fromContentType("image/jpeg"))
        assertNull(ImageFormat.fromContentType("text/html"))
        assertNull(ImageFormat.fromContentType(null))
    }

    private fun pad(bytes: ByteArray): ByteArray =
        bytes + ByteArray(maxOf(0, 32 - bytes.size))
}
