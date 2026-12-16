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
     * Dev panel-boyu çerçeve: sayfa alanının %45'inden büyük kutu birden
     * fazla konuşma baloncuğunu yutabilecek panel büyüklüğündedir.
     * Bu büyüklükteki kutu nested elemede diğerlerini yutmaz (tersi yönde
     * küçük kutular tarafından da bastırılmaz).
     */
    val GIANT_FRAME_AREA_FRACTION = 0.45f

    /** Kutu sayfa alanının bu oranından büyük mü? (saf hesap; birim test edilebilir) */
    fun isGiantFrame(box: com.example.panelceviri.domain.analysis.BubbleBox, pageWidth: Int, pageHeight: Int): Boolean {
        if (pageWidth <= 0 || pageHeight <= 0) return false
        val pageArea = pageWidth.toLong() * pageHeight.toLong()
        if (pageArea <= 0L) return false
        return box.area.toFloat() / pageArea.toFloat() > GIANT_FRAME_AREA_FRACTION
    }

    /**
     * İç içe kutu eleme: IoA ≥ 0.70 ise küçük kutu elenir. Metinler tire
     * birleştirmeli kompakt normalizasyonla karşılaştırılır; metin boşken
     * geometrik kapsama yeterli sayılır (algılama aşaması).
     *
     * Dev çerçeve koruması: sayfa alanının %45'inden büyük bir kutu, içindeki
     * normal boyutlu baloncukları yutmaz; tersine kendisi de küçük kutular
     * tarafından bastırılmaz. Sayfa boyutu bilinmiyorsa koruma uygulanmaz.
     */
    fun eliminateNested(
        boxes: List<DetectedBubble>,
        pageWidth: Int = 0,
        pageHeight: Int = 0,
    ): List<DetectedBubble> {
        val kept = mutableListOf<DetectedBubble>()
        for (candidate in sortedByPriority(boxes)) {
            val nested = kept.any { keeper ->
                if (keeper.pageIndex != candidate.pageIndex) return@any false
                if (pageWidth > 0 && pageHeight > 0 &&
                    (isGiantFrame(keeper.box, pageWidth, pageHeight) ||
                        isGiantFrame(candidate.box, pageWidth, pageHeight))
                ) {
                    return@any false
                }
                val ioa = keeper.box.intersectionOverSmallerArea(candidate.box)
                if (ioa < NESTED_CONTAINED_IOA) return@any false
                val textsMatch = BubbleNormalizer.isNestedTextMatch(keeper.ocrText, candidate.ocrText)
                val keeperBlank = keeper.ocrText.isNullOrBlank()
                val candidateBlank = candidate.ocrText.isNullOrBlank()
                // Boş metinli koruyucu, metinli adayı ezmez (kurtarma kutusu
                // başlık kutusu içinde yaşasın); metinsiz aday yine elenir.
                if (keeperBlank && !candidateBlank) return@any false
                textsMatch || candidateBlank
            }
            if (!nested) kept += candidate
        }
        return kept
    }

    fun postProcess(
        boxes: List<DetectedBubble>,
        pageWidth: Int = 0,
        pageHeight: Int = 0,
    ): List<DetectedBubble> =
        assignReadingOrder(eliminateNested(applyNms(boxes), pageWidth, pageHeight))

    /**
     * ONNX sınıf tercihi: sınıf-0 (bubble) kutusu içinde bir veya daha fazla
     * sınıf-1 (text_bubble) kutusu varsa dıştaki sınıf-0 atılır; sınıf-1 kutuları
     * sıkı metin kutusu olarak BUBBLE kalır ve `hasBubbleRegion=true` taşır.
     * Sınıf-1 içermeyen sınıf-0 kutusu korunur.
     *
     * [extraOf] ikinci değerden ONNX sınıf indeksini çözer (0/1/2; ONNX değilse null).
     */
    fun <T> preferTextBubbleRegions(
        candidates: List<Pair<DetectedBubble, T>>,
        classIndexOf: (T) -> Int?,
    ): List<Pair<DetectedBubble, T>> {
        val textBubbles = candidates
            .filter { classIndexOf(it.second) == 1 }
            .map { it.first }
        if (textBubbles.isEmpty()) return candidates
        return candidates.mapNotNull { (bubble, extra) ->
            val classIndex = classIndexOf(extra)
            if (classIndex == 0 && textBubbles.any { inner ->
                    bubble.box.intersectionOverSmallerArea(inner.box) >= NESTED_CONTAINED_IOA
                }
            ) {
                null
            } else if (classIndex == 1 && !bubble.hasBubbleRegion) {
                bubble.copy(hasBubbleRegion = true) to extra
            } else {
                bubble to extra
            }
        }
    }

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
