package com.example.panelceviri.ml.ocr

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Uzun panel akıllı bölme: kesim satırı asla yazı satırının ortasına düşmez. */
class BaberuChunkSplitterTest {

    private fun rowInkWithLines(height: Int, lines: List<IntRange>): IntArray =
        IntArray(height) { y -> if (lines.any { y in it }) 500 else 0 }

    @Test
    fun `kisa kirpim bolunmez`() {
        assertEquals(emptyList<Int>(), BaberuChunkSplitter.splitRows(400, 260, IntArray(260)))
        assertEquals(listOf(0 until 260), BaberuChunkSplitter.chunkRanges(400, 260, IntArray(260)))
    }

    @Test
    fun `genis kirpim bolunmez`() {
        // Yükseklik 300 ama genişlik 1000: en-boy oranı uzun panel sayılmaz.
        assertEquals(emptyList<Int>(), BaberuChunkSplitter.splitRows(1000, 300, IntArray(300)))
    }

    @Test
    fun `uzun panelde bolme noktalari yazi satirlarinin ortasina dusmez`() {
        val height = 600
        val lines = listOf(
            30..90, 130..190, 240..300, 340..400, 450..510, 540..590,
        )
        val ink = rowInkWithLines(height, lines)
        val cuts = BaberuChunkSplitter.splitRows(400, height, ink)
        assertEquals(2, cuts.size)
        for (cut in cuts) {
            assertTrue("kesim panel içinde olmalı: $cut", cut in 0 until height)
            assertEquals("kesim boşluk satırında olmalı: $cut", 0, ink[cut])
            assertTrue("kesim yazı satırına girmemeli: $cut", lines.none { cut in it })
        }
        assertTrue("ilk kesim ideale yakın: ${cuts[0]}", abs(cuts[0] - 200) <= 96)
        assertTrue("ikinci kesim ideale yakın: ${cuts[1]}", abs(cuts[1] - 400) <= 96)

        val ranges = BaberuChunkSplitter.chunkRanges(400, height, ink)
        assertEquals(3, ranges.size)
        assertEquals(0, ranges.first().first)
        assertEquals(height - 1, ranges.last().last)
        for (i in 0 until ranges.size - 1) {
            assertTrue(
                "parçalar örtüşmeli: ${ranges[i]} vs ${ranges[i + 1]}",
                ranges[i].last >= ranges[i + 1].first,
            )
        }
    }

    @Test
    fun `orta yukseklikte iki parca`() {
        val height = 400
        val ink = rowInkWithLines(height, listOf(20..100, 150..230, 280..380))
        val ranges = BaberuChunkSplitter.chunkRanges(400, height, ink)
        assertEquals(2, ranges.size)
    }

    @Test
    fun `satir murekkep profili kenar rengine gore hesaplanir`() {
        val w = 10
        val h = 3
        val black = 0xFF000000.toInt()
        val pixels = IntArray(w * h) { 0xFFFFFFFF.toInt() }
        for (x in 2 until 8) pixels[1 * w + x] = black
        val ink = BaberuChunkSplitter.rowInk(pixels, w, h)
        assertEquals(0, ink[0])
        assertTrue("orta satır mürekkep dolu", ink[1] > 0)
        assertEquals(0, ink[2])
    }
}
