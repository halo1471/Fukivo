package com.example.panelceviri.ml.detection.ascon

import com.example.panelceviri.domain.analysis.DetectionRegion
import com.example.panelceviri.domain.analysis.DetectionRegionKind
import kotlin.math.max

/**
 * Ascon sınıflarını (`bubble`, `text_bubble`, `text_free`) tek listeye indirger.
 *
 * - Bir `text_bubble`, bir `bubble` içinde >= %70 kapsanıyorsa (IoA), temizleme/
 *   OCR kutusu olarak dış siyah çerçeveyi de içine alan geniş `bubble` yerine
 *   sıkı iç `text_bubble` kutusu tercih edilir ve kapalı-baloncuk bilgisi
 *   (`enclosedByBubble`) korunur (Baş Mimar şartı 2: siyah oval çerçeve
 *   silinmez, kutu komşu baloncuğa taşmaz).
 * - Aksi hâlde bir `text_bubble`, bir `bubble` ile IoU >= 0.5 (veya bubble'ın
 *   %85'ini kapsıyorsa) yutulur; aksi halde ayrı anlatı kutusu olarak kalır.
 * - İki `bubble` IoU >= 0.6 ise birleşir (union + en yüksek skor).
 * - `text_free` yalnızca kullanıcı ayarı açıksa tutulur (varsayılan kapalı;
 *   "baloncuk dışı gereksiz algılama" şikâyeti).
 */
object BubbleTextReconciler {

    const val TEXT_INSIDE_IOU = 0.5f
    const val TEXT_CONTAINED_RATIO = 0.85f
    const val BUBBLE_MERGE_IOU = 0.6f

    /** Sıkı text_bubble tercih eşiği: text_bubble'ın bubble içinde kapsanma oranı. */
    const val TIGHT_PREFERENCE_IOA = 0.70f

    fun reconcile(
        regions: List<DetectionRegion>,
        includeTextFree: Boolean = false,
    ): List<DetectionRegion> {
        if (regions.isEmpty()) return emptyList()
        val sorted = regions.sortedByDescending { it.score }
        val bubbles = mutableListOf<DetectionRegion>()

        for (region in sorted) {
            if (region.kind != DetectionRegionKind.BUBBLE) continue
            val duplicate = bubbles.firstOrNull { existing ->
                existing.box.iouWith(region.box) >= BUBBLE_MERGE_IOU
            }
            if (duplicate == null) {
                bubbles += region
            } else {
                val index = bubbles.indexOf(duplicate)
                bubbles[index] = duplicate.copy(
                    box = duplicate.box.unionWith(region.box),
                    score = max(duplicate.score, region.score),
                )
            }
        }

        val consumedBubbles = mutableSetOf<Int>()
        val tightTexts = mutableListOf<DetectionRegion>()
        val separateTexts = mutableListOf<DetectionRegion>()
        for (region in sorted) {
            if (region.kind != DetectionRegionKind.TEXT_BUBBLE) continue
            val hostIndex = bubbles.indexOfFirst { bubble ->
                region.box.intersectionOverSmallerArea(bubble.box) >= TIGHT_PREFERENCE_IOA
            }
            if (hostIndex >= 0) {
                consumedBubbles += hostIndex
                tightTexts += region.copy(
                    enclosedByBubble = true,
                    score = max(region.score, bubbles[hostIndex].score),
                )
                continue
            }
            val swallowed = bubbles.any { bubble ->
                bubble.box.iouWith(region.box) >= TEXT_INSIDE_IOU ||
                    bubble.box.intersectionOverSmallerArea(region.box) >= TEXT_CONTAINED_RATIO
            }
            if (!swallowed) separateTexts += region
        }

        val textFree = if (includeTextFree) {
            sorted.filter { it.kind == DetectionRegionKind.TEXT_FREE }
        } else {
            emptyList()
        }

        val keptBubbles = bubbles.filterIndexed { index, _ -> index !in consumedBubbles }
        return keptBubbles.sortedByDescending { it.score } +
            tightTexts.sortedByDescending { it.score } +
            separateTexts.sortedByDescending { it.score } +
            textFree.sortedByDescending { it.score }
    }
}
