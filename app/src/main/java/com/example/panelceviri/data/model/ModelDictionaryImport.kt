package com.example.panelceviri.data.model

import com.example.panelceviri.ml.ocr.paddle.PaddleDictionaryParser

/**
 * SAF ile seçilen sözlük dosyasını çözer (Aşama 13.1).
 *
 * İki biçim kabul edilir:
 * - `inference.yml` gibi YAML: `character_dict:` listesi.
 * - `ppocr_v6_dict.txt` gibi satır bazlı metin: her satır bir karakter.
 *
 * Giriş sayısı resmî modelle eşleşmelidir (PP-OCRv6 için 18.708 giriş; CTC
 * çıkışı 18.708 + blank + boşluk = 18.710 sınıf). Eşleşmezse dosya kurulmaz,
 * çünkü indeks kayması sessiz yanlış metin üretir.
 */
object ModelDictionaryImport {

    fun parse(text: String, expectedEntries: Int): List<String> {
        val normalized = text.removePrefix("\uFEFF")
        val entries = if (normalized.contains(YAML_MARKER)) {
            PaddleDictionaryParser.parse(normalized)
        } else {
            normalized.lineSequence()
                .toList()
                .dropLastWhile { it.isEmpty() }
        }
        require(entries.isNotEmpty()) { "Sözlük boş; geçerli bir character_dict bulunamadı." }
        require(expectedEntries <= 0 || entries.size == expectedEntries) {
            "Sözlük giriş sayısı beklenenden farklı: ${entries.size}/$expectedEntries " +
                "(PP-OCRv6: 18.708 giriş, 18.710 sınıf)"
        }
        return entries
    }

    /** Kurulan sözlük dosyasının içeriği: girişler satır bazında. */
    fun serialize(entries: List<String>): String = entries.joinToString("\n")

    private const val YAML_MARKER = "character_dict:"
}
