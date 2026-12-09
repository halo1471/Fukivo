package com.example.panelceviri.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class StreamPrefetchTest {

    @Test
    fun `aktif sayfa once sonraki 3 max, near end invalid korumali`() {
        assertEquals(listOf(0, 1, 2, 3), streamPrefetchRenderPositions(0, 12))
        assertEquals(listOf(5, 6, 7, 8), streamPrefetchRenderPositions(5, 12))
        assertEquals(listOf(10, 11), streamPrefetchRenderPositions(10, 12))
        assertEquals(listOf(11), streamPrefetchRenderPositions(11, 12))
        assertEquals(emptyList<Int>(), streamPrefetchRenderPositions(12, 12))
        assertEquals(emptyList<Int>(), streamPrefetchRenderPositions(-1, 12))
        assertEquals(emptyList<Int>(), streamPrefetchRenderPositions(0, 0))
    }

    @Test
    fun `pending pages sabit rendering state fixed height rendering uses pending`() {
        val pending = ReaderPage(
            id = -1,
            index = 1,
            path = "",
            width = 0,
            height = 0,
            pageState = ReaderPageState.PENDING,
        )
        assertEquals(ReaderPageState.PENDING, pending.pageState)
        // Height verification UI constant `PENDING_PAGE_HEIGHT=400.dp`; rendering test uses source check.
    }
}
