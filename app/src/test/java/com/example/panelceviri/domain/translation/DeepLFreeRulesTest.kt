package com.example.panelceviri.domain.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeepLFreeRulesTest {

    @Test
    fun `eski surum engel metni reddedilir`() {
        assertTrue(
            DeepLFreeRules.isBlockText(
                "You're using an older version of DeepL. Please update your browser.",
            ),
        )
        assertFalse(DeepLFreeRules.isAcceptable("You're using an older version of DeepL", "tr"))
    }

    @Test
    fun `almanca ornek ceviri turkce hedefte reddedilir`() {
        assertTrue(DeepLFreeRules.isGermanResponse("Hallo, wie geht es dir heute?"))
        assertFalse(DeepLFreeRules.isAcceptable("Hallo, wie geht es dir heute?", "tr"))
        assertTrue(DeepLFreeRules.isAcceptable("Merhaba, bugun nasilsin?", "tr"))
    }

    @Test
    fun `kaynak dil alfabeden tahmin edilir`() {
        assertEquals("ko", DeepLFreeRules.inferSourceLanguage("안녕하세요"))
        assertEquals("ja", DeepLFreeRules.inferSourceLanguage("こんにちは"))
        assertEquals("zh", DeepLFreeRules.inferSourceLanguage("你好世界"))
        assertEquals("ru", DeepLFreeRules.inferSourceLanguage("Привет"))
        assertEquals("auto", DeepLFreeRules.inferSourceLanguage("Hello world"))
    }

    @Test
    fun `hedef dil betigi istenen dili icerir`() {
        val script = DeepLFreeRules.targetLanguageScript("tr")
        assertTrue(script.contains("'tr'"))
    }
}
