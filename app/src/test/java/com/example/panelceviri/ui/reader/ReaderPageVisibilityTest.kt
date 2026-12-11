package com.example.panelceviri.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderPageVisibilityTest {

    @Test
    fun `ekranda en cok yer kaplayan sayfa secilir`() {
        // firstVisibleItemIndex 0'da (önceki sayfanın alt ucu) kalsa bile
        // ekranda baskın olan 1 numaralı sayfa seçilmelidir.
        val spans = listOf(
            VisiblePageSpan(position = 0, offset = -800, size = 1000),
            VisiblePageSpan(position = 1, offset = 200, size = 1200),
        )
        assertEquals(
            1,
            ReaderPageVisibility.resolveMostVisiblePageIndex(spans, viewportHeight = 1000),
        )
    }

    @Test
    fun `tek sayfa ve bos liste yedek konuma duser`() {
        assertEquals(
            3,
            ReaderPageVisibility.resolveMostVisiblePageIndex(
                emptyList(),
                viewportHeight = 1000,
                fallbackPosition = 3,
            ),
        )
        assertEquals(
            2,
            ReaderPageVisibility.resolveMostVisiblePageIndex(
                listOf(VisiblePageSpan(position = 2, offset = 0, size = 500)),
                viewportHeight = 1000,
                fallbackPosition = 0,
            ),
        )
    }
}
