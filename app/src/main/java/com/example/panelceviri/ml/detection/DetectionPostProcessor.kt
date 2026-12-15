package com.example.panelceviri.ml.detection

import com.example.panelceviri.domain.analysis.BubbleNormalizer
import com.example.panelceviri.domain.analysis.DetectedBubble
import com.example.panelceviri.domain.analysis.DetectionPolicy
import kotlin.math.abs

/**
 * NMS, iç içe kutu eleme (`nested_contained`, IoA ≥ 0.70) ve okuma sırası.
 * Öncelik: MANUAL > ONNX BUBBLE > FREE_TEXT > MLKIT_RESCUE.
 */
object DetectionPostProcessor {

    const val NMS_IOU_THRESHOLD = 0.5f
    const val NESTED_CONTAINED_IOA = 0.70f

    private fun sortedByPriority(boxes: List<DetectedBubble>): List<DetectedBubble> =
        boxes.sortedWith(
            compareByDescending<DetectedBubble> { DetectionPolicy.priorityRank(it) }
                .thenByDescending { it.score }
                .thenByDescending { it.box.area },
        )

    /** Aynı sayfadaki kutular arasında standart NMS. */
    fun applyNms(boxes: List<DetectedBubble>, iouThreshold: Float = NMS_IOU_THRESHOLD): List<DetectedBubble> {
        val kept = mutableListOf<DetectedBubble>()
        for (candidate in sortedByPriority(boxes)) {
            val suppressed = candidate.pageIndex.let { page ->
                kept.any { it.pageIndex == page && it.box.iouWith(candidate.box) >= iouThreshold }
            }
            if (!suppressed) kept += candidate
        }
        return kept
    }

    /**
     * İç içe kutu eleme: IoA ≥ 0.70 ise küçük kutu elenir. Metinler tire
     * birleştirmeli kompakt normalizasyonla karşılaştırılır; metin boşken
     * geometrik kapsama yeterli sayılır (algılama aşaması).
     */
    fun eliminateNested(boxes: List<DetectedBubble>): List<DetectedBubble> {
        val kept = mutableListOf<DetectedBubble>()
        for (candidate in sortedByPriority(boxes)) {
            val nested = kept.any { keeper ->
                if (keeper.pageIndex != candidate.pageIndex) return@any false
                val ioa = keeper.box.intersectionOverSmallerArea(candidate.box)
                if (ioa < NESTED_CONTAINED_IOA) return@any false
                val textsMatch = BubbleNormalizer.isNestedTextMatch(keeper.ocrText, candidate.ocrText)
                val eitherBlank = keeper.ocrText.isNullOrBlank() || candidate.ocrText.isNullOrBlank()
                textsMatch || eitherBlank
            }
            if (!nested) kept += candidate
        }
        return kept
    }

    fun postProcess(boxes: List<DetectedBubble>): List<DetectedBubble> =
        assignReadingOrder(eliminateNested(applyNms(boxes)))

    /**
     * Okuma sırası: satır toleransı içinde üst→alt, satır içinde sol→sağ.
     * Sonuç sayfa içinde 1'den başlayan sıra numarasıyla döner.
     */
    fun assignReadingOrder(boxes: List<DetectedBubble>): List<DetectedBubble> {
        if (boxes.isEmpty()) return boxes
        val sorted = boxes.sortedWith(compareBy({ it.box.top }, { it.box.left }))
        val rows = mutableListOf<MutableList<DetectedBubble>>()
        for (box in sorted) {
            val row = rows.lastOrNull()
            if (row != null) {
                val rowCenter = row.map { it.box.centerY }.average().toFloat()
                val tolerance = maxOf(20f, box.box.height * 0.6f)
                if (abs(box.box.centerY - rowCenter) <= tolerance) {
                    row += box
                    continue
                }
            }
            rows += mutableListOf(box)
        }
        val ordered = rows.flatMap { row -> row.sortedBy { it.box.left } }
        return ordered.mapIndexed { index, bubble -> bubble.copy(readingOrder = index + 1) }
    }
}
