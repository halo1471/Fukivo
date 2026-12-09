package com.example.panelceviri.domain.download

import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadQueueReorderTest {

    private fun item(id: Long) = DownloadQueueItem(
        id = id,
        kind = DownloadQueueKind.CAPTURE,
        status = DownloadQueueStatus.PENDING,
        queueOrder = id * 1024L,
        folderId = 1L,
        chapterName = "Bölüm $id",
        pageUrl = "https://x.test/ch/$id",
        pageTitle = "Seri",
        userAgent = "UA",
        createdAt = id,
        updatedAt = id,
    )

    private val items = listOf(item(1), item(2), item(3), item(4))

    private fun ids(list: List<DownloadQueueItem>) = list.map { it.id }

    @Test
    fun `en basa ve en sona alma`() {
        assertEquals(listOf(3L, 1L, 2L, 4L), ids(moveDownloadQueueItem(items, 3L, 0)))
        assertEquals(listOf(2L, 3L, 4L, 1L), ids(moveDownloadQueueItem(items, 1L, 3)))
    }

    @Test
    fun `yukari ve asagi tasi ayni fonksiyondan gecer`() {
        assertEquals(listOf(1L, 3L, 2L, 4L), ids(moveDownloadQueueItem(items, 2L, 2)))
        assertEquals(listOf(2L, 1L, 3L, 4L), ids(moveDownloadQueueItem(items, 2L, 0)))
    }

    @Test
    fun `hedef index araliga kisitlanir ve bilinmeyen ogede degisim olmaz`() {
        assertEquals(listOf(2L, 3L, 4L, 1L), ids(moveDownloadQueueItem(items, 1L, 99)))
        assertEquals(listOf(4L, 1L, 2L, 3L), ids(moveDownloadQueueItem(items, 4L, -5)))
        assertEquals(ids(items), ids(moveDownloadQueueItem(items, 99L, 0)))
        assertEquals(ids(items), ids(moveDownloadQueueItem(items, 2L, 1)))
    }

    @Test
    fun `hiz hesabi ve format`() {
        assertEquals(0L, downloadBytesPerSecond(0L, 1_000L))
        assertEquals(1024L, downloadBytesPerSecond(1024L * 2L, 2_000L))
        assertEquals(1_024_000L, downloadBytesPerSecond(1024L, 0L)) // süre koruması: en az 1ms
        assertEquals("—", formatDownloadSpeed(0L))
        assertEquals("500 B/s", formatDownloadSpeed(500L))
        assertEquals("1.0 KB/s", formatDownloadSpeed(1024L))
        assertEquals("1.5 MB/s", formatDownloadSpeed(1_572_864L))
    }
}
