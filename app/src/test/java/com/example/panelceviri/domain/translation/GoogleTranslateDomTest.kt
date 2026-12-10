package com.example.panelceviri.domain.translation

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
    fun `cikti betigi sonuc bolgesi ve parca secicilerini kullanir`() {
        val script = GoogleTranslateDom.outputScript()
        assertTrue(script.contains("div[role=\"region\"][jsname=\"e79Xi\"]"))
        assertTrue(script.contains("span[jsname=\"W297wb\"]"))
        assertTrue(script.contains(".ryNqvb"))
        assertTrue(script.contains(".usGWQd[jsname=\"r5xl4\"]"))
        // Paragraf kirilimlari korunur.
        assertTrue(script.contains("lines.join('\\n')"))
        // Eski secici yalnizca yedek olarak denenir.
        assertTrue(script.contains("#result_box"))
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
}
