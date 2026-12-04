package com.example.panelceviri.data.files

import org.junit.Assert.assertEquals
import org.junit.Test

class PageFileNamesTest {

    @Test
    fun `uses at least three digits and pads with zeros`() {
        assertEquals("001.jpg", PageFileNames.fileName(1, 9, "jpg"))
        assertEquals("009.jpg", PageFileNames.fileName(9, 9, "jpg"))
        assertEquals("010.jpg", PageFileNames.fileName(10, 12, "jpg"))
        assertEquals("122.png", PageFileNames.fileName(122, 122, "png"))
    }

    @Test
    fun `uses four digits when total exceeds three`() {
        assertEquals("0001.jpg", PageFileNames.fileName(1, 1000, "jpg"))
        assertEquals("1000.webp", PageFileNames.fileName(1000, 1000, "webp"))
        assertEquals(4, PageFileNames.digitsFor(1000))
        assertEquals(3, PageFileNames.digitsFor(999))
    }

    @Test
    fun `extension is preserved`() {
        assertEquals("001.avif", PageFileNames.fileName(1, 1, "avif"))
        assertEquals("001.gif", PageFileNames.fileName(1, 1, "gif"))
    }
}
