package com.example.panelceviri.domain.translation

import java.util.Locale

/**
 * Ceviri oncesi/sonrasi metin duzenleme.
 *
 * Amac: OCR'dan gelen bozuk bicimleri motora gondermeden once temizlemek ve
 * motor yanitlarindaki bicimsel gurultuyu ayiklamak. Yapay etiket uretmez;
 * metin dogal paragraflar olarak gonderilir.
 */
object TranslationInputPreprocessor {

    private val hyphenBreak = Regex("([A-Za-z0-9])-\\s*\\r?\\n\\s*([A-Za-z0-9])")
    private val multiBlank = Regex("\\n{3,}")

    /** Gonderilecek metni temizler. */
    fun preprocess(raw: String, glossary: Map<String, String> = emptyMap()): String {
        if (raw.isBlank()) return ""
        var text = raw.replace("\r\n", "\n").replace('\r', '\n')
        text = hyphenBreak.replace(text) { match -> match.groupValues[1] + match.groupValues[2] }
        text = normalizeCaps(text, glossary)
        return text.trim()
    }

    /**
     * Tamami buyuk harf olan satirlari dogal cumle duzenine cevirir.
     * Sozlukteki ozel isim/unvanlar orijinal yazimlariyla korunur.
     */
    fun normalizeCaps(text: String, glossary: Map<String, String> = emptyMap()): String {
        val preserved = glossary.values
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase(Locale.ROOT) }

        return text.lines().joinToString("\n") { line ->
            val trimmed = line.trim()
            if (!isAllCaps(trimmed)) {
                line
            } else {
                sentenceCase(resolveCaps(trimmed, preserved), preserved)
            }
        }
    }

    /** Motor yanitindaki fazla bos satirlari ve kenar bosluklarini temizler. */
    fun cleanupResponse(raw: String): String {
        if (raw.isBlank()) return ""
        var text = raw.replace("\r\n", "\n").replace('\r', '\n')
        text = text.lines().joinToString("\n") { it.trimEnd() }
        text = multiBlank.replace(text, "\n\n")
        return text.trim()
    }

    private fun isAllCaps(line: String): Boolean {
        val letters = line.filter { it.isLetter() }
        if (letters.length < 2) return false
        return letters.all { it.isUpperCase() }
    }

    /** Sozlukteki ozel isimleri once korumaya alir (buyuk harf eslesmesi). */
    private fun resolveCaps(line: String, preserved: List<String>): String {
        var result = line
        preserved.sortedByDescending { it.length }.forEach { term ->
            val regex = Regex(Regex.escape(term), RegexOption.IGNORE_CASE)
            result = regex.replace(result) { term }
        }
        return result
    }

    private fun sentenceCase(text: String, preserved: List<String>): String {
        // Korunan terimleri isaretleyip kucultme; sonra geri koy.
        val placeholders = mutableListOf<String>()
        var working = text
        preserved.sortedByDescending { it.length }.forEach { term ->
            val marker = "\u0000${placeholders.size}\u0000"
            val regex = Regex(Regex.escape(term), RegexOption.IGNORE_CASE)
            if (regex.containsMatchIn(working)) {
                working = regex.replace(working, marker)
                placeholders += term
            }
        }

        val lowered = working.lowercase(Locale.ROOT)
        val capitalized = lowered.replaceFirstChar { ch ->
            if (ch.isLowerCase()) ch.titlecase(Locale.ROOT) else ch.toString()
        }
        // Cumle sonlarindan sonra buyuk harf.
        val sentences = capitalized.replace(Regex("([.!?]\\s+)([a-z])")) { match ->
            match.groupValues[1] + match.groupValues[2].uppercase(Locale.ROOT)
        }

        var restored = sentences
        placeholders.forEachIndexed { index, term ->
            restored = restored.replace("\u0000$index\u0000", term)
        }
        return restored
    }
}
