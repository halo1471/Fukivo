package com.example.panelceviri.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderFastScrubberTest {

    @Test
    fun `kesir sayfa indeksine cevrilir`() {
        assertEquals(0, scrubberPageForFraction(0f, 100))
        assertEquals(99, scrubberPageForFraction(1f, 100))
        assertEquals(50, scrubberPageForFraction(0.5f, 100))
        assertEquals(25, scrubberPageForFraction(0.25f, 100))
    }

    @Test
    fun `kesir sinirlar disinda kenetlenir`() {
        assertEquals(0, scrubberPageForFraction(-0.5f, 50))
        assertEquals(49, scrubberPageForFraction(1.5f, 50))
    }

    @Test
    fun `tek sayfa veya bos durumda sifir doner`() {
        assertEquals(0, scrubberPageForFraction(0.8f, 1))
        assertEquals(0, scrubberPageForFraction(0.8f, 0))
        assertEquals(0f, scrubberFractionForPage(0, 1))
        assertEquals(0f, scrubberFractionForPage(0, 0))
    }

    @Test
    fun `sayfa kesri indeksle tutarlidir`() {
        assertEquals(0f, scrubberFractionForPage(0, 101))
        assertEquals(1f, scrubberFractionForPage(100, 101))
        assertEquals(0.5f, scrubberFractionForPage(50, 101))
        // Gidiş dönüş: kesir -> sayfa aynı indeksi verir.
        for (page in listOf(0, 1, 17, 42, 99)) {
            val fraction = scrubberFractionForPage(page, 100)
            assertEquals(page, scrubberPageForFraction(fraction, 100))
        }
    }
}
