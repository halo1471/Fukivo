package com.example.panelceviri.ml.ocr.paddle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `inference.yml` -> `character_dict` ayrıştırıcısı. Gerçek dosyada 18.708
 * giriş vardır; tek tırnaklı kaçışlar (`''` -> `'`) ve düz skalerler korunur.
 * YAML kütüphanesi eklenmez (bağımlılık sürümleri sabit).
 */
class PaddleDictionaryParserTest {

    @Test
    fun `basit liste ayristirilir`() {
        val yaml = """
            Global:
              character_dict:
              - 'a'
              - 'b'
              - 'c'
            other: 1
        """.trimIndent()
        assertEquals(listOf("a", "b", "c"), PaddleDictionaryParser.parse(yaml))
    }

    @Test
    fun `tek tirnak kacisi cozulur`() {
        val yaml = """
            character_dict:
            - ''''
            - '!'
            - '$'
        """.trimIndent()
        // İlk öğe: YAML tek tırnak içinde '' => tek kesme işareti.
        assertEquals(listOf("'", "!", "$"), PaddleDictionaryParser.parse(yaml))
    }

    @Test
    fun `cift tirnakli kacislar cozulur`() {
        assertEquals("a\"b", PaddleDictionaryParser.decodeScalar("\"a\\\"b\""))
        assertEquals("a\\b", PaddleDictionaryParser.decodeScalar("\"a\\\\b\""))
        assertEquals("\u0041", PaddleDictionaryParser.decodeScalar("\"\\u0041\""))
        assertEquals("uZZZZ", PaddleDictionaryParser.decodeScalar("\"\\uZZZZ\""))
    }

    @Test
    fun `duz skaler oldugu gibi kalir`() {
        assertEquals("abc", PaddleDictionaryParser.decodeScalar("abc"))
        assertEquals(" ", PaddleDictionaryParser.decodeScalar("' '"))
        assertEquals("", PaddleDictionaryParser.decodeScalar(" "))
        assertEquals("'", PaddleDictionaryParser.decodeScalar("'"))
    }

    @Test
    fun `character_dict yoksa hata`() {
        val failure = runCatching { PaddleDictionaryParser.parse("foo: bar") }
        assertTrue(failure.isFailure)
    }

    @Test
    fun `bos sozluk hata`() {
        val failure = runCatching {
            PaddleDictionaryParser.parse("character_dict:\nother: 1")
        }
        assertTrue(failure.isFailure)
    }

    @Test
    fun `sonraki anahtar listeyi bitirir`() {
        val yaml = """
            character_dict:
            - 'a'
            PostProcess:
              name: DBPostProcess
            - 'b'
        """.trimIndent()
        assertEquals(listOf("a"), PaddleDictionaryParser.parse(yaml))
    }
}
