package com.example.panelceviri.ml.detection

import com.example.panelceviri.domain.analysis.BubbleBox
import kotlin.math.max
import kotlin.math.min

/** ML Kit satırı (dilim/sayfa koordinatında). */
data class TextLineBox(
    val text: String,
    val box: BubbleBox,
    val angleDeg: Float = 0f,
)

/** Birleştirilmiş metin bloğu. */
data class MergedTextBlock(
    val box: BubbleBox,
    val text: String,
    val maxAngleDeg: Float,
    val maxLineHeightPx: Int,
    val lines: List<TextLineBox>,
)

/**
 * Yedek (ML Kit) dedektörün satır birleştiricisi.
 *
 * Birleştirme eşiği sayfa yüksekliği değil blok `avgLineHeight`tır:
 * `dy <= 1.45 * avgH`. Ayrıca arka plan parlaklığına duyarlı sürekli
 * çizgi bariyeri (tam genişlik beyaz çizgi) birleştirmeyi keser.
 */
object BlockMerger {

    /** Satırlar arası dikey boşluk bu çarpandan küçükse birleştirilir. */
    const val LINE_GAP_FACTOR = 1.45f

    fun merge(lines: List<TextLineBox>, barrierY: List<Int> = emptyList()): List<MergedTextBlock> {
        if (lines.isEmpty()) return emptyList()
        val sorted = lines.sortedWith(compareBy({ it.box.top }, { it.box.left }))
        val avgLineHeight = sorted.map { it.box.height }.average().toFloat().coerceAtLeast(1f)
        val gapThreshold = LINE_GAP_FACTOR * avgLineHeight
        val barriers = barrierY.sorted()

        val blocks = mutableListOf<MergedTextBlock>()
        var current: MutableList<TextLineBox> = mutableListOf(sorted.first())

        fun flush() {
            if (current.isEmpty()) return
            val box = current.fold(current.first().box) { acc, line -> acc.unionWith(line.box) }
            blocks += MergedTextBlock(
                box = box,
                text = current.joinToString("\n") { it.text.trim() }.trim(),
                maxAngleDeg = current.maxOfOrNull { it.angleDeg } ?: 0f,
                maxLineHeightPx = current.maxOf { it.box.height },
                lines = current.toList(),
            )
            current = mutableListOf()
        }

        for (line in sorted.drop(1)) {
            val last = current.last()
            val dy = (line.box.top - last.box.bottom).toFloat()
            val crossesBarrier = barriers.any { it > last.box.bottom && it < line.box.top }
            val minWidth = min(last.box.width, line.box.width).coerceAtLeast(1)
            val overlapRatio = last.box.horizontalOverlapWith(line.box).toFloat() / minWidth.toFloat()
            val sameColumn = overlapRatio >= 0.25f || max(line.box.left, last.box.left) <= min(line.box.right, last.box.right)
            if (dy <= gapThreshold && !crossesBarrier && sameColumn) {
                current += line
            } else {
                flush()
                current = mutableListOf(line)
            }
        }
        flush()
        return blocks
    }
}
