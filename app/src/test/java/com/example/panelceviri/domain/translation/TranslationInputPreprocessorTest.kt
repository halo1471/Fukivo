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
        assertEquals("a\n\nb", result)
    }

    @Test
    fun `yapay etiket uretilmez`() {
        val result = TranslationInputPreprocessor.preprocess("ONE TWO THREE")
        assertFalse(result.contains("[[PC_B_"))
    }
}
