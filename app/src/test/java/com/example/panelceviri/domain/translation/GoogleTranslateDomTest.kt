package com.example.panelceviri.domain.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleTranslateDomTest {

    @Test
    fun `kaynak alan guncel jsname ve aria etiketini kapsar`() {
        assertTrue(GoogleTranslateDom.INPUT_SELECTOR.contains("textarea[jsname=\"BJE2fc\"]"))
        assertTrue(GoogleTranslateDom.INPUT_SELECTOR.contains("textarea.er8xn"))
    }

    @Test
    fun `cikti betigi etiketten bagimsiz sonuc bolgesini kullanir`() {
        val script = GoogleTranslateDom.outputScript()
        // Google bölgeyi <c-wiz> olarak render ediyor; eski div[...] seçicisi eşleşmiyordu.
        assertFalse(GoogleTranslateDom.RESULT_REGION_SELECTOR.contains("div["))
        assertTrue(GoogleTranslateDom.RESULT_REGION_SELECTOR.contains("jsname=\"e79Xi\""))
        assertFalse(script.contains("div[role=\"region\"][jsname=\"e79Xi\"]"))
        assertTrue(script.contains("[jsname=\"e79Xi\"]"))
        assertTrue(script.contains("span[jsname=\"W297wb\"]"))
        assertTrue(script.contains(".ryNqvb"))
        assertTrue(script.contains(".usGWQd[jsname=\"r5xl4\"]"))
        // Paragraf kirilimlari korunur.
        assertTrue(script.contains("lines.join('\\n')"))
        // Eski secici yalnizca yedek olarak denenir.
        assertTrue(script.contains("#result_box"))
    }

    @Test
    fun `cikti betigi bolge yoksa global kutuya duser`() {
        val script = GoogleTranslateDom.outputScript()
        // Bölge bulunamasa bile sonuç global aranır; "Nasılsın?" gibi hazır
        // çıktı 25 sn beklenmeden okunur.
        assertTrue(script.contains("readParts(document)"))
        assertTrue(
            script.contains(
                "document.querySelector('.usGWQd[jsname=\"r5xl4\"], .usGWQd')",
            ),
        )
    }

    @Test
    fun `cikti betigi ui etiketlerini engel olarak algilar`() {
        val script = GoogleTranslateDom.outputScript()
        assertTrue(script.contains("çeviri hatası"))
        assertTrue(script.contains("tekrar dene"))
        assertTrue(script.contains("unusual traffic"))
        assertTrue(script.contains("captcha"))
    }

    @Test
    fun `metin yazma betigi tirnak ve satir sonlarini kacirir`() {
        val script = GoogleTranslateDom.setTextScript("O \"dedi\"\nsonra gitti")
        assertTrue(script.contains("\\\"dedi\\\""))
        assertTrue(script.contains("\\n"))
        assertTrue(script.contains("dispatchEvent(new Event('input'"))
    }

    @Test
    fun `sanitize ui etiketlerini atar ve metni korur`() {
        val cleaned = GoogleTranslateDom.sanitize("Çeviri sonuçları\nMerhaba dünya\nTekrar dene")
        assertTrue(cleaned.contains("Merhaba dünya"))
        assertFalse(cleaned.contains("Çeviri sonuçları"))
        assertFalse(cleaned.contains("Tekrar dene"))
    }

    @Test
    fun `hazir betigi challenge metinlerini hataya cevirir`() {
        val script = GoogleTranslateDom.readyScript()
        assertTrue(script.contains("unusual traffic"))
        assertTrue(script.contains("before you continue"))
        assertTrue(script.contains("detail:'challenge'"))
    }

    @Test
    fun `kisa metin url text parametresiyle tasinir`() {
        assertTrue(GoogleTranslateDom.shouldUseTextQuery("Hello"))
        val url = GoogleTranslateDom.translatorUrl("en", "tr", "Hello")
        assertTrue(url.contains("sl=en"))
        assertTrue(url.contains("tl=tr"))
        assertTrue(url.contains("op=translate"))
        assertTrue(url.contains("&text=Hello"))
    }

    @Test
    fun `uzun metin url text parametresine eklenmez`() {
        val long = "a".repeat(GoogleTranslateDom.TEXT_QUERY_MAX_LENGTH + 10)
        assertFalse(GoogleTranslateDom.shouldUseTextQuery(long))
        val url = GoogleTranslateDom.translatorUrl("en", "tr", long)
        assertFalse(url.contains("&text="))
    }

    @Test
    fun `girdi degeri betigi kaynak alani okur`() {
        val script = GoogleTranslateDom.inputTextScript()
        assertTrue(script.contains("textarea[jsname=\"BJE2fc\"]"))
        assertTrue(script.contains("el.value"))
    }

    @Test
    fun `engel kontrolu metin kontrolunden once gelir`() {
        val script = GoogleTranslateDom.outputScript()
        val blockedAt = script.indexOf("if (blocked)")
        val textAt = script.indexOf("if (text) return")
        assertTrue(blockedAt >= 0)
        assertTrue(textAt > blockedAt)
    }

    @Test
    fun `cikti betigi ic ice span eslesmesini tekillestirir`() {
        val script = GoogleTranslateDom.outputScript()
        // Üst kapsayıcı span ile alt span birlikte eşleşirse yalnız en içteki okunur.
        assertTrue(script.contains("parts[i].contains(parts[j])"))
    }

    @Test
    fun `sanitize ardisik ayni satiri tekillestirir`() {
        assertEquals(
            "Neyse..\nBaşka satır",
            GoogleTranslateDom.sanitize("Neyse..\nNeyse..\nBaşka satır"),
        )
    }

    @Test
    fun `sanitize yalnizca ui etiketlerinden olusan metni bosaltir`() {
        assertEquals(
            "",
            GoogleTranslateDom.sanitize("Çeviri sonuçları\nTekrar dene\nKaynak metin"),
        )
        // Gerçek çeviri metni içindeki "Çeviri" kelimesi korunur.
        assertEquals("Çeviri merkezi", GoogleTranslateDom.sanitize("Çeviri merkezi"))
    }
}
