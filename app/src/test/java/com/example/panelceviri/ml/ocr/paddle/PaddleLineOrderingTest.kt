package com.example.panelceviri.ml.ocr.paddle

import com.example.panelceviri.domain.analysis.BubbleBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Aşama 13.2 kritik kuralı: baloncuk içi tek satırlar okuma sırasıyla
 * (y artan, satırda x artan) dizilir, boşlar atılır, `\n` ile birleşir;
 * Rec batch-8 parçalanır.
 */
class PaddleLineOrderingTest {

    private fun box(left: Int, top: Int, right: Int = left + 100, bottom: Int = top + 20) =
        BubbleBox.of(left, top, right, bottom)

    @Test
    fun `okuma sirasi y artan satirda x artan`() {
        val boxes = listOf(
            box(left = 200, top = 100), // ikinci satır sağ
            box(left = 50, top = 20), // birinci satır sol
            box(left = 220, top = 22), // birinci satır sağ (aynı bant)
            box(left = 60, top = 104), // ikinci satır sol
        )
        val ordered = PaddleLineOrdering.readingOrderIndices(boxes)
        assertEquals(listOf(1, 2, 3, 0), ordered)
    }

    @Test
    fun `tek ve bos liste korunur`() {
        assertEquals(listOf(0), PaddleLineOrdering.readingOrderIndices(listOf(box(0, 0))))
        assertTrue(PaddleLineOrdering.readingOrderIndices(emptyList()).isEmpty())
        assertEquals(listOf(0, 1), PaddleLineOrdering.readingOrderIndices(listOf(box(0, 0), box(0, 50))))
    }

    @Test
    fun `metinler boslar atilarak birlesir`() {
        assertEquals("bir\niki", PaddleLineOrdering.joinTexts(listOf(" bir ", "", "  ", "iki")))
        assertEquals("", PaddleLineOrdering.joinTexts(listOf("", " ")))
    }

    @Test
    fun `rec batch 8 parcalanir`() {
        val chunks = PaddleRecBatch.chunks((0 until 20).toList())
        assertEquals(listOf(8, 8, 4), chunks.map { it.size })
        assertEquals((0 until 20).toList(), chunks.flatten())
        assertTrue(PaddleRecBatch.chunks(emptyList<Int>()).isEmpty())
    }

    @Test
    fun `batch genisligi en buyuk satir ve alt sinir`() {
        assertEquals(500, PaddleRecBatch.batchWidth(listOf(320, 500, 400)))
        assertEquals(
            PaddlePreprocess.REC_MIN_WIDTH,
            PaddleRecBatch.batchWidth(listOf(100)),
        )
        assertEquals(
            PaddlePreprocess.REC_MIN_WIDTH,
            PaddleRecBatch.batchWidth(emptyList()),
        )
    }
}
