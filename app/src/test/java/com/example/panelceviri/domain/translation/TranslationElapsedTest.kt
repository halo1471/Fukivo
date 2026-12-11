package com.example.panelceviri.domain.translation

import org.junit.Assert.assertEquals
import org.junit.Test

class TranslationElapsedTest {

    @Test
    fun `saniye alti milisaniye olarak yazilir`() {
        assertEquals("0 ms", TranslationElapsed.format(0))
        assertEquals("850 ms", TranslationElapsed.format(850))
    }

    @Test
    fun `saniye ve uzeri tek ondalikla yazilir`() {
        assertEquals("1.2 sn", TranslationElapsed.format(1_200))
        assertEquals("25.0 sn", TranslationElapsed.format(25_000))
    }

    @Test
    fun `mesajin sonundaki nokta korunur`() {
        assertEquals(
            "Deneme çevirisi başarılı (1.2 sn).",
            TranslationElapsed.append("Deneme çevirisi başarılı.", 1_200),
        )
        assertEquals(
            "Hata: motor boş yanıt döndürdü (2.0 sn).",
            TranslationElapsed.append("Hata: motor boş yanıt döndürdü.", 2_000),
        )
    }
}
