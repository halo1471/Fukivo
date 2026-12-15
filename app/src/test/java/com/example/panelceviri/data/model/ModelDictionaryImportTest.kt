package com.example.panelceviri.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SAF ile seçilen sözlük dosyası (Aşama 13.1): `inference.yml` ve `.txt`
 * biçimleri. Giriş sayısı resmî modelle eşleşmezse dosya kurulmaz; aksi hâlde
 * CTC indeksleri kayar ve sessizce yanlış metin üretilir.
 */
class ModelDictionaryImportTest {

    @Test
    fun `yaml character_dict ayristirilir`() {
        val yaml = """
            Global:
              character_dict:
              - 'a'
              - 'b'
              - 'c'
            PostProcess:
              name: DBPostProcess
        """.trimIndent()
        assertEquals(listOf("a", "b", "c"), ModelDictionaryImport.parse(yaml, 3))
    }

    @Test
    fun `duz metin satir bazinda okunur`() {
        assertEquals(listOf("a", "b", "c"), ModelDictionaryImport.parse("a\nb\nc\n", 3))
    }

    @Test
    fun `bosluk karakteri satiri korunur`() {
        assertEquals(listOf("a", " ", "b"), ModelDictionaryImport.parse("a\n \nb\n", 3))
    }

    @Test
    fun `bom temizlenir`() {
        assertEquals(listOf("x"), ModelDictionaryImport.parse("\uFEFFx\n", 1))
    }

    @Test
    fun `giris sayisi uyusmazsa hata ve mesaj net`() {
        val failure = runCatching { ModelDictionaryImport.parse("a\nb\n", 3) }
        assertTrue(failure.isFailure)
        assertTrue(failure.exceptionOrNull()!!.message!!.contains("2/3"))
    }

    @Test
    fun `resmi sozluk icin 18708 kurali`() {
        val failure = runCatching { ModelDictionaryImport.parse("a\nb\n", 18_708) }
        assertTrue(failure.isFailure)
        val message = failure.exceptionOrNull()!!.message.orEmpty()
        assertTrue(message.contains("18.708"))
        assertTrue(message.contains("18.710"))
    }

    @Test
    fun `bos dosya reddedilir`() {
        assertTrue(runCatching { ModelDictionaryImport.parse("", 1) }.isFailure)
        assertTrue(runCatching { ModelDictionaryImport.parse("\n\n", 0) }.isFailure)
    }

    @Test
    fun `serilestirme ve geri okuma ayni listeyi verir`() {
        val entries = listOf("a", " ", "'", "ğ")
        val text = ModelDictionaryImport.serialize(entries)
        assertEquals(entries, ModelDictionaryImport.parse(text, entries.size))
        assertTrue(!text.endsWith("\n"))
    }
}
