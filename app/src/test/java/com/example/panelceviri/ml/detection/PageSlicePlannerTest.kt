package com.example.panelceviri.ml.detection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageSlicePlannerTest {

    @Test
    fun `kısa sayfa tek dilim ve gercek kenarlar isaretli`() {
        val slices = PageSlicePlanner.plan(pageWidth = 800, pageHeight = 1200)
        assertEquals(1, slices.size)
        val slice = slices.single()
        assertEquals(0, slice.originY)
        assertEquals(1200, slice.height)
        assertTrue(slice.touchesPageTop)
        assertTrue(slice.touchesPageBottom)
        assertFalse(slice.touchesInternalTop)
        assertFalse(slice.touchesInternalBottom)
    }

    @Test
    fun `uzun sayfa 1500 dilim 500 bindirme ve ic kenar sayfa kenarindan ayri`() {
        val slices = PageSlicePlanner.plan(pageWidth = 800, pageHeight = 3200)
        assertEquals(listOf(0, 1000, 2000), slices.map { it.originY })
        assertEquals(listOf(1500, 1500, 1200), slices.map { it.height })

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

        val last = slices[2]
        assertFalse(last.touchesPageTop)
        assertTrue(last.touchesPageBottom)
        assertTrue(last.touchesInternalTop)
        assertFalse(last.touchesInternalBottom)
    }

    @Test
    fun `ic dikişler ve 400px pencere`() {
        val seams = PageSlicePlanner.internalSeams(pageHeight = 3200, pageWidth = 800)
        assertEquals(listOf(1000, 2000), seams)
        // Dikiş 1000; pencere üst sınırı 600, iç kısım dokunur, 599 dokunmaz.
        assertTrue(PageSlicePlanner.intersectsSeamWindow(boxTop = 500, boxBottom = 600, seamY = 1000))
        assertFalse(PageSlicePlanner.intersectsSeamWindow(boxTop = 100, boxBottom = 599, seamY = 1000))
        assertTrue(PageSlicePlanner.intersectsSeamWindow(boxTop = 1400, boxBottom = 1500, seamY = 1000))
        assertFalse(PageSlicePlanner.intersectsSeamWindow(boxTop = 1401, boxBottom = 1500, seamY = 1000))
    }

    @Test
    fun `tam 1500 yukseklik tek dilim kalir`() {
        val slices = PageSlicePlanner.plan(pageWidth = 800, pageHeight = 1500)
        assertEquals(1, slices.size)
        assertTrue(slices.single().touchesPageBottom)
        assertFalse(slices.single().touchesInternalBottom)
    }
}
