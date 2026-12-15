package com.example.panelceviri.ml.detection

import com.example.panelceviri.domain.analysis.BubbleBox
import kotlin.math.max
import kotlin.math.min

/**
 * PaddleOCR satır gruplayıcı (Aşama 13, saf Kotlin).
 *
 * ML Kit'in `textBlock` sinyali olmadığı için satırlar geometriyle gruplanır:
 * yatay örtüşme >= %50 (küçük genişliğe göre) **veya** küçük satırın merkezi
 * büyük satırın aralığında; dikey boşluk <= 1.6 × medyan satır yüksekliği;
 * ışın bariyeri yok ve zeminler uyumlu. Aynı blok kimliği gibi bir muafiyet
 * **yoktur** — neon tabela ile baloncuk asla birleşmez.
 */
object SimpleLineGrouper {

    const val OVERLAP_RATIO = 0.5f
    const val GAP_FACTOR = 1.6f
    /** Negatif dy (satırlar üst üste biniyorsa) bu orana kadar kabul edilir. */
    const val MAX_OVERLAP_FACTOR = 0.8f

    fun group(
        lines: List<TextLineBox>,
        barrierBetween: (TextLineBox, TextLineBox) -> Boolean = { _, _ -> false },
    ): List<MergedTextBlock> {
        if (lines.isEmpty()) return emptyList()
        val sorted = lines.sortedWith(compareBy({ it.box.top }, { it.box.left }))
        val medianHeight = median(sorted.map { it.box.height })
        if (medianHeight <= 0f) return emptyList()

        val blocks = mutableListOf<MergedTextBlock>()
        var current = mutableListOf(sorted.first())

        fun flush() {
            if (current.isEmpty()) return
            val box = current.drop(1).fold(current.first().box) { acc, line -> acc.unionWith(line.box) }
            blocks += MergedTextBlock(
                box = box,
                text = current.joinToString("\n") { it.text.trim() }.trim(),
                maxAngleDeg = current.maxOfOrNull { it.angleDeg } ?: 0f,
                maxLineHeightPx = current.maxOf { it.box.height },
                lines = current.toList(),
                bgLum = current.mapNotNull { it.bgLum }.takeIf { it.isNotEmpty() }?.average()?.toFloat(),
                bgVariance = current.mapNotNull { it.bgVariance }.takeIf { it.isNotEmpty() }?.average()
                    ?.toFloat(),
                bgSaturation = current.mapNotNull { it.bgSaturation }.takeIf { it.isNotEmpty() }
                    ?.average()?.toFloat(),
                fgSaturation = current.mapNotNull { it.fgSaturation }.takeIf { it.isNotEmpty() }
                    ?.average()?.toFloat(),
            )
            current = mutableListOf()
        }

        for (line in sorted.drop(1)) {
            val last = current.last()
            if (shouldJoin(last, line, medianHeight, barrierBetween)) {
                current += line
            } else {
                flush()
                current = mutableListOf(line)
            }
        }
        flush()
        return blocks
    }

    fun shouldJoin(
        upper: TextLineBox,
        lower: TextLineBox,
        medianHeight: Float,
        barrierBetween: (TextLineBox, TextLineBox) -> Boolean = { _, _ -> false },
    ): Boolean {
        if (barrierBetween(upper, lower)) return false
        if (BlockMerger.hasIncompatibleBackgrounds(upper, lower)) return false
        val dy = (lower.box.top - upper.box.bottom).toFloat()
        if (dy > GAP_FACTOR * medianHeight) return false
        if (dy < -MAX_OVERLAP_FACTOR * medianHeight) return false
        val minWidth = min(upper.box.width, lower.box.width).coerceAtLeast(1)
        val overlapRatio =
            upper.box.horizontalOverlapWith(lower.box).toFloat() / minWidth.toFloat()
        if (overlapRatio >= OVERLAP_RATIO) return true
        val (small, large) = if (upper.box.width <= lower.box.width) upper to lower else lower to upper
        return small.box.centerX >= large.box.left && small.box.centerX <= large.box.right
    }

    private fun median(values: List<Int>): Float {
        if (values.isEmpty()) return 0f
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 0) {
            (sorted[middle - 1] + sorted[middle]) / 2f
        } else {
            sorted[middle].toFloat()
        }
    }

    /** Satırları okuma sırasına dizer: y artan, aynı satırda x artan. */
    fun readingOrder(boxes: List<BubbleBox>): List<BubbleBox> {
        if (boxes.size < 2) return boxes
        val heights = boxes.map { it.height }.sorted()
        val tolerance = max(2, heights[heights.size / 2] / 2)
        return boxes.sortedWith(compareBy({ it.top / tolerance }, { it.left }))
    }
}
