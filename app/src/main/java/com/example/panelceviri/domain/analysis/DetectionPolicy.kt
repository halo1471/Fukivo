package com.example.panelceviri.domain.analysis

import java.util.Locale

/** Çift eşik ve MLKIT_RESCUE kapıları. */
object DetectionPolicy {
    const val PRIMARY_CONFIDENCE = 0.40f
    const val RESCUE_CONFIDENCE = 0.20f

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
     * Baloncuk içindeki ML Kit ipucu kutularını dikey boşluğa göre gruplar:
     * yakın satırlar tek grup (tek lob), büyük boşluk yeni grup (yeni lob).
     * Dönen kutular grup birleşimleridir, okuma sırasındadır.
     */
    fun groupHintBoxes(boxes: List<BubbleBox>): List<BubbleBox> {
        if (boxes.isEmpty()) return emptyList()
        val sorted = boxes.sortedWith(compareBy({ it.top }, { it.left }))
        val groups = mutableListOf<BubbleBox>()
        var current = sorted[0]
        var lastHeight = sorted[0].height
        for (box in sorted.drop(1)) {
            val gap = box.top - current.bottom
            // Eşik birleşimin boyuna değil son bloğun boyuna bakar: küçük baskı
            // satırları büyüdükçe eşiği şişirip baloncuk metnini yutmasın.
            val threshold = maxOf(20, lastHeight)
            if (gap <= threshold) {
                current = current.unionWith(box)
            } else {
                groups += current
                current = box
            }
            lastHeight = box.height
        }
        groups += current
        return groups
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

    /** Kurtarma metni yeterince harf içeriyor mu? Latin modunda Latin oranı zorunlu. */
    fun isRescueTextPlausible(text: String?, sourceLang: SourceLang): Boolean {
        if (text.isNullOrBlank()) return false
        // Tek token'ın egemen olduğu çöp metin (örn. "çay çay çay...") elenir.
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
     * Arka plan dekoratif/tabela yazısı kararı (#50): kapalı baloncuk konturu
     * yoksa ve zemin gerçekten dokulu/renkli çizimse (ya da çok küçük gürültü
     * kutusu ise) yazı yok sayılır. Düz zeminli gerçek yazılar asla elenmez:
     * güvenli eşikler varyans >= 80 veya (doygunluk >= 0.38 ve varyans >= 45).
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
    ): Boolean {
        // Kontur doğrulansa bile koyu zeminde yüksek doygunluklu glif neon
        // tabela yazısıdır; koyu zeminde küçük baskı da öyledir. Açık zeminde
        // renkli balonluk metni korunur.
        if (hasBubbleRegion) {
            val dark = (bgLum ?: 255f) < 115f
            val smallPrint = pageWidthPx > 0 && maxLineHeightPx > 0 &&
                maxLineHeightPx.toFloat() < pageWidthPx * 0.022f
            return dark && ((fgSaturation ?: 0f) >= 0.35f || smallPrint)
        }
        if (boxWidth < 48 && boxHeight < 20) return true
        val variance = bgVariance
        if (variance != null) {
            val saturation = bgSaturation ?: 0f
            if (variance >= 80f || (saturation >= 0.38f && variance >= 45f)) return true
        }
        // Neon/renkli tabela harfleri: glif doygunluğu yüksek.
        if ((fgSaturation ?: 0f) >= 0.35f) return true
        // Koyu düz zemin üzerinde küçük arka plan yazısı (kafe menüsü gibi):
        // satır yüksekliği sayfa genişliğinin %2,2'sinden küçükse dekor sayılır.
        // Sayfa 17 kartvizit ana metinleri daha büyük olduğu için elenmez.
        val lum = bgLum
        if (lum != null && lum < 115f && pageWidthPx > 0 && maxLineHeightPx > 0 &&
            maxLineHeightPx.toFloat() < pageWidthPx * 0.022f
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
