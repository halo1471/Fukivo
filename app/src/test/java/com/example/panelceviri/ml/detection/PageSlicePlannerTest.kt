package com.example.panelceviri.ml.detection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageSlicePlannerTest {

    @Test
    fun `kısa sayfa tek dilim ve gercek kenarlar isaretli`() {
        val slices = PageSlicePlanner.plan(pageWidth = 800, pageHeight = 900)
        assertEquals(1, slices.size)
        val slice = slices.single()
        assertEquals(0, slice.originY)
        assertEquals(900, slice.height)
        assertTrue(slice.touchesPageTop)
        assertTrue(slice.touchesPageBottom)
        assertFalse(slice.touchesInternalTop)
        assertFalse(slice.touchesInternalBottom)
    }

    @Test
    fun `uzun sayfa 1000 dilim 300 bindirme ve ic kenar sayfa kenarindan ayri`() {
        val slices = PageSlicePlanner.plan(pageWidth = 800, pageHeight = 3200)
        assertEquals(listOf(0, 700, 1400, 2100, 2800), slices.map { it.originY })
        assertEquals(listOf(1000, 1000, 1000, 1000, 400), slices.map { it.height })

        val first = slices[0]
        assertTrue(first.touchesPageTop)
        assertFalse(first.touchesPageBottom)
        assertFalse(first.touchesInternalTop)
        assertTrue(first.touchesInternalBottom)

        val middle = slices[1]
        assertFalse(middle.touchesPageTop)
        assertFalse(middle.touchesPageBottom)
        assertTrue(middle.touchesInternalTop)
        assertTrue(middle.touchesInternalBottom)

        val last = slices.last()
        assertFalse(last.touchesPageTop)
        assertTrue(last.touchesPageBottom)
        assertTrue(last.touchesInternalTop)
        assertFalse(last.touchesInternalBottom)
    }

    @Test
    fun `ic dikişler ve 80px pencere`() {
        val seams = PageSlicePlanner.internalSeams(pageHeight = 3200, pageWidth = 800)
        assertEquals(listOf(700, 1400, 2100, 2800), seams)
        // Dikiş 700; pencere ±80: 620 alt sınır, 780 üst sınır.
        assertTrue(PageSlicePlanner.intersectsSeamWindow(boxTop = 500, boxBottom = 620, seamY = 700))
        assertFalse(PageSlicePlanner.intersectsSeamWindow(boxTop = 100, boxBottom = 619, seamY = 700))
        assertTrue(PageSlicePlanner.intersectsSeamWindow(boxTop = 780, boxBottom = 900, seamY = 700))
        assertFalse(PageSlicePlanner.intersectsSeamWindow(boxTop = 781, boxBottom = 900, seamY = 700))
    }

    @Test
    fun `tam dilim yuksekligi tek dilim kalir`() {
        val slices = PageSlicePlanner.plan(pageWidth = 800, pageHeight = 1000)
        assertEquals(1, slices.size)
        assertTrue(slices.single().touchesPageBottom)
        assertFalse(slices.single().touchesInternalBottom)
    }
}
