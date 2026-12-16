package com.example.panelceviri.domain.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslationInputPreprocessorTest {

    @Test
    fun `tireli satir kirilmalari birlestirilir`() {
        val result = TranslationInputPreprocessor.preprocess("Hello-\nworld and foo-\r\nbar")
        assertEquals("Helloworld and foobar", result)
    }

    @Test
    fun `tamami buyuk metin dogal cumle duzenine cevrilir`() {
        val result = TranslationInputPreprocessor.preprocess("HELLO WORLD. HOW ARE YOU?")
        assertEquals("Hello world. How are you?", result)
    }

    @Test
    fun `sozlukteki ozel isim korunur`() {
        val result = TranslationInputPreprocessor.preprocess(
            "DOKJA IS HERE",
            glossary = mapOf("dokja" to "Dokja"),
        )
        assertTrue(result.contains("Dokja"))
        assertFalse(result.contains("dokja is here"))
    }

    @Test
    fun `yanittaki fazla bos satirlar temizlenir`() {
        val result = TranslationInputPreprocessor.cleanupResponse("a\n\n\n\nb  \n")
        assertEquals("a b", result)
    }

    @Test
    fun `kaynak satirlari tek paragraf cumle duzenine cevrilir`() {
        val result = TranslationInputPreprocessor.preprocess(
            "BEFORE THAT, IS\nTHERE ANYTHING YOU\nWANT TO BE HONEST\nWITH ME?",
        )
        assertEquals("Before that, is there anything you want to be honest with me?", result)
    }

    @Test
    fun `yanit satir baslari ve ALL CAPS kosular duzeltilir`() {
        val lined = TranslationInputPreprocessor.cleanupResponse(
            "Bundan önce,\nBana karşı\nDürüst olmak istediğin\nBir şey var mı?",
            targetLanguage = "tr",
        )
        assertEquals("Bundan önce, bana karşı dürüst olmak istediğin bir şey var mı?", lined)

        val caps = TranslationInputPreprocessor.cleanupResponse(
            "Sana SÖYLEYECEK HİÇBİR ŞEYİM YOK, VE Shirley'nin de yok.",
            targetLanguage = "tr",
        )
        assertEquals("Sana söyleyecek hiçbir şeyim yok, ve Shirley'nin de yok.", caps)
    }

    @Test
    fun `turkce locale ile HICBIR YIL ISTANBUL donusumu`() {
        val result = TranslationInputPreprocessor.cleanupResponse(
            "İSTANBUL YIL HİÇBİR",
            targetLanguage = "tr",
        )
        assertEquals("İstanbul yıl hiçbir", result)
        assertFalse(result.contains("\u0307"))
    }

    @Test
    fun `ardisik ayni uzun cumle tekillestirilir kisa haykirma korunur`() {
        val repeated = "Bu isi gercekten cok iyi yapiyorsun ve bunu yillardir yapiyorsun. " +
            "Bu isi gercekten cok iyi yapiyorsun ve bunu yillardir yapiyorsun."
        assertEquals(
            "Bu isi gercekten cok iyi yapiyorsun ve bunu yillardir yapiyorsun.",
            TranslationInputPreprocessor.cleanupResponse(repeated, targetLanguage = "tr"),
        )
        assertEquals(
            "Hayir!",
            TranslationInputPreprocessor.cleanupResponse("Hayir! Hayir!", targetLanguage = "tr"),
        )
    }

    @Test
    fun `cumle sonu parcasi ayni cumlenin tekrarini kaldirir`() {
        val result = TranslationInputPreprocessor.cleanupResponse(
            "Sadece kendi kendime konusuyordum, ama sen sasirdin. Ama sen sasirdin.",
            targetLanguage = "tr",
        )
        assertEquals("Sadece kendi kendime konusuyordum, ama sen sasirdin.", result)
    }

    @Test
    fun `virgullu ayni yan cumle tekrarı kaldirilir kisa tekrar korunur`() {
        assertEquals(
            "Yani onun agabeyiyle evlisin.",
            TranslationInputPreprocessor.cleanupResponse(
                "Yani onun agabeyiyle evlisin, yani onun agabeyiyle evlisin.",
                targetLanguage = "tr",
            ),
        )
        assertEquals(
            "Geliyorum, geliyorum!",
            TranslationInputPreprocessor.cleanupResponse(
                "Geliyorum, geliyorum!",
                targetLanguage = "tr",
            ),
        )
    }

    @Test
    fun `bitisik noktalarla ayrilan ayni cumle tekillestirilir`() {
        assertEquals(
            "Neyse..",
            TranslationInputPreprocessor.cleanupResponse("Neyse..\nNeyse..", targetLanguage = "tr"),
        )
    }

    @Test
    fun `bosluklu nokta ile biten ayni cumle tekillestirilir`() {
        val doubled = "Sadece yarı zamanlı çalışan değil, tam zamanlı çalışan olurdum . " +
            "Sadece yarı zamanlı çalışan değil, tam zamanlı çalışan olurdum ."
        assertEquals(
            "Sadece yarı zamanlı çalışan değil, tam zamanlı çalışan olurdum .",
            TranslationInputPreprocessor.cleanupResponse(doubled, targetLanguage = "tr"),
        )
    }

    @Test
    fun `cok tekrarlanan tek kelimelik kosu tekillestirilir`() {
        val repeated = List(40) { "çay" }.joinToString(", ")
        assertEquals(
            "çay,",
            TranslationInputPreprocessor.cleanupResponse(repeated, targetLanguage = "tr"),
        )
    }

    @Test
    fun `yapay etiket uretilmez`() {
        val result = TranslationInputPreprocessor.preprocess("ONE TWO THREE")
        assertFalse(result.contains("[[PC_B_"))
    }
}
