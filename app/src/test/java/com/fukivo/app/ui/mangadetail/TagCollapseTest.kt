package com.fukivo.app.ui.mangadetail

import org.junit.Assert.assertEquals
import org.junit.Test

class TagCollapseTest {

    @Test
    fun `tags fitting into two lines are all visible`() {
        val widths = listOf(100, 100, 100, 100)

        assertEquals(listOf(0, 0, 1, 1), assignTagRows(widths, availableWidthPx = 250, spacingPx = 10))
        assertEquals(4, fitTagCountInLines(widths, availableWidthPx = 250, spacingPx = 10, maxLines = 2))
    }

    @Test
    fun `overflowing tags collapse at second line and report hidden count`() {
        val widths = listOf(100, 100, 100, 100, 100, 100)

        assertEquals(listOf(0, 0, 1, 1, 2, 2), assignTagRows(widths, availableWidthPx = 250, spacingPx = 10))
        val visible = fitTagCountInLines(widths, availableWidthPx = 250, spacingPx = 10, maxLines = 2)
        assertEquals(4, visible)
        assertEquals(2, widths.size - visible)
    }

    @Test
    fun `exact width boundary fits item without partial clipping`() {
        val exact = listOf(120, 120, 120)
        assertEquals(listOf(0, 0, 1), assignTagRows(exact, availableWidthPx = 250, spacingPx = 10))
        assertEquals(3, fitTagCountInLines(exact, availableWidthPx = 250, spacingPx = 10))

        val onePxOver = listOf(121, 121, 121)
        assertEquals(listOf(0, 1, 2), assignTagRows(onePxOver, availableWidthPx = 250, spacingPx = 10))
        assertEquals(2, fitTagCountInLines(onePxOver, availableWidthPx = 250, spacingPx = 10))
    }

    @Test
    fun `empty and zero width inputs are safe`() {
        assertEquals(emptyList<Int>(), assignTagRows(emptyList(), availableWidthPx = 250, spacingPx = 8))
        assertEquals(0, fitTagCountInLines(emptyList(), availableWidthPx = 250, spacingPx = 8))
        assertEquals(0, fitTagCountInLines(listOf(100), availableWidthPx = 0, spacingPx = 8))
    }
}
