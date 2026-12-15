package com.example.panelceviri.ml.detection

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Foto 1-2 koruması: OCR kırpımı kenarına bitişik koyu panel çizgisi /
 * baloncuk konturu beyazla maskelenir; kenar çizgisi harf ("s/o") diye
 * okunmaz. İçerideki gerçek glifler korunur; koyu zeminli baloncukta
 * maskeleme hiç yapılmaz.
 */
class BubbleLeakGuardMaskTest {

    private val white = 0xFFFFFFFF.toInt()
    private val black = 0xFF000000.toInt()

    private fun canvas(width: Int, height: Int, fill: Int = white): IntArray =
        IntArray(width * height) { fill }

    private fun fillRect(
        pixels: IntArray,
        width: Int,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        color: Int,
    ) {
        for (y in top..bottom) for (x in left..right) pixels[y * width + x] = color
    }

    @Test
    fun `kenardan giren panel cizgisi maskelenir harfler korunur`() {
        val w = 20
        val h = 12
        val pixels = canvas(w, h)
        // Panel çizgisi: tüm genişlik boyunca 5. satır (kenara bağlı bileşen).
        fillRect(pixels, w, 0, 5, w - 1, 5, black)
        // Harf glifleri: çizgiden 1px boşlukla ayrık, kenara değmez.
        fillRect(pixels, w, 3, 1, 5, 3, black)
        fillRect(pixels, w, 14, 7, 16, 9, black)

        val masked = BubbleLeakGuard.maskEdgeConnectedDark(pixels, w, h)

        // Çizgi beyaza döndü.
        for (x in 0 until w) assertEquals(white, masked[5 * w + x])
        // Glifler aynen korundu.
        for (y in 1..3) for (x in 3..5) assertEquals(black, masked[y * w + x])
        for (y in 7..9) for (x in 14..16) assertEquals(black, masked[y * w + x])
        // Orijinal dizi değişmedi (kopya üzerinde çalışıldı).
        assertEquals(black, pixels[5 * w + 10])
    }

    @Test
    fun `kenar konturu maskelenir icerideki metin kalir`() {
        val w = 16
        val h = 10
        val pixels = canvas(w, h)
        // Sol kenardan giren dikey kontur duvarı.
        fillRect(pixels, w, 0, 0, 1, h - 1, black)
        // İçeride harf bloğu.
        fillRect(pixels, w, 6, 4, 9, 6, black)

        val masked = BubbleLeakGuard.maskEdgeConnectedDark(pixels, w, h)

        for (y in 0 until h) {
            assertEquals(white, masked[y * w])
            assertEquals(white, masked[y * w + 1])
        }
        for (y in 4..6) for (x in 6..9) assertEquals(black, masked[y * w + x])
    }

    @Test
    fun `koyu zeminli baloncukta maskeleme yapilmaz`() {
        val w = 12
        val h = 8
        val pixels = canvas(w, h, fill = black)
        // Beyaz harfler (içeride).
        fillRect(pixels, w, 4, 3, 7, 4, white)

        val masked = BubbleLeakGuard.maskEdgeConnectedDark(pixels, w, h)

        // Kenara bağlı koyu alan kırpımın %30'undan büyük: dokunulmaz.
        assertArrayEquals(pixels, masked)
    }

    @Test
    fun `temiz kirpim aynen kalir`() {
        val w = 10
        val h = 6
        val pixels = canvas(w, h)
        fillRect(pixels, w, 4, 2, 6, 3, black)

        val masked = BubbleLeakGuard.maskEdgeConnectedDark(pixels, w, h)

        assertArrayEquals(pixels, masked)
        assertTrue(masked.contentEquals(pixels))
    }
}
