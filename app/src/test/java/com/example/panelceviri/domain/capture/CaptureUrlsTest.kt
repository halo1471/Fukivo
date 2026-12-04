package com.example.panelceviri.domain.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureUrlsTest {

    @Test
    fun `absolutize resolves relative and root relative urls`() {
        val base = "https://example.com/chapter/12/"
        assertEquals(
            "https://example.com/chapter/12/images/01.jpg",
            CaptureUrls.absolutize(base, "images/01.jpg"),
        )
        assertEquals(
            "https://example.com/images/01.jpg",
            CaptureUrls.absolutize(base, "/images/01.jpg"),
        )
        assertEquals(
            "https://cdn.example.com/01.jpg",
            CaptureUrls.absolutize(base, "//cdn.example.com/01.jpg"),
        )
    }

    @Test
    fun `absolutize keeps data and blob urls`() {
        val data = "data:image/png;base64,AAAA"
        val blob = "blob:https://example.com/1234"
        assertEquals(data, CaptureUrls.absolutize("https://example.com", data))
        assertEquals(blob, CaptureUrls.absolutize("https://example.com", blob))
    }

    @Test
    fun `absolutize ignores blank values`() {
        assertNull(CaptureUrls.absolutize("https://example.com", null))
        assertNull(CaptureUrls.absolutize("https://example.com", "  "))
        assertNull(CaptureUrls.absolutize("https://example.com", "about:blank"))
    }

    @Test
    fun `normalizeInput adds https when scheme is missing`() {
        assertEquals("https://example.com/a", CaptureUrls.normalizeInput("example.com/a"))
        assertEquals("https://example.com/a", CaptureUrls.normalizeInput("  example.com/a "))
        assertEquals("https://cdn.example.com/a", CaptureUrls.normalizeInput("//cdn.example.com/a"))
        assertEquals("http://example.com/a", CaptureUrls.normalizeInput("http://example.com/a"))
        assertEquals("", CaptureUrls.normalizeInput("   "))
    }

    @Test
    fun `bestFromSrcset picks largest width`() {
        val srcset = "small.jpg 320w, big.jpg 1280w, medium.jpg 640w"
        assertEquals("big.jpg", CaptureUrls.bestFromSrcset(srcset))
    }

    @Test
    fun `bestFromSrcset picks largest density when widths are missing`() {
        val srcset = "one.jpg 1x, two.jpg 2x, three.jpg 1.5x"
        assertEquals("two.jpg", CaptureUrls.bestFromSrcset(srcset))
    }

    @Test
    fun `bestFromSrcset keeps single candidate`() {
        assertEquals("only.jpg", CaptureUrls.bestFromSrcset("only.jpg"))
        assertNull(CaptureUrls.bestFromSrcset(null))
        assertNull(CaptureUrls.bestFromSrcset("  "))
    }

    @Test
    fun `dedupe keeps first occurrence order`() {
        val result = CaptureUrls.dedupe(
            listOf("a.jpg", "b.jpg", "a.jpg", null, " ", "c.jpg", "b.jpg"),
        )
        assertEquals(listOf("a.jpg", "b.jpg", "c.jpg"), result)
    }

    @Test
    fun `isLargeEnough filters known small dimensions but keeps unknown`() {
        assertTrue(CaptureUrls.isLargeEnough(0, 0))
        assertTrue(CaptureUrls.isLargeEnough(800, 1200))
        assertTrue(!CaptureUrls.isLargeEnough(299, 1200))
        assertTrue(!CaptureUrls.isLargeEnough(800, 120))
    }

    @Test
    fun `passesSizeFilter prefers natural size when image is loaded`() {
        assertTrue(CaptureUrls.passesSizeFilter(800, 1200, 0, 0))
        assertTrue(!CaptureUrls.passesSizeFilter(299, 1200, 800, 1200))
        assertTrue(!CaptureUrls.passesSizeFilter(800, 120, 0, 0))
    }

    @Test
    fun `passesSizeFilter falls back to attributes for unloaded images`() {
        assertTrue(CaptureUrls.passesSizeFilter(0, 0, 800, 1200))
        assertTrue(!CaptureUrls.passesSizeFilter(0, 0, 200, 200))
        assertTrue(CaptureUrls.passesSizeFilter(0, 0, 0, 0))
    }
}
