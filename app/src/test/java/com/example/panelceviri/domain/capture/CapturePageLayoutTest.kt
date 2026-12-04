package com.example.panelceviri.domain.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CapturePageLayoutTest {

    @Test
    fun `page list requires at least three repeated siblings`() {
        assertFalse(CapturePageLayout.isPageList(0))
        assertFalse(CapturePageLayout.isPageList(2))
        assertTrue(CapturePageLayout.isPageList(3))
        assertTrue(CapturePageLayout.isPageList(10))
    }

    @Test
    fun `orderPages sorts by data page then dom order`() {
        val entries = listOf(
            CapturePageLayout.PageEntry(domIndex = 0, dataPage = 3),
            CapturePageLayout.PageEntry(domIndex = 1, dataPage = 1),
            CapturePageLayout.PageEntry(domIndex = 2, dataPage = 2),
        )

        val ordered = CapturePageLayout.orderPages(entries).map { it.dataPage }

        assertEquals(listOf(1, 2, 3), ordered)
    }

    @Test
    fun `orderPages keeps dom order when data page is missing`() {
        val entries = listOf(
            CapturePageLayout.PageEntry(domIndex = 2),
            CapturePageLayout.PageEntry(domIndex = 0),
            CapturePageLayout.PageEntry(domIndex = 1),
        )

        val ordered = CapturePageLayout.orderPages(entries).map { it.domIndex }

        assertEquals(listOf(0, 1, 2), ordered)
    }

    @Test
    fun `detectReadingMode flags a single data page as paged`() {
        assertEquals(CaptureReadingMode.PAGED, CapturePageLayout.detectReadingMode(1, true))
        assertEquals(CaptureReadingMode.STRIP, CapturePageLayout.detectReadingMode(5, true))
        assertEquals(CaptureReadingMode.UNKNOWN, CapturePageLayout.detectReadingMode(0, true))
        assertEquals(CaptureReadingMode.UNKNOWN, CapturePageLayout.detectReadingMode(1, false))
    }
}
