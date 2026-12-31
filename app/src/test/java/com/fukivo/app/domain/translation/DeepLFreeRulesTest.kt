package com.fukivo.app.domain.translation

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
        assertFalse(DeepLFreeRules.isAcceptable("Hallo, wie geht es dir heute?", "zh-CN"))
        assertTrue(DeepLFreeRules.isAcceptable("Hallo, wie geht es dir heute?", "de"))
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
        assertTrue(script.contains("[data-testid=\"translator-target-lang\"]"))
        assertTrue(script.contains("dl-selected-lang"))
    }

    @Test
    fun `hedef dil menusu secenegi testid ve metinle aranir`() {
        val open = DeepLFreeRules.openTargetLanguagePickerScript()
        assertTrue(open.contains("[data-testid=\"translator-target-lang-btn\"]"))

        val select = DeepLFreeRules.selectTargetLanguageScript("tr")
        assertTrue(select.contains("translator-lang-option-"))
        assertTrue(select.contains("[role=\"option\"]"))
        assertTrue(select.contains("türkçe"))
    }

    @Test
    fun `cikti betigi guncel hedef alani okur`() {
        val script = DeepLFreeRules.outputScript()
        assertTrue(script.contains("[data-testid=\"translator-target-input\"]"))
        assertTrue(script.contains("[contenteditable=\"true\"]"))
        assertTrue(script.contains("innerText"))
        assertTrue(script.contains("unusual traffic"))
    }

    @Test
    fun `cevirmen adresi metni fragmenta gommez`() {
        val url = DeepLFreeRules.translatorUrl("auto", "tr")
        assertEquals("https://www.deepl.com/tr/translator#auto/tr", url)
        assertFalse(url.contains("Hello"))
        assertEquals("en-US/tr", DeepLFreeRules.translatorFragment("en-US", "tr"))
    }

    @Test
    fun `kaynakla ayni kisa metin motor seviyesinde reddedilmez`() {
        assertTrue(DeepLFreeRules.isSampleEcho("Hello, how are you?"))
        // Gercek baloncuklarda ozel isim/kisa ifade degismeden kalabilir.
        assertTrue(DeepLFreeRules.isAcceptable("Hello, how are you?", "tr"))
        assertTrue(DeepLFreeRules.isAcceptable("Hello how are you", "de"))
        assertTrue(DeepLFreeRules.isAcceptable("OK", "tr"))
        assertTrue(DeepLFreeRules.isAcceptable("Leon", "tr"))
        assertTrue(DeepLFreeRules.isAcceptable("Hello, how are you?", "en"))
        assertTrue(DeepLFreeRules.isAcceptable("Merhaba, nasılsın?", "tr"))
    }
}
