package com.example.panelceviri.domain.analysis

import kotlin.math.abs
import kotlin.math.max

/**
 * Ardışık iki sayfa arasındaki sınır birleştirme puanlaması.
 *
 * Seam-first: yalnız alt kutu sayfa alt kenarına, üst kutu sayfa üst kenarına
 * değiyorsa aday olur; SFX asla birleştirilmez. Çapraz türde
 * (BUBBLE ↔ FREE_TEXT) ve kurtarılmış kutularda genişlik oranı
 * `0.35..2.85` aralığında olmalıdır.
 */
object BoundaryStitchScorer {

    const val CROSS_WIDTH_MIN_RATIO = 0.35f
    const val CROSS_WIDTH_MAX_RATIO = 2.85f

    /** Pasife alma eşikleri. */
    const val PASSIVE_IOA = 0.35f
    const val PASSIVE_IOU = 0.25f

    data class StitchCandidate(
        val lower: DetectedBubble,
        val upper: DetectedBubble,
        val score: Float,
    )

    fun score(
        lower: DetectedBubble,
        upper: DetectedBubble,
        lowerPageHeight: Int,
        upperPageHeight: Int,
    ): Float? {
        if (upper.pageIndex != lower.pageIndex + 1) return null
        if (!lower.touchesBottom || !upper.touchesTop) return null
        if (lower.effectiveType == BubbleType.SFX || upper.effectiveType == BubbleType.SFX) return null

        val lowerTolerance = max(4, (lowerPageHeight * 0.02f).toInt())
        val upperTolerance = max(4, (upperPageHeight * 0.02f).toInt())
        if (lowerPageHeight > 0 && lower.box.bottom < lowerPageHeight - lowerTolerance) return null
        if (upperPageHeight > 0 && upper.box.top > upperTolerance) return null

        val minWidth = minOf(lower.box.width, upper.box.width)
        if (minWidth <= 0) return null
        val overlapRatio = lower.box.horizontalOverlapWith(upper.box).toFloat() / minWidth.toFloat()
        if (overlapRatio < 0.35f) return null

        val widthRatio = upper.box.width.toFloat() / lower.box.width.toFloat()
        val gateApplies =
            lower.effectiveType != upper.effectiveType ||
                lower.detectionSource == DetectionSource.MLKIT_RESCUE ||
                upper.detectionSource == DetectionSource.MLKIT_RESCUE
        if (gateApplies && (widthRatio < CROSS_WIDTH_MIN_RATIO || widthRatio > CROSS_WIDTH_MAX_RATIO)) {
            return null
        }

        val widthPenalty = abs(upper.box.width - lower.box.width).toFloat() /
            max(upper.box.width, lower.box.width).toFloat()
        val value = overlapRatio * (1f - widthPenalty * 0.5f)
        return value.coerceIn(0.01f, 1f)
    }

    /** Seam-first keşif: tüm aday çiftleri puanlar, her kutu en fazla bir kez kullanılır. */
    fun findPairs(
        bubbles: List<DetectedBubble>,
        pageHeights: Map<Int, Int>,
    ): List<StitchCandidate> {
        val candidates = mutableListOf<StitchCandidate>()
        val byPage = bubbles.groupBy { it.pageIndex }
        for ((pageIndex, lowers) in byPage) {
            val uppers = byPage[pageIndex + 1].orEmpty()
            if (uppers.isEmpty()) continue
            val lowerHeight = pageHeights[pageIndex] ?: 0
            val upperHeight = pageHeights[pageIndex + 1] ?: 0
            for (lower in lowers) {
                if (!lower.touchesBottom) continue
                for (upper in uppers) {
                    if (!upper.touchesTop) continue
                    val value = score(lower, upper, lowerHeight, upperHeight) ?: continue
                    candidates += StitchCandidate(lower, upper, value)
                }
            }
        }
        val used = mutableSetOf<String>()
        return candidates
            .sortedByDescending { it.score }
            .filter { candidate ->
                if (candidate.lower.id in used || candidate.upper.id in used) {
                    false
                } else {
                    used += candidate.lower.id
                    used += candidate.upper.id
                    true
                }
            }
    }

    /**
     * Kabul edilen bir dikiş kalıcılaştırıldığında pasife alınacak kutular:
     * parçaların kendisi (manuel değilse) ve parçalarla IoA ≥ 0.35 veya
     * IoU ≥ 0.25 örtüşen manuel olmayan kutular.
     */
    fun passiveBubbleIds(parts: List<DetectedBubble>, all: List<DetectedBubble>): Set<String> {
        val result = mutableSetOf<String>()
        for (bubble in all) {
            if (bubble.isManual) continue
            val isPart = parts.any { it.id == bubble.id }
            if (isPart) {
                result += bubble.id
                continue
            }
            val overlaps = parts.any { part ->
                part.pagePath == bubble.pagePath &&
                    part.pageIndex == bubble.pageIndex &&
                    (part.box.intersectionOverSmallerArea(bubble.box) >= PASSIVE_IOA ||
                        part.box.iouWith(bubble.box) >= PASSIVE_IOU)
            }
            if (overlaps) result += bubble.id
        }
        return result
    }
}
