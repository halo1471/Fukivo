package com.example.panelceviri.ml.ocr.paddle

import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.ml.detection.SimpleLineGrouper
import com.example.panelceviri.ml.detection.TextLineBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Mod 4 izolasyonu (yalnız ml/ocr/paddle): panel çizgisi bariyeri ayrı
 * baloncuklardaki satırların karışmasını engeller; halka zemin istatistiği
 * baloncuk içi satırların doğru gruplanmasını sağlar.
 */
class PaddlePanelBarriersTest {

    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()
    private val gray = 0xFF969696.toInt()

    private fun canvas(width: Int, height: Int, fill: Int): IntArray =
        IntArray(width * height) { fill }

    private fun fillRow(pixels: IntArray, width: Int, y: Int, color: Int) {
        for (x in 0 until width) pixels[y * width + x] = color
    }

    @Test
    fun `koyu panel cizgisi bariyer olarak bulunur`() {
        val w = 40
        val h = 60
        val pixels = canvas(w, h, gray)
        for (y in 28..30) fillRow(pixels, w, y, black)

        val barriers = PaddlePanelBarriers.scan(pixels, w, h)

        assertEquals(listOf(29), barriers)
    }

    @Test
    fun `koyu bolgede yanlis bariyer uretilmez`() {
        val w = 40
        val h = 60
        // Tamamı koyu (gece sahnesi): komşu satırlar da koyu, bariyer yok.
        val pixels = canvas(w, h, black)

        val barriers = PaddlePanelBarriers.scan(pixels, w, h)

        assertTrue(barriers.isEmpty())
    }

    @Test
    fun `parlak cizgi bariyer olarak bulunur`() {
        val w = 40
        val h = 60
        val pixels = canvas(w, h, gray)
        for (y in 10..11) fillRow(pixels, w, y, white)

        val barriers = PaddlePanelBarriers.scan(pixels, w, h)

        assertEquals(listOf(10), barriers)
    }

    @Test
    fun `dilimlenmis cizgi mod4 satirlari karistirmaz`() {
        // İki satır geometrik olarak birleşme aralığında; siyah çizgi arada.
        val upper = TextLineBox("OH, HER", BubbleBox.of(100, 100, 300, 122))
        val lower = TextLineBox("OLDER BROTHER", BubbleBox.of(120, 145, 320, 167))
        val lines = listOf(upper, lower)
        val barriers = listOf(133)

        val withBarrier = SimpleLineGrouper.group(lines) { a, b ->
            PaddlePanelBarriers.isBarrierBetween(barriers, a.box, b.box)
        }
        val withoutBarrier = SimpleLineGrouper.group(lines)

        assertEquals(2, withBarrier.size)
        // Kontrol: bariyersiz geometri bu satırları tek blokta birleştirir.
        assertEquals(1, withoutBarrier.size)
    }

    @Test
    fun `isBarrierBetween aralik kontrolu`() {
        val upper = BubbleBox.of(0, 0, 100, 20)
        val lower = BubbleBox.of(0, 40, 100, 60)
        assertTrue(PaddlePanelBarriers.isBarrierBetween(listOf(30), upper, lower))
        assertFalse(PaddlePanelBarriers.isBarrierBetween(listOf(10), upper, lower))
        assertFalse(PaddlePanelBarriers.isBarrierBetween(emptyList(), upper, lower))
    }

    @Test
    fun `halka zemin istatistigi acik zemini tanir`() {
        val w = 30
        val h = 30
        val pixels = canvas(w, h, white)
        val stats = PaddlePanelBarriers.ringBackground(
            pixels,
            w,
            h,
            BubbleBox.of(10, 10, 20, 20),
        )

        assertEquals(255f, stats!!.lum, 1f)
        assertTrue(stats.variance < 1f)
    }

    @Test
    fun `koyu kontur iki satira ayirir misaligned de yakalar`() {
        val w = 40
        val h = 60
        val pixels = canvas(w, h, white)
        // İki satır arasındaki boşluk bandında yatay koyu kontur çizgisi.
        for (x in 4..36) pixels[30 * w + x] = black
        val upper = BubbleBox.of(4, 10, 36, 22)
        val lower = BubbleBox.of(4, 38, 36, 50)

        assertTrue(PaddlePanelBarriers.hasDarkContourBetween(pixels, w, h, upper, lower))

        // Kontursuz boşlukta bariyer yok.
        val clean = canvas(w, h, white)
        assertFalse(PaddlePanelBarriers.hasDarkContourBetween(clean, w, h, upper, lower))
    }

    @Test
    fun `belirgin hiza kaymasi bariyer sayilir merkezli satirlar sayilmaz`() {
        // Ana diyalog (merkezli) vs sol-alt iç konuşma: sol+merkez birlikte kayık.
        val main = BubbleBox.of(100, 100, 320, 122)
        val whisper = BubbleBox.of(20, 160, 190, 182)
        assertTrue(PaddlePanelBarriers.isMisaligned(main, whisper))
        // Merkezli satırlar: sol kenar değişir ama merkez aynı kalır.
        val lineA = BubbleBox.of(120, 100, 300, 122)
        val lineB = BubbleBox.of(150, 140, 270, 162)
        assertFalse(PaddlePanelBarriers.isMisaligned(lineA, lineB))
    }
}
