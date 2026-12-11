package com.example.panelceviri.ml.detection

import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.DetectedBubble
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** OCR sızıntı korumaları: padding komşu sınırı, dilim kenar bandı. */
object BubbleLeakGuard {

    /** Padding oranı: kutu genişliği/yüksekliğinin %8'i. */
    const val PADDING_FRACTION = 0.08f

    /**
     * %8 padding'i komşu kutu sınırında keser ve sayfa sınırına kenetler.
     * OCR kırpması bu fonksiyonla genişletilir; komşu baloncuğun metni
     * bu kutunun OCR'ına sızamaz.
     */
    fun clampPaddingAgainstNeighbors(
        target: BubbleBox,
        neighbors: List<BubbleBox>,
        pageWidth: Int,
        pageHeight: Int,
        paddingFraction: Float = PADDING_FRACTION,
    ): BubbleBox {
        var left = target.left - (target.width * paddingFraction).roundToInt()
        var top = target.top - (target.height * paddingFraction).roundToInt()
        var right = target.right + (target.width * paddingFraction).roundToInt()
        var bottom = target.bottom + (target.height * paddingFraction).roundToInt()

        for (neighbor in neighbors) {
            if (neighbor == target) continue
            // Yatayda komşu ise sol/sağ kenarı komşu sınırında kes.
            val overlapsY = top < neighbor.bottom && bottom > neighbor.top
            if (overlapsY && neighbor.left >= target.centerX) {
                right = min(right, neighbor.left)
            }
            if (overlapsY && neighbor.right <= target.centerX) {
                left = max(left, neighbor.right)
            }
            // Dikeyde komşu ise üst/alt kenarı komşu sınırında kes.
            val overlapsX = left < neighbor.right && right > neighbor.left
            if (overlapsX && neighbor.top >= target.centerY) {
                bottom = min(bottom, neighbor.top)
            }
            if (overlapsX && neighbor.bottom <= target.centerY) {
                top = max(top, neighbor.bottom)
            }
        }
        return BubbleBox.of(left, top, right, bottom).clampTo(pageWidth, pageHeight)
    }

    fun edgeBandPx(pageHeight: Int): Int = max(4, (pageHeight * 0.005f).roundToInt())

    /**
     * Dilim kenar bandına sızan ince şeritleri eler: iç dilim kenarına değen
     * ve bant yüksekliğinden ince kutular kesilmiş parça artığı sayılır.
     */
    fun filterEdgeBandLeaks(boxes: List<DetectedBubble>, pageHeight: Int): List<DetectedBubble> {
        val band = edgeBandPx(pageHeight)
        return boxes.filter { bubble ->
            !(bubble.touchesInternalEdge && bubble.box.height <= band)
        }
    }

    fun isEdgeBandLeak(bubble: DetectedBubble, pageHeight: Int): Boolean =
        bubble.touchesInternalEdge && bubble.box.height <= edgeBandPx(pageHeight)
}
