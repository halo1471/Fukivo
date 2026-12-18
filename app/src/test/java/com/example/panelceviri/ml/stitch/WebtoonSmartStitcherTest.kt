package com.example.panelceviri.ml.stitch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** FAZ C: SmartStitch saf planlayıcı (JVM). */
class WebtoonSmartStitcherTest {

    private fun argb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    @Test
    fun `duz bosluk satiri taninir kenar payi atlanir`() {
        val width = 100
        val row = IntArray(width) { argb(240, 240, 240) }
        assertTrue(WebtoonSmartStitcher.isFlatRow(row, width))
        // Kenar payındaki (ilk 5 px) gürültü düzlüğü bozmaz.
        for (x in 0 until 5) row[x] = argb(0, 0, 0)
        assertTrue(WebtoonSmartStitcher.isFlatRow(row, width))
    }

    @Test
    fun `siyah baloncuk cizgisi gecen satir asla duz sayilmaz`() {
        val width = 100
        val row = IntArray(width) { argb(240, 240, 240) }
        // Beyaz baloncuk içi + siyah çerçeve + dış zemin: dik geçiş.
        for (x in 30 until 70) row[x] = argb(255, 255, 255)
        for (x in 25 until 30) row[x] = argb(0, 0, 0)
        for (x in 70 until 75) row[x] = argb(0, 0, 0)
        assertFalse(WebtoonSmartStitcher.isFlatRow(row, width))
    }

    @Test
    fun `ince baloncuk cercevesi 1280 satirda bile duzlugu bozar`() {
        val width = 1280
        val row = IntArray(width) { argb(255, 255, 255) }
        // Sol ve sag siyah cerceve 3'er px (toplam 6 px = %0,47).
        for (x in 400 until 403) row[x] = argb(0, 0, 0)
        for (x in 700 until 703) row[x] = argb(0, 0, 0)
        assertFalse(WebtoonSmartStitcher.isFlatRow(row, width))
    }

    @Test
    fun `cercevesiz beyaz baloncuk gri zeminde duzlugu bozar`() {
        val width = 1280
        val row = IntArray(width) { argb(204, 204, 204) }
        for (x in 500 until 800) row[x] = argb(255, 255, 255)
        assertFalse(WebtoonSmartStitcher.isFlatRow(row, width))
    }

    @Test
    fun `hedefe en yakin guvenli kesim secilir`() {
        val flat = BooleanArray(3000)
        // Bant A: 1300..1349 (merkez 1325, hedeften 595 uzak).
        for (y in 1300 until 1350) flat[y] = true
        // Bant B: 1900..1960 (merkez 1930, hedeften 10 uzak).
        for (y in 1900 until 1961) flat[y] = true
        assertEquals(1930, WebtoonSmartStitcher.findSafeCutY(flat, 0, 3000))
    }

    @Test
    fun `kisa bosluk bandi guvenli sayilmaz`() {
        val flat = BooleanArray(3000)
        for (y in 1900 until 1920) flat[y] = true // 20 satır < 30
        assertNull(WebtoonSmartStitcher.findSafeCutY(flat, 0, 3000))
    }

    @Test
    fun `acil kesim yalniz maks yukseklik asilinca doner`() {
        assertNull(WebtoonSmartStitcher.emergencyCutY(0, 3000))
        assertEquals(3600, WebtoonSmartStitcher.emergencyCutY(0, 3600))
    }

    @Test
    fun `tek acayip kucuk sayfa seriyi elemez`() {
        val dimensions = List(20) { 800 to 2000 } + (789 to 300)
        assertTrue(WebtoonSmartStitcher.isWebtoonSeries(dimensions))
    }

    @Test
    fun `dikey seri webtoon sayilir`() {
        assertTrue(
            WebtoonSmartStitcher.isWebtoonSeries(
                listOf(800 to 2000, 800 to 2000, 800 to 2000),
            ),
        )
    }

    @Test
    fun `farkli genislikli klasik manga webtoon sayilmaz`() {
        assertFalse(
            WebtoonSmartStitcher.isWebtoonSeries(
                listOf(1280 to 2000, 960 to 1400, 1280 to 2000),
            ),
        )
    }

    @Test
    fun `yatay cift sayfa manga webtoon sayilmaz`() {
        assertFalse(
            WebtoonSmartStitcher.isWebtoonSeries(listOf(2000 to 1400, 2000 to 1400)),
        )
    }

    @Test
    fun `tek sayfa veya kisa toplam webtoon sayilmaz`() {
        assertFalse(WebtoonSmartStitcher.isWebtoonSeries(listOf(800 to 2000)))
        assertFalse(WebtoonSmartStitcher.isWebtoonSeries(listOf(800 to 900, 800 to 900)))
    }
}
