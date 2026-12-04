package com.example.panelceviri.data.capture

import com.example.panelceviri.domain.capture.CaptureImageType
import com.example.panelceviri.domain.capture.CaptureReadingMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureResultParserTest {

    @Test
    fun `parse reads images with type dimensions and order`() {
        val json = """
            [
              {"url":"https://example.com/1.jpg","type":"http","width":800,"height":1200,"index":0},
              {"url":"data:image/png;base64,AAAA","type":"data","width":640,"height":960,"index":1},
              {"url":"blob:https://example.com/abc","type":"blob","width":720,"height":1080,"index":2}
            ]
        """.trimIndent()

        val images = CaptureResultParser.parse(json).images

        assertEquals(3, images.size)
        assertEquals("https://example.com/1.jpg", images[0].url)
        assertEquals(CaptureImageType.HTTP, images[0].type)
        assertEquals(800, images[0].width)
        assertEquals(1200, images[0].height)
        assertEquals(CaptureImageType.DATA, images[1].type)
        assertEquals(CaptureImageType.BLOB, images[2].type)
        assertTrue(images[2].isBlob)
    }

    @Test
    fun `parse defaults unknown type to http and fills missing index`() {
        val json = """[{"url":"https://example.com/a.jpg","width":500,"height":700}]"""

        val images = CaptureResultParser.parse(json).images

        assertEquals(1, images.size)
        assertEquals(CaptureImageType.HTTP, images[0].type)
        assertEquals(0, images[0].index)
    }

    @Test
    fun `parse skips invalid entries and duplicates`() {
        val json = """
            [
              {"url":"https://example.com/a.jpg","type":"http","width":500,"height":700,"index":0},
              {"url":"","type":"http","width":500,"height":700,"index":1},
              {"url":"https://example.com/a.jpg","type":"http","width":500,"height":700,"index":2},
              {"url":"https://example.com/b.jpg","type":"http","width":500,"height":700,"index":3}
            ]
        """.trimIndent()

        val images = CaptureResultParser.parse(json).images

        assertEquals(2, images.size)
        assertEquals("https://example.com/a.jpg", images[0].url)
        assertEquals("https://example.com/b.jpg", images[1].url)
    }

    @Test
    fun `parse reads noReferrer flag per image`() {
        val json = """
            [
              {"url":"https://example.com/a.jpg","noReferrer":true},
              {"url":"https://example.com/b.jpg"}
            ]
        """.trimIndent()

        val images = CaptureResultParser.parse(json).images

        assertTrue(images[0].noReferrer)
        assertFalse(images[1].noReferrer)
    }

    @Test
    fun `parse reads object payload with warning and reading mode`() {
        val json = """
            {
              "images":[{"url":"https://example.com/a.jpg","width":800,"height":1200}],
              "warning":"Bu site sayfalı modda",
              "readingMode":"paged"
            }
        """.trimIndent()

        val result = CaptureResultParser.parse(json)

        assertEquals(1, result.images.size)
        assertEquals("Bu site sayfalı modda", result.warning)
        assertEquals(CaptureReadingMode.PAGED, result.readingMode)
    }

    @Test
    fun `parse keeps failed placeholder with stable url and index`() {
        val json = """
            {
              "images":[
                {"url":"https://example.com/a.jpg","index":0},
                {"url":"","failed":true,"index":1},
                {"url":"https://example.com/c.jpg","index":2}
              ]
            }
        """.trimIndent()

        val images = CaptureResultParser.parse(json).images

        assertEquals(3, images.size)
        assertFalse(images[0].failed)
        assertTrue(images[1].failed)
        assertTrue(images[1].url.startsWith("placeholder://failed/"))
        assertFalse(images[1].isSelectable)
        assertEquals("https://example.com/c.jpg", images[2].url)
    }

    @Test
    fun `parse returns empty result for malformed payloads`() {
        assertTrue(CaptureResultParser.parse("").images.isEmpty())
        assertTrue(CaptureResultParser.parse("null").images.isEmpty())
        assertTrue(CaptureResultParser.parse("not json").images.isEmpty())
        assertTrue(CaptureResultParser.parse("""{"url":"https://example.com"}""").images.isEmpty())
        assertTrue(CaptureResultParser.parse("[]").images.isEmpty())
    }
}
