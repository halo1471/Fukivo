package com.fukivo.app.domain.analysis

import java.util.Locale

/** Çift eşik ve MLKIT_RESCUE kapıları. */
object DetectionPolicy {
    const val PRIMARY_CONFIDENCE = 0.38f
    const val RESCUE_CONFIDENCE = 0.20f

    /**
     * Serbest metin/SFX (ONNX sınıf-2) kabul eşiği: SFX kutusu kenara değmeden de
     * alınır; sahte çöpler OCR/arka plan kapılarından geçemez.
     */
    const val FREE_TEXT_CONFIDENCE = 0.26f

    const val RESCUE_REDUNDANT_COVERAGE = 0.55f
    const val RESCUE_REDUNDANT_IOA = 0.40f

    /** Latin harf oranı eşiği (harf+rakam karakterleri içinden). */
    const val LATIN_LETTER_RATIO_THRESHOLD = 0.50f

    /** Genel harf oranı eşiği (CJK dahil tüm harfler). */
    const val LETTER_RATIO_THRESHOLD = 0.50f

    enum class Acceptance { PRIMARY, RESCUE, REJECT }

    fun acceptanceForScore(score: Float): Acceptance = when {
        score >= PRIMARY_CONFIDENCE -> Acceptance.PRIMARY
        score >= RESCUE_CONFIDENCE -> Acceptance.RESCUE
        else -> Acceptance.REJECT
    }

    /**
     * ONNX ham kutuları için kabul: baloncuk/ metin kutuları çift eşikle,
     * serbest metin/SFX (sınıf-2) daha düşük [FREE_TEXT_CONFIDENCE] eşiğiyle
     * kabul edilir (OCR ve arka plan kapıları zaten eler).
     */
    fun acceptsOnnxRaw(type: BubbleType, score: Float, touchesEdge: Boolean): Boolean =
        score >= PRIMARY_CONFIDENCE ||
            (type == BubbleType.FREE_TEXT && score >= FREE_TEXT_CONFIDENCE) ||
            (score >= RESCUE_CONFIDENCE && touchesEdge)

    /**
     * Baloncuk içindeki ML Kit ipucu kutularını dikey boşluk + yatay hizaya göre gruplar:
     * Aynı sütunda hizalı satırlar paragraf aralığında bile tek grupta kalır (tek baloncuğun
     * ikiye bölünmesini önler); yatayda kaymış/uzak loblar ayrı grup olur.
     */
    fun groupHintBoxes(boxes: List<BubbleBox>, observer: HintGroupObserver? = null): List<BubbleBox> {
        if (boxes.isEmpty()) return emptyList()
        val sorted = boxes.sortedWith(compareBy({ it.top }, { it.left }))
        val groups = mutableListOf<BubbleBox>()
        var current = sorted[0]
        var lastHeight = sorted[0].height
        for (box in sorted.drop(1)) {
            val gap = box.top - current.bottom
            val overlapX = (minOf(current.right, box.right) - maxOf(current.left, box.left))
                .coerceAtLeast(0)
            val minW = minOf(current.width, box.width).coerceAtLeast(1)
            val horizOverlap = overlapX.toFloat() / minW.toFloat()
            val horizontallyAligned = horizOverlap >= 0.35f

            val threshold = if (horizontallyAligned) {
                maxOf(28, (lastHeight * 1.65f).toInt())
            } else {
                maxOf(16, (lastHeight * 0.75f).toInt())
            }
            val merged = gap <= threshold && (horizontallyAligned || overlapX > 0)
            observer?.onMerge(
                HintMerge(
                    incoming = box,
                    current = current,
                    gap = gap,
                    threshold = threshold,
                    horizontalOverlap = horizOverlap,
                    horizontallyAligned = horizontallyAligned,
                    merged = merged,
                ),
            )
            if (merged) {
                current = current.unionWith(box)
            } else {
                groups += current
                current = box
            }
            lastHeight = box.height
        }
        groups += current
        observer?.onGroups(boxes, groups)
        return groups
    }

    /** Tek ipucu kutusunun mevcut gruba katılma kararı. */
    data class HintMerge(
        val incoming: BubbleBox,
        val current: BubbleBox,
        val gap: Int,
        val threshold: Int,
        val horizontalOverlap: Float,
        val horizontallyAligned: Boolean,
        val merged: Boolean,
    )

    /** Salt-okuma ipucu gruplama teşhisi; varsayılan null. */
    interface HintGroupObserver {
        fun onMerge(merge: HintMerge) {}
        fun onGroups(input: List<BubbleBox>, output: List<BubbleBox>) {}
    }

    /** Yedek dedektör aktifse kurtarma çalışmaz. */
    fun shouldRunMlKitRescue(fallbackActive: Boolean): Boolean = !fallbackActive

    /**
     * Kurtarma kutusu mevcut kutularla zaten kapsanıyorsa gereksizdir:
     * kapsama ≥ %55 veya IoA ≥ 0.40 ise kurtarma yok.
     */
    fun isRescueRedundantWithExisting(candidate: BubbleBox, existing: List<BubbleBox>): Boolean =
        existing.any { other ->
            candidate.coverageBy(other) >= RESCUE_REDUNDANT_COVERAGE ||
                candidate.intersectionOverSmallerArea(other) >= RESCUE_REDUNDANT_IOA
        }

    fun latinLetterRatio(text: String): Float {
        var latin = 0
        var total = 0
        for (ch in text) {
            if (ch.isLetterOrDigit()) {
                total++
                if (ch in 'A'..'Z' || ch in 'a'..'z' ||
                    (ch.code in 0x00C0..0x024F)
                ) {
                    latin++
                }
            }
        }
        return if (total == 0) 0f else latin.toFloat() / total.toFloat()
    }

    fun letterRatio(text: String): Float {
        var letters = 0
        var total = 0
        for (ch in text) {
            if (ch.isLetterOrDigit()) {
                total++
                if (ch.isLetter()) letters++
            }
        }
        return if (total == 0) 0f else letters.toFloat() / total.toFloat()
    }

    /** Yalnızca kısa alan adı/URL filigranı (örn. "Athreascans.com", "www.example.net"). */
    private val WATERMARK_ONLY = Regex(
        "^(?:https?://)?(?:www\\.)?" +
            "[a-z0-9](?:[a-z0-9-]*[a-z0-9])?" +
            "(?:\\.[a-z0-9](?:[a-z0-9-]*[a-z0-9])?)*" +
            "\\.(?:com|net|org|io|xyz|to|gg|me|co|cc|tv|info|site|online)" +
            "(?:/[^\\s]*)?$",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Metin yalnızca kısa bir alan adı/URL filigranı mı? Normal diyalog
     * cümleleri (içinde başka kelimeler/boşluk olan) eşleşmez.
     */
    fun isWatermarkOnlyText(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        val normalized = text.trim()
            .trimEnd('.', ',', ';', ':', '!', '?')
            .replace(Regex("\\s*\\.\\s*"), ".")
        if (normalized.isEmpty() || normalized.length > 64) return false
        if (normalized.any { it.isWhitespace() }) return false
        return WATERMARK_ONLY.matches(normalized)
    }

    /** Yalnızca noktalama/sembol/boşluk içeren tepki metni mi? (örn. "...", "...?", "!!", "~") */
    fun isPunctuationOnly(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        return text.none { it.isLetterOrDigit() }
    }

    /** Kurtarma metni yeterince harf içeriyor mu? Tek harfli arka plan artıkları elenir. */
    fun isRescueTextPlausible(text: String?, sourceLang: SourceLang): Boolean {
        if (text.isNullOrBlank()) return false
        val letterCount = text.count { it.isLetter() }
        if (letterCount < 2) return false
        val words = text.lowercase().split(Regex("[^\\p{L}]+")).filter { it.isNotEmpty() }
        if (words.size >= 8) {
            val topShare = words.groupingBy { it }.eachCount().values.max()
                .toFloat() / words.size.toFloat()
            if (topShare >= 0.45f) return false
        }
        return if (sourceLang == SourceLang.LATIN) {
            latinLetterRatio(text) >= LATIN_LETTER_RATIO_THRESHOLD
        } else {
            letterRatio(text) >= LETTER_RATIO_THRESHOLD
        }
    }

    /** Öncelik sırası: MANUAL > ONNX BUBBLE > FREE_TEXT > MLKIT_RESCUE. */
    fun priorityRank(source: DetectionSource, type: BubbleType, isManual: Boolean, manualType: BubbleType?): Int =
        when {
            isManual || source == DetectionSource.MANUAL || manualType != null -> 5
            source == DetectionSource.ONNX && type == BubbleType.BUBBLE -> 4
            source == DetectionSource.ONNX_TEXT && type == BubbleType.BUBBLE -> 4
            source == DetectionSource.ONNX && type == BubbleType.FREE_TEXT -> 3
            type == BubbleType.FREE_TEXT && source != DetectionSource.MLKIT_RESCUE -> 3
            source == DetectionSource.MLKIT_RESCUE -> 1
            else -> 2
        }

    fun priorityRank(bubble: DetectedBubble): Int =
        priorityRank(bubble.detectionSource, bubble.effectiveType, bubble.isManual, bubble.manualType)

    /**
     * Çöp OCR metni: baloncuk metni değil, sembol/karışık-script uydurması
     * (ör. `3]" 二I ▲hIA-I`). Kısa gerçek tepkiler ("OK!", "NO?", "...M-ME??")
     * asla çöp sayılmaz.
     */
    fun isGarbageOcrText(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        val nonSpace = text.filterNot { it.isWhitespace() }
        if (nonSpace.length < 4) return false
        val letters = nonSpace.count { it.isLetter() }
        val letterRatio = letters.toFloat() / nonSpace.length.toFloat()
        val hasLatinWord = Regex("[A-Za-z]{3,}").containsMatchIn(text)
        val hasCjk = nonSpace.any { it.isCjkLike() }
        val hasLatin = nonSpace.any { it in 'A'..'Z' || it in 'a'..'z' }
        // Yalnız harf ve tipik baloncuk noktalaması: çöp değil.
        val punctuationLike = nonSpace.all { it.isLetter() || it in ".,!?'-’\"" }
        if (!punctuationLike && letterRatio < 0.45f && !hasLatinWord) return true
        if (hasCjk && hasLatin && letterRatio < 0.60f && !hasLatinWord) return true
        // Karışık script + sembol çöpü (ör. 3]\" 二I ▲hIA-I).
        if (hasCjk && hasLatin && nonSpace.any { !it.isLetterOrDigit() && it !in ".,!?'-’\"" }) {
            return true
        }
        return false
    }

    private fun Char.isCjkLike(): Boolean =
        code in 0x1100..0x11FF || code in 0x3040..0x30FF || code in 0x3130..0x318F ||
            code in 0x3400..0x9FFF || code in 0xAC00..0xD7AF

    /**
     * Arka plan dekoratif/tabela yazısı kararı (#50): kapalı baloncuk konturu
     * yoksa ve zemin gerçekten dokulu/renkli çizimse ya da küçük gürültü kutusu ise
     * yazı yok sayılır.
     */
    fun shouldIgnoreBackgroundText(
        hasBubbleRegion: Boolean,
        bgVariance: Float?,
        bgSaturation: Float?,
        boxWidth: Int,
        boxHeight: Int,
        bgLum: Float? = null,
        fgSaturation: Float? = null,
        pageWidthPx: Int = 0,
        maxLineHeightPx: Int = 0,
        isBubbleClass: Boolean = false,
    ): Boolean {
        if (hasBubbleRegion) {
            if (isBubbleClass) return false
            val dark = (bgLum ?: 255f) < 115f
            val smallPrint = pageWidthPx > 0 && maxLineHeightPx > 0 &&
                maxLineHeightPx.toFloat() < pageWidthPx * 0.022f
            val textured = (bgVariance ?: 0f) >= 20f
            return dark && smallPrint && textured
        }
        if ((boxWidth < 48 && boxHeight < 32) || (boxWidth.toLong() * boxHeight.toLong() < 1600L)) {
            return true
        }
        if (pageWidthPx > 0 &&
            boxWidth < pageWidthPx * 0.065f &&
            boxHeight < pageWidthPx * 0.065f
        ) {
            return true
        }
        val variance = bgVariance
        if (variance != null) {
            val saturation = bgSaturation ?: 0f
            if (variance >= 80f || (saturation >= 0.38f && variance >= 45f)) return true
        }
        // Düz koyu konuşma baloncuklarındaki (örn. siyah altıgen + kırmızı yazı, düşük varyans)
        // metinler korunur; yalnız dokulu zeminli veya küçük tek satır neon tabelalar elenir.
        val isFlatBubbleLike = isBubbleClass || ((variance ?: 999f) < 20f)
        if ((fgSaturation ?: 0f) >= 0.35f && !isFlatBubbleLike) {
            return true
        }
        val lum = bgLum
        if (lum != null && lum < 115f && pageWidthPx > 0 && maxLineHeightPx > 0 &&
            maxLineHeightPx.toFloat() < pageWidthPx * 0.022f && !isBubbleClass
        ) {
            return true
        }
        return false
    }
}

/**
 * Tire birleştirmeli kompakt alfanümerik normalizasyon:
 * küçük harf, tire ve diğer işaretler kaldırılır ("hello-world" ≈ "helloworld").
 */
object BubbleNormalizer {
    fun compact(text: String?): String {
        if (text.isNullOrBlank()) return ""
        return text.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }
    }

    /** İki metin iç içe eleme için aynı sayılır mı? */
    fun isNestedTextMatch(a: String?, b: String?): Boolean {
        val ca = compact(a)
        val cb = compact(b)
        if (ca.isEmpty() || cb.isEmpty()) return false
        if (ca == cb) return true
        val shorter = minOf(ca.length, cb.length)
        if (shorter < 3) return false
        return ca.contains(cb) || cb.contains(ca)
    }
}
