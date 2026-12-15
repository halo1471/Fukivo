package com.example.panelceviri.ml.ocr.paddle

import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.ml.detection.SimpleLineGrouper
import kotlin.math.max

/**
 * Paddle satırlarının baloncuk içi okuma sırası ve birleştirme kuralları
 * (Aşama 13.2, saf Kotlin).
 *
 * Kritik kural: çok satırlı Ascon baloncuk kırpıntısı doğrudan Rec'e
 * verilmez (yükseklik 48'e sıkışır). Önce Paddle Det baloncuk içindeki tek
 * satırları bulur; satırlar okuma sırasıyla (y artan, aynı satırda x artan)
 * dizilir, Rec batch-8 ile okunur ve `\n` ile birleştirilir.
 */
object PaddleLineOrdering {

    /** Kutuları okuma sırasına dizer: y artan, aynı satır bandında x artan. */
    fun readingOrder(boxes: List<BubbleBox>): List<BubbleBox> =
        SimpleLineGrouper.readingOrder(boxes)

    /** Okuma sırasındaki indisleri döndürür; skor/eşleşme korunur. */
    fun readingOrderIndices(boxes: List<BubbleBox>): List<Int> {
        if (boxes.size < 2) return boxes.indices.toList()
        val heights = boxes.map { it.height }.sorted()
        val tolerance = max(2, heights[heights.size / 2] / 2)
        return boxes.indices.sortedWith(
            compareBy({ boxes[it].top / tolerance }, { boxes[it].left }),
        )
    }

    /** Boş metinleri atarak satırları `\n` ile birleştirir. */
    fun joinTexts(texts: List<String>): String =
        texts.map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
}

/** Rec çıkarımında batch parçalama (saf Kotlin). */
object PaddleRecBatch {

    const val BATCH_SIZE = 8

    fun <T> chunks(items: List<T>, size: Int = BATCH_SIZE): List<List<T>> {
        if (items.isEmpty()) return emptyList()
        val effective = size.coerceAtLeast(1)
        return items.chunked(effective)
    }

    /** Batch girdisinin ortak genişliği (her satır kendi oranında, sağdan 0 dolgulu). */
    fun batchWidth(widths: List<Int>): Int =
        widths.maxOrNull()?.coerceAtLeast(PaddlePreprocess.REC_MIN_WIDTH) ?: PaddlePreprocess.REC_MIN_WIDTH
}
