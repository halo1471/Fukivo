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

    @Test
    fun `ideografik bosluk girişi trim ile kaybolmaz`() {
        // Gerçek dosyanın 1792. satırı: "  - 　" (dash + boşluk + U+3000).
        val yaml = "character_dict:\n" +
            "  - 'a'\n" +
            "  - \u3000\n" +
            "  - 'b'\n"
        assertEquals(listOf("a", "\u3000", "b"), PaddleDictionaryParser.parse(yaml))
    }

    @Test
    fun `gercek dosya duzeninde 1748 sonrasi kesilmez`() {
        // Resmî inference.yml biçimi: başlık bölümünde iç içe listeler,
        // character_dict 2 girintide, öğe 1749 U+3000, liste EOF'a kadar.
        val header = "Global:\n  model_name: PP-OCRv6_small_rec\n" +
            "Hpi:\n  backend_configs:\n    paddle_infer:\n" +
            "      trt_dynamic_shapes: &id001\n        x:\n" +
            "        - - 1\n          - 3\n          - 48\n          - 160\n"
        val builder = StringBuilder(header).append("  character_dict:\n")
        repeat(1748) { builder.append("  - 'g").append(it).append("'\n") }
        builder.append("  - \u3000\n") // 1749. giriş: U+3000
        builder.append("  - \$\n")     // 1750. giriş: düz skaler
        builder.append("  - \u3013\n") // 1751. giriş: geta işareti
        val entries = PaddleDictionaryParser.parse(builder.toString())
        assertEquals(1751, entries.size)
        assertEquals("\u3000", entries[1748])
        assertEquals("$", entries[1749])
        assertEquals("\u3013", entries[1750])
    }

    @Test
    fun `yari genislik bozuk girinti ogeleri atlanir`() {
        // Öğe olmayan daha derin satır (devam satırı) listeyi bitirmez.
        val yaml = "character_dict:\n" +
            "  - 'a'\n" +
            "    ignore: x\n" +
            "  - 'b'\n"
        assertEquals(listOf("a", "b"), PaddleDictionaryParser.parse(yaml))
    }

    @Test
    fun `bosluk glifleri ascii trimden kurtulur`() {
        assertEquals("\u3000", PaddleDictionaryParser.decodeScalar("\u3000"))
        assertEquals("\u00A0", PaddleDictionaryParser.decodeScalar("\u00A0"))
        assertEquals("\uFF9E", PaddleDictionaryParser.decodeScalar("\uFF9E"))
        // YAML'ın söktüğü ASCII sondaki boşluklar yine de düşer.
        assertEquals("abc", PaddleDictionaryParser.decodeScalar("abc  "))
        assertEquals(" ", PaddleDictionaryParser.decodeScalar("' '"))
    }
}
