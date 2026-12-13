package com.example.panelceviri.ui.reader

import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.BubbleType
import com.example.panelceviri.domain.analysis.DetectedBubble
import com.example.panelceviri.domain.analysis.DetectionSource
import com.example.panelceviri.domain.analysis.StitchPart
import com.example.panelceviri.domain.render.RenderLayerMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ReaderStitchPartsTest {

    private fun bubble(id: String, pageIndex: Int, box: BubbleBox) = DetectedBubble(
        id = id,
        chapterId = 1L,
        pagePath = "/p$pageIndex.jpg",
        pageIndex = pageIndex,
        box = box,
        type = BubbleType.FREE_TEXT,
        detectionSource = DetectionSource.FALLBACK,
    )

    @Test
    fun `stitch parcalari kendi sayfalarindan cozulur ve kutulari korunur`() = runBlocking {
        val lowerPart = StitchPart("b2", 2, "/p2.jpg", BubbleBox(263, 1310, 581, 1403))
        val upperPart = StitchPart("b3", 3, "/p3.jpg", BubbleBox(266, 0, 586, 54))
        val currentPage = listOf(bubble("b2", 2, BubbleBox(263, 1310, 581, 1394)))
        val byId = mapOf("b3" to bubble("b3", 3, BubbleBox(266, 16, 586, 54)))
        val resolved = resolveReaderStitchParts(listOf(lowerPart, upperPart), currentPage) { byId[it] }

        assertNotNull(resolved)
        assertEquals(listOf("b2", "b3"), resolved!!.map { it.id })
        assertEquals(listOf("/p2.jpg", "/p3.jpg"), resolved.map { it.pagePath })
        assertEquals(1403, resolved[0].box.bottom)
        assertEquals(0, resolved[1].box.top)
    }

    @Test
    fun `parca bulunamazsa cozme null doner`() = runBlocking {
        val parts = listOf(StitchPart("yok", 2, "/p2.jpg", BubbleBox(0, 0, 10, 10)))
        assertNull(resolveReaderStitchParts(parts, emptyList()) { null })
    }

    @Test
    fun `otomatik katman cevrilmis icerikte RENDERED elle secim korunur`() {
        assertEquals(
            RenderLayerMode.RENDERED,
            autoRenderLayerMode(hasTranslatedContent = true, current = RenderLayerMode.ORIGINAL),
        )
        assertEquals(
            RenderLayerMode.ORIGINAL,
            autoRenderLayerMode(hasTranslatedContent = false, current = RenderLayerMode.ORIGINAL),
        )
        assertEquals(
            RenderLayerMode.CLEANED,
            autoRenderLayerMode(hasTranslatedContent = true, current = RenderLayerMode.CLEANED),
        )
        assertEquals(
            RenderLayerMode.RENDERED,
            autoRenderLayerMode(hasTranslatedContent = true, current = RenderLayerMode.RENDERED),
        )
    }
}
