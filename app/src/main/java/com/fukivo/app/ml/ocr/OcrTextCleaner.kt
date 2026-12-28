package com.fukivo.app.ml.ocr

import com.fukivo.app.domain.analysis.DetectionPolicy

/**
 * OCR metin temizleyici. Ham metin her zaman `ocrRawText` alanında korunur;
 * bu sınıflandırılan/temizlenmiş metni üretir.
 *
 * - `/TS`, `|TS`, `/T'S` -> `IT'S` (ayrı ayrı ele alınır)
 * - Gerçek harf+rakam birleşimleri korunur/birleştirilir (3D, 4K, A1, R2D2,
 *   COVID19, 5TH, 1ST gibi ayrık OCR token'ları tek token olur)
 * - Cümle başı `7 ` / `| ` / `/ ` kıvrım artefaktları temizlenir
 * - Harf+rakam karışık tek rakamlı token'larda güvenli homoglif onarımı
 *   yapılır (`I5` -> `IS`, `TRAIT0R` -> `TRAITOR`); saf sayılar ve koruma
 *   listesindeki birleşimler (3D, 4K, A1, R2D2, COVID19, 5TH, 1ST) korunur
 */
object OcrTextCleaner {

    /** Aynı token bu kadar ardışık tekrarlarsa koşu tek tokene iner. */
    private const val RUN_COLLAPSE_MIN = 6

    /** Telefon yer tutucusu (XXXX) veya e-posta içeren iletişim baskı satırı. */
    private val CONTACT_LINE = Regex(
        "(?i)XXXX|[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}",
    )

    /** Gerçek harf+rakam birleşimleri: onarılmaz, şüpheli sayılmaz. */
    private val protectedMixedTokens = setOf("3D", "4K", "A1", "R2D2", "COVID19", "5TH", "1ST")

    /** Rakam -> harf homoglifleri (yalnız tek rakamlı karışık token'larda). */
    private val digitHomoglyphs = mapOf('0' to 'O', '1' to 'I', '5' to 'S')

    fun clean(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val cleanedLines = raw.lines().map { cleanLine(it) }
        // Dilim kesisiminde aynı satır iki dilimde de okunur; ardışık aynı
        // satır tekilleştirilir (bilinçli ardışık olmayan tekrarlar korunur).
        val deduped = mutableListOf<String>()
        for (line in cleanedLines) {
            val previous = deduped.lastOrNull()
            if (line.isNotEmpty() && previous != null &&
                line.equals(previous, ignoreCase = true)
            ) {
                continue
            }
            deduped += line
        }
        // Ardışık 2-4 satırlık dilim kesişim blokları tekilleştirilir ([A,B,A,B,C] -> [A,B,C]).
        // Ardından kırpılmış önek tekrarları (Bongeuns / Bongeunsa-) tek satıra iner.
        val blockDeduped = collapsePrefixDuplicateLines(collapseRepeatedLineBlocks(deduped))
        // Yalnız alan adı/URL filigranı olan satırlar her zaman elenir.
        val afterWatermark = blockDeduped.filter { line ->
            line.isBlank() || !DetectionPolicy.isWatermarkOnlyText(line)
        }
        // Baskı iletişim satırları (telefon yer tutucu / e-posta) baloncuk
        // metniyle aynı kırpımda okunduysa elenir; metin kalmazsa dokunulmaz.
        val contentLines = afterWatermark.filter { it.isNotBlank() }
        val withoutContact = afterWatermark.filter { line ->
            line.isBlank() || !CONTACT_LINE.containsMatchIn(line)
        }
        val filtered = if (contentLines.size > 1 &&
            withoutContact.any { it.isNotBlank() }
        ) {
            withoutContact
        } else {
            afterWatermark
        }
        // Satırlara yayılan uzun token koşusu (bozuk kırpımda "çay, çay..."
        // döngüsü) satır bazlı temizlikten kaçar; birleşik metinde de ele.
        val joined = filtered.joinToString(" ")
        val collapsed = collapseTokenRuns(joined)
        return if (collapsed != joined) collapsed else filtered.joinToString("\n").trim()
    }

    /** Ardışık iki satır uzun ortak önek paylaşıyorsa (>=12 karakter, kısa satırın >=%75'i) daha uzun/temiz olanı korur. */
    private fun collapsePrefixDuplicateLines(lines: List<String>): List<String> {
        if (lines.size < 2) return lines
        val out = mutableListOf<String>()
        for (line in lines) {
            val prev = out.lastOrNull()
            if (prev != null && prev.length >= 12 && line.length >= 12) {
                val a = prev.lowercase()
                val b = line.lowercase()
                val minLen = minOf(a.length, b.length)
                var common = 0
                while (common < minLen && a[common] == b[common]) common++
                if (common >= 12 && common.toFloat() / minLen.toFloat() >= 0.75f) {
                    if (line.length > prev.length) {
                        out[out.lastIndex] = line
                    }
                    continue
                }
            }
            out += line
        }
        return out
    }

    /** Ardışık yinelenen 2..4 satırlık dilim kesişim bloklarını tekilleştirir. */
    private fun collapseRepeatedLineBlocks(lines: List<String>): List<String> {
        if (lines.size < 4) return lines
        val out = mutableListOf<String>()
        var i = 0
        while (i < lines.size) {
            var skipped = false
            for (blockSize in 4 downTo 2) {
                if (i + blockSize * 2 <= lines.size) {
                    val first = lines.subList(i, i + blockSize)
                    val second = lines.subList(i + blockSize, i + blockSize * 2)
                    val nonBlank = first.any { it.isNotBlank() }
                    val matches = nonBlank && first.indices.all { idx ->
                        first[idx].equals(second[idx], ignoreCase = true)
                    }
                    if (matches) {
                        out.addAll(first)
                        i += blockSize * 2
                        skipped = true
                        break
                    }
                }
            }
            if (!skipped) {
                out += lines[i]
                i += 1
            }
        }
        return out
    }

    private fun cleanLine(line: String): String {
        var result = line.trim()
        result = fixItsVariants(result)
        result = stripLeadingArtifacts(result)
        result = repairMixedDigitHomoglyphs(result)
        result = joinSplitAlphanumeric(result)
        result = Regex("[ \\t]+").replace(result, " ")
        return collapseTokenRuns(result.trim())
    }

    /** Metin iletişim baskısı satırı (telefon yer tutucusu/e-posta) içeriyor mu? */
    fun containsContactPrint(text: String?): Boolean =
        !text.isNullOrBlank() && CONTACT_LINE.containsMatchIn(text)

    /**
     * Aynı token'ın uzun ardışık koşusunu tek tokene indirir (örn. bozuk
     * kırpımda "çay, çay, çay..." döngüsü). Kısa kekelemeler korunur.
     */
    private fun collapseTokenRuns(text: String): String {
        if (text.isEmpty()) return text
        val tokens = text.split(' ').filter { it.isNotEmpty() }
        if (tokens.size < RUN_COLLAPSE_MIN + 1) return text
        val out = mutableListOf<String>()
        var runToken: String? = null
        var runKey: String? = null
        var runLength = 0
        fun flush() {
            val token = runToken ?: return
            // Koşu eşikteyse tek token yaz; değilse olduğu gibi yinele.
            if (runLength >= RUN_COLLAPSE_MIN) out += token else repeat(runLength) { out += token }
            runToken = null
            runKey = null
            runLength = 0
        }
        for (token in tokens) {
            // Noktalama farkı koşuyu bölmesin: karşılaştırma gövde üzerinden.
            val key = token.trimEnd('.', ',', ';', ':', '!', '?', '"', '\'', ')')
                .lowercase()
            if (key == runKey) {
                runLength += 1
            } else {
                flush()
                runToken = token
                runKey = key
                runLength = 1
            }
        }
        flush()
        return out.joinToString(" ")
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

    /**
     * Rakam gürültüsü şüphesi: koruma listesinde olmayan harf+rakam karışık
     * token (`I5`, `TRAIT0R`) ya da çoğunlukla büyük harfli satırda izole
     * rakam (`BE 60 SURE` içindeki `60` gibi). Saf sayılar tek başına ve
     * küçük harfli bağlamda şüpheli sayılmaz.
     */
    fun hasSuspiciousDigitNoise(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        return raw.lines().any { line ->
            val cores = line.split(Regex("[ \\t]+"))
                .filter { it.isNotEmpty() }
                .map { it.dropLast(trailingPunctuation(it).length) }
                .filter { it.isNotEmpty() }
            val mixedNoise = cores.any { core ->
                core.any { it.isLetter() } && core.any { it.isDigit() } &&
                    core.uppercase() !in protectedMixedTokens
            }
            if (mixedNoise) {
                true
            } else {
                isMostlyUpperCase(line) && cores.any { core -> core.all { it.isDigit() } }
            }
        }
    }

    /** Satırdaki harfler çoğunlukla (≥ %80) büyük harf mi? (OCR harf durumu gürültüsüne dayanıklı). */
    private fun isMostlyUpperCase(line: String): Boolean {
        val letters = line.filter { it.isLetter() }
        if (letters.length < 3) return false
        val uppercase = letters.count { it.isUpperCase() }
        return uppercase.toFloat() / letters.length.toFloat() >= 0.80f
    }

    /**
     * Yalnızca güvenli karışık token'ları onarır: koruma listesinde değil,
     * harf içerir ve tam bir rakamı homoglif harfe çevrilebilir
     * (`0/1/5`). Saf rakam token'larına dokunulmaz.
     */
    private fun repairMixedDigitHomoglyphs(text: String): String {
        if (text.none { it.isDigit() } || text.none { it.isLetter() }) return text
        return text.split(Regex("[ \\t]+"))
            .filter { it.isNotEmpty() }
            .joinToString(" ") { token -> repairMixedToken(token) }
    }

    private fun repairMixedToken(token: String): String {
        val suffix = trailingPunctuation(token)
        val core = token.dropLast(suffix.length)
        if (core.uppercase() in protectedMixedTokens) return token
        if (core.none { it.isLetter() }) return token
        val digitIndices = core.indices.filter { core[it].isDigit() }
        if (digitIndices.size != 1) return token
        val digitIndex = digitIndices.single()
        val replacement = digitHomoglyphs[core[digitIndex]] ?: return token
        val lowerCaseToken = core.any { it.isLowerCase() } && core.none { it.isUpperCase() }
        val replacementChar = if (lowerCaseToken) replacement.lowercaseChar() else replacement
        return core.replaceRange(digitIndex..digitIndex, replacementChar.toString()) + suffix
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
