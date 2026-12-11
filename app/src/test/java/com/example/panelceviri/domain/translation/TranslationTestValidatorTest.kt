package com.example.panelceviri.domain.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslationTestValidatorTest {

    private val source = "Hello, how are you?"

    @Test
    fun `bos yanit basarisiz sayilir`() {
        assertEquals(
            TranslationTestValidator.Result.Blank,
            TranslationTestValidator.validate(source, ""),
        )
        assertEquals(
            TranslationTestValidator.Result.Blank,
            TranslationTestValidator.validate(source, "   \n"),
        )
    }

    @Test
    fun `test cumlesi aynen donerse basarisiz sayilir`() {
        assertEquals(
            TranslationTestValidator.Result.SourceEcho,
            TranslationTestValidator.validate(source, "Hello, how are you?"),
        )
        assertEquals(
            TranslationTestValidator.Result.SourceEcho,
            TranslationTestValidator.validate(source, "  HELLO, HOW ARE YOU?  "),
        )
    }

    @Test
    fun `gercek ceviri kabul edilir`() {
        val result = TranslationTestValidator.validate(source, "Merhaba, nasılsın?")
        assertTrue(result is TranslationTestValidator.Result.Accepted)
        assertEquals(
            "Merhaba, nasılsın?",
            (result as TranslationTestValidator.Result.Accepted).text,
        )
    }
}
