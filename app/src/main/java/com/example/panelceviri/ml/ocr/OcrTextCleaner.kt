package com.example.panelceviri.ml.ocr

/**
 * OCR metin temizleyici. Ham metin her zaman `ocrRawText` alanında korunur;
 * bu sınıflandırılan/temizlenmiş metni üretir.
 *
 * - `/TS`, `|TS`, `/T'S` -> `IT'S` (ayrı ayrı ele alınır)
 * - Gerçek harf+rakam birleşimleri korunur/birleştirilir (3D, 4K, A1, R2D2,
 *   COVID19, 5TH, 1ST gibi ayrık OCR token'ları tek token olur)
 * - Cümle başı `7 ` / `| ` / `/ ` kıvrım artefaktları temizlenir
 */
object OcrTextCleaner {

    fun clean(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return raw.lines().joinToString("\n") { cleanLine(it) }.trim()
    }

    private fun cleanLine(line: String): String {
        var result = line.trim()
        result = fixItsVariants(result)
        result = stripLeadingArtifacts(result)
        result = joinSplitAlphanumeric(result)
        result = Regex("[ \\t]+").replace(result, " ")
        return result.trim()
    }

    /** `/TS`, `|TS`, `/T'S` varyantlarının her birini IT'S yapar. */
    private fun fixItsVariants(text: String): String {
        var result = text
        result = Regex("/T'S", RegexOption.IGNORE_CASE).replace(result) { match ->
            if (match.value.any { it.isLowerCase() }) "it's" else "IT'S"
        }
        result = Regex("/TS").replace(result) { match ->
            if (match.value == "/ts") "it's" else "IT'S"
        }
        result = Regex("\\|TS|/ts|\\|ts").replace(result) { match ->
            if (match.value.all { it == '|' || it == '/' || it.isLowerCase() }) "it's" else "IT'S"
        }
        // `/TS` küçük harf biçimi ilk geçişte yakalanmadıysa ayrıca düzelt.
        result = result.replace("/ts", "it's").replace("|ts", "it's")
        return result
    }

    /**
     * Satır/cümle başı artefaktları: `| ` ve `/ ` her zaman; `7 ` yalnızca
     * büyük harfle başlayan cümle öncesinde (gerçek "7 days" korunur).
     */
    private fun stripLeadingArtifacts(text: String): String {
        var result = text.trimStart()
        var changed = true
        while (changed) {
            changed = false
            when {
                result.startsWith("| ") -> {
                    result = result.substring(2).trimStart()
                    changed = true
                }
                result.startsWith("/ ") -> {
                    result = result.substring(2).trimStart()
                    changed = true
                }
                result.startsWith("7 ") && result.length > 2 && result[2].isUpperCase() -> {
                    result = result.substring(2).trimStart()
                    changed = true
                }
            }
        }
        // Cümle içi başlangıçlar: ". | Merhaba" biçimi.
        result = Regex("(\\.[ ]+)(\\||/)[ ]+").replace(result) { it.groupValues[1] }
        return result
    }

    /**
     * Ayrık harf+rakam token'larını birleştirir:
     * `3 D` -> `3D`, `4 K` -> `4K`, `A 1` -> `A1`, `R 2 D 2` -> `R2D2`,
     * `COVID 19` -> `COVID19`, `5 TH` -> `5TH`, `1 ST` -> `1ST`.
     * Zaten birleşik gerçek birleşimler (3D, COVID19 ...) aynen korunur.
     */
    private fun joinSplitAlphanumeric(text: String): String {
        if (!text.contains(' ')) return text
        val tokens = text.split(Regex("[ \\t]+")).filter { it.isNotEmpty() }
        if (tokens.size < 2) return text

        val out = mutableListOf<String>()
        for (token in tokens) {
            val suffix = trailingPunctuation(token)
            val core = token.dropLast(suffix.length)
            val previous = out.lastOrNull()
            if (previous != null && shouldMerge(previousCore(previous), core)) {
                val mergedSuffix = suffix
                out[out.lastIndex] = previousCore(previous) + core + mergedSuffix +
                    previousSuffix(previous)
            } else {
                out += token
            }
        }
        return out.joinToString(" ")
    }

    private fun previousCore(token: String): String = token.dropLast(trailingPunctuation(token).length)

    private fun previousSuffix(token: String): String = trailingPunctuation(token)

    private fun trailingPunctuation(token: String): String {
        var end = token.length
        while (end > 0 && token[end - 1] in ".,;:?!\"')") end--
        return token.substring(end)
    }

    private fun shouldMerge(previous: String, next: String): Boolean {
        if (previous.isEmpty() || next.isEmpty()) return false
        // COVID 19
        if (previous.equals("COVID", ignoreCase = true) && next.length == 2 && next.all { it.isDigit() }) {
            return true
        }
        // Sıra sayıları: 5 TH, 1 ST, 2 ND, 3 RD (büyük harf eki)
        if (previous.all { it.isDigit() } &&
            next.uppercase() in setOf("TH", "ST", "ND", "RD") && next.all { it.isUpperCase() }
        ) {
            return true
        }
        // Rakam + tek büyük harf: 3 D, 4 K
        if (previous.all { it.isDigit() } && next.length == 1 && next[0].isUpperCase()) {
            return true
        }
        // Tek büyük harf + rakam: A 1 (küçük harfli "a/I" kelimeleri birleştirilmez)
        if (previous.length == 1 && previous[0].isUpperCase() && previous[0] != 'I' &&
            next.length == 1 && next[0].isDigit()
        ) {
            return true
        }
        if (previous.any { it.isDigit() } && previous.all { it.isLetterOrDigit() } &&
            next.length == 1 && (next[0].isDigit() || next[0].isUpperCase()) &&
            previous.any { it.isLetter() }
        ) {
            // R2 D / R2D 2 zincirleri; tek seferde yalnızca harf+rakam karışımı.
            return previous.any { it.isDigit() } && previous.any { it.isLetter() }
        }
        return false
    }
}
