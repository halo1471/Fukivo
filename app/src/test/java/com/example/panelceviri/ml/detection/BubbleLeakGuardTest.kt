package com.example.panelceviri.ml.detection

import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.BubbleType
import com.example.panelceviri.domain.analysis.DetectedBubble
import com.example.panelceviri.domain.analysis.DetectionSource
import org.junit.Assert.assertEquals
import org.junit.Test

class BubbleLeakGuardTest {

    private fun bubble(id: String, box: BubbleBox, internal: Boolean) = DetectedBubble(
        id = id,
        chapterId = 1L,
        pagePath = "/tmp/p.jpg",
        pageIndex = 1,
        box = box,
        type = BubbleType.BUBBLE,
        detectionSource = DetectionSource.ONNX,
        touchesInternalEdge = internal,
    )

    @Test
    fun `yuzde 8 padding komsu sinirinda kesilir`() {
        val target = BubbleBox(100, 100, 200, 200)
        val rightNeighbor = BubbleBox(205, 90, 400, 250)
        val padded = BubbleLeakGuard.clampPaddingAgainstNeighbors(
            target = target,
            neighbors = listOf(target, rightNeighbor),
            pageWidth = 1000,
            pageHeight = 1000,
        )
        // %8 = 8px; sağa genişleme komşu sınırı 205'te kesilir.
        assertEquals(92, padded.left)
        assertEquals(92, padded.top)
        assertEquals(205, padded.right)
        assertEquals(208, padded.bottom)
    }

    @Test
    fun `padding sayfa sinirina kenetlenir`() {
        val target = BubbleBox(0, 0, 995, 995)
        val padded = BubbleLeakGuard.clampPaddingAgainstNeighbors(
            target = target,
            neighbors = listOf(target),
            pageWidth = 1000,
            pageHeight = 1000,
        )
        assertEquals(0, padded.left)
        assertEquals(0, padded.top)
        assertEquals(1000, padded.right)
        assertEquals(1000, padded.bottom)
    }

    @Test
    fun `kenar bandi sizintilari elenir`() {
        val boxes = listOf(
            bubble("leak", BubbleBox(100, 0, 500, 8), internal = true),
            bubble("real", BubbleBox(100, 0, 500, 120), internal = true),
            bubble("edge", BubbleBox(100, 0, 500, 8), internal = false),
        )
        val result = BubbleLeakGuard.filterEdgeBandLeaks(boxes, pageHeight = 2000)
        assertEquals(listOf("real", "edge"), result.map { it.id })
    }
}
