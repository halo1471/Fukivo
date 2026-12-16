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

    /** Gonderilecek metni temizler. */
    fun preprocess(raw: String, glossary: Map<String, String> = emptyMap()): String {
        if (raw.isBlank()) return ""
        var text = raw.replace("\r\n", "\n").replace('\r', '\n')
        text = hyphenBreak.replace(text) { match -> match.groupValues[1] + match.groupValues[2] }
        text = normalizeCaps(text, glossary)
        return text.trim()
    }

    /**
     * Buyuk harfli satirlari dogal cumle duzenine cevirir. Ardışık satırlar
     * tek paragraf sayılır: cumle buyuk harfi yalnizca metin basinda ve
     * cumle sonlarindan sonra gelir (satir basi buyutulmez).
     * Sozlukteki ozel isim/unvanlar orijinal yazimlariyla korunur.
     * Kaynak metin Locale.ROOT ile islenir.
     */
    fun normalizeCaps(text: String, glossary: Map<String, String> = emptyMap()): String {
        val preserved = glossary.values
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase(Locale.ROOT) }

        val lines = text.lines()
        val out = mutableListOf<String>()
        var i = 0
        while (i < lines.size) {
            if (isMostlyAllCaps(lines[i])) {
                val paragraph = StringBuilder()
                while (i < lines.size && isMostlyAllCaps(lines[i])) {
                    if (paragraph.isNotEmpty()) paragraph.append(' ')
                    paragraph.append(lines[i].trim())
                    i += 1
                }
                out += sentenceCase(resolveCaps(paragraph.toString(), preserved), preserved)
            } else {
                out += lines[i]
                i += 1
            }
        }
        return out.joinToString("\n")
    }

    /**
     * Motor yanitini temizler: tek paragrafa indirir ve buyuk-kucuk harf
     * gürültüsünü düzeltir (satır başı büyük harfler + ALL CAPS koşular).
     * Türkçe hedefte Turkish locale kullanılır ("HİÇBİR" -> "hiçbir",
     * "YIL" -> "yıl"); sözlük değerleri ve kesme işaretli özel isimler korunur.
     */
    fun cleanupResponse(
        raw: String,
        glossary: Map<String, String> = emptyMap(),
        targetLanguage: String = "tr",
    ): String {
        if (raw.isBlank()) return ""
        val locale = if (targetLanguage.equals("tr", ignoreCase = true)) {
            Locale("tr", "TR")
        } else {
            Locale.ROOT
        }
        val text = raw.replace("\r\n", "\n").replace('\r', '\n')
        val preserved = glossary.values
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase(Locale.ROOT) }

        val tokens = mutableListOf<String>()
        val lineStarts = mutableListOf<Boolean>()
        for (line in text.lines()) {
            val parts = line.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            parts.forEachIndexed { index, token ->
                tokens += token
                lineStarts += index == 0
            }
        }
        if (tokens.isEmpty()) return ""

        val sentenceStart = BooleanArray(tokens.size)
        for (index in tokens.indices) {
            if (index == 0) {
                sentenceStart[index] = true
            } else {
                val prev = tokens[index - 1].trimEnd('"', '\'', ')', ']', '”', '’')
                sentenceStart[index] = prev.lastOrNull() in listOf('.', '!', '?')
            }
        }

        val cleaned = tokens.mapIndexed { index, token ->
            val prefixLength = token.indexOfFirst { it.isLetterOrDigit() }
                .let { if (it < 0) token.length else it }
            val suffixLength = token.takeLastWhile { it in ".,;:?!\"')”’»]}%" }.length
            val lead = token.substring(0, prefixLength)
            val core = token.substring(prefixLength, token.length - suffixLength)
            val trail = token.substring(token.length - suffixLength)
            if (core.isEmpty()) {
                token
            } else {
                val preservedWord = core.contains('\'') || core.contains('’') ||
                    preserved.any {
                        it.equals(core, ignoreCase = true) ||
                            core.startsWith(it + "'", ignoreCase = true)
                    }
                val letters = core.filter { it.isLetter() }
                val allCaps = letters.length >= 2 && letters.all { it.isUpperCase() }
                var newCore = core
                if (!preservedWord) {
                    if (allCaps) {
                        newCore = core.lowercase(locale)
                        if (sentenceStart[index]) {
                            newCore = newCore.replaceFirstChar { it.titlecase(locale) }
                        }
                    } else if (lineStarts[index] && !sentenceStart[index] &&
                        core.firstOrNull()?.isUpperCase() == true
                    ) {
                        newCore = core.replaceFirstChar { it.lowercase(locale) }
                    }
                }
                lead + newCore + trail
            }
        }
        return dedupeRepeatedSentences(cleaned.joinToString(" ").trim())
    }

    /**
     * Ardışık aynı uzun cümleyi tekilleştirir (motor yankısı). Kısa cümleler
     * (haykırış tekrarı) korunur; aynı cümle ardışık değilse dokunulmaz.
     */
    private fun dedupeRepeatedSentences(text: String): String {
        if (text.isEmpty()) return text
        val sentences = mutableListOf<String>()
        var start = 0
        for (index in text.indices) {
            if (text[index] in ".!?…") {
                val sentence = text.substring(start, index + 1).trim()
                if (sentence.isNotEmpty()) sentences += sentence
                start = index + 1
            }
        }
        val tail = text.substring(start).trim()
        if (tail.isNotEmpty()) sentences += tail
        if (sentences.size < 2) return dedupeRepeatedClauses(text)
        val kept = mutableListOf<String>()
        for (sentence in sentences) {
            val previous = kept.lastOrNull()
            val wordCount = sentence.split(Regex("\\s+")).filter { it.isNotEmpty() }.size
            if (previous != null) {
                val normalized = sentence.lowercase().trimEnd('.', '!', '?', '…')
                val prevNormalized = previous.lowercase().trimEnd('.', '!', '?', '…')
                // Aynı cümle tekrarı veya önceki cümlenin kuyruk tekrarı (örn.
                // "…ama sen şaşırdın. Ama sen şaşırdın.") elenir.
                if (normalized == prevNormalized ||
                    (wordCount >= 3 && prevNormalized.contains(normalized))
                ) {
                    continue
                }
            }
            kept += sentence
        }
        return dedupeRepeatedClauses(kept.joinToString(" "))
    }

    /**
     * Virgülle ayrılmış ardışık aynı yan cümleleri tekilleştirir (örn.
     * "yani onun ağabeyiyle evlisin, yani onun ağabeyiyle evlisin"). Kısa
     * tekrarlar korunur.
     */
    private fun dedupeRepeatedClauses(text: String): String {
        if (!text.contains(',')) return text
        val clauses = text.split(", ")
        if (clauses.size < 2) return text
        val kept = mutableListOf<String>()
        fun normalized(value: String): String =
            value.lowercase().trim().trimEnd('.', '!', '?', '…')
        for (clause in clauses) {
            val previous = kept.lastOrNull()
            val wordCount = clause.split(Regex("\\s+")).filter { it.isNotEmpty() }.size
            if (previous != null && wordCount >= 3 &&
                normalized(clause) == normalized(previous)
            ) {
                // Düşen parçanın cümle sonu işareti korunur.
                val tail = clause.takeLastWhile { it in ".!?…" }
                if (tail.isNotEmpty() &&
                    previous.lastOrNull() !in listOf('.', '!', '?', '…')
                ) {
                    kept[kept.lastIndex] = previous + tail
                }
                continue
            }
            kept += clause
        }
        return kept.joinToString(", ")
    }

    /** Satırdaki harflerin en az %80'i büyük harf mi? (OCR durum gürültüsüne dayanıklı). */
    private fun isMostlyAllCaps(line: String): Boolean {
        val letters = line.filter { it.isLetter() }
        if (letters.length < 2) return false
        val uppercase = letters.count { it.isUpperCase() }
        return uppercase.toFloat() / letters.length.toFloat() >= 0.80f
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
