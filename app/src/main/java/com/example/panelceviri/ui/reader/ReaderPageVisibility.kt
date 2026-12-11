package com.example.panelceviri.ui.reader

import kotlin.math.max
import kotlin.math.min

/** LazyColumn'da görünen tek öğenin görünür aralığı (piksel). */
data class VisiblePageSpan(
    val position: Int,
    val offset: Int,
    val size: Int,
)

/**
 * Ekranı en çok kaplayan sayfayı seçer.
 *
 * Webtoon/şerit modunda `firstVisibleItemIndex` bir önceki sayfanın alt
 * ucunda kalabildiği için "bu sayfayı analiz et" bu çözümü kullanır.
 */
object ReaderPageVisibility {

    fun visibleHeight(span: VisiblePageSpan, viewportHeight: Int): Int {
        if (viewportHeight <= 0 || span.size <= 0) return 0
        val visibleTop = max(span.offset, 0)
        val visibleBottom = min(span.offset + span.size, viewportHeight)
        return max(0, visibleBottom - visibleTop)
    }

    fun resolveMostVisiblePageIndex(
        spans: List<VisiblePageSpan>,
        viewportHeight: Int,
        fallbackPosition: Int = 0,
    ): Int {
        if (spans.isEmpty() || viewportHeight <= 0) return fallbackPosition
        return spans.maxByOrNull { visibleHeight(it, viewportHeight) }?.position ?: fallbackPosition
    }
}
