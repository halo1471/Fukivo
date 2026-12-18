package com.example.panelceviri.ml.detection

import com.example.panelceviri.domain.analysis.BubbleNormalizer
import com.example.panelceviri.domain.analysis.BubbleBox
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

    /**
     * Salt-okuma teşhis kancası. Varsayılan `null`: hiçbir maliyet yok ve
     * algoritmanın dönüş değeri gözlemciden etkilenmez.
     */
    data class StageTrace(
        val stage: String,
        val action: String,
        val candidateId: String,
        val candidateBox: BubbleBox,
        val againstId: String? = null,
        val againstBox: BubbleBox? = null,
        val iou: Float? = null,
        val ioa: Float? = null,
        val candidatePriority: Int = 0,
        val againstPriority: Int = 0,
        val reason: String? = null,
        val extra: Map<String, Any?> = emptyMap(),
    )

    fun interface StageTraceObserver {
        fun onStageTrace(trace: StageTrace)
    }

    private fun sortedByPriority(boxes: List<DetectedBubble>): List<DetectedBubble> =
        boxes.sortedWith(
            compareByDescending<DetectedBubble> { DetectionPolicy.priorityRank(it) }
                .thenBy { it.touchesInternalEdge }
                .thenByDescending { it.score }
                .thenByDescending { it.box.area },
        )

    /** Aynı sayfadaki kutular arasında standart NMS. */
    fun applyNms(
        boxes: List<DetectedBubble>,
        iouThreshold: Float = NMS_IOU_THRESHOLD,
        observer: StageTraceObserver? = null,
    ): List<DetectedBubble> {
        val kept = mutableListOf<DetectedBubble>()
        for (candidate in sortedByPriority(boxes)) {
            var suppressor: DetectedBubble? = null
            val suppressed = candidate.pageIndex.let { page ->
                suppressor = kept.firstOrNull {
                    it.pageIndex == page && it.box.iouWith(candidate.box) >= iouThreshold
                }
                suppressor != null
            }
            observer?.onStageTrace(
                StageTrace(
                    stage = "nms",
                    action = if (suppressed) "eliminated" else "kept",
                    candidateId = candidate.id,
                    candidateBox = candidate.box,
                    againstId = suppressor?.id,
                    againstBox = suppressor?.box,
                    iou = suppressor?.let { candidate.box.iouWith(it.box) },
                    candidatePriority = DetectionPolicy.priorityRank(candidate),
                    againstPriority = suppressor?.let { DetectionPolicy.priorityRank(it) } ?: 0,
                    reason = if (suppressed) "nms_iou" else null,
                ),
            )
            if (!suppressed) kept += candidate
        }
        return kept
    }

    val GIANT_FRAME_AREA_FRACTION = 0.45f

    /** Kutu sayfa alanının bu oranından büyük mü? (saf hesap; birim test edilebilir) */
    fun isGiantFrame(box: com.example.panelceviri.domain.analysis.BubbleBox, pageWidth: Int, pageHeight: Int): Boolean {
        if (pageWidth <= 0 || pageHeight <= 0) return false
        val pageArea = pageWidth.toLong() * pageHeight.toLong()
        if (pageArea <= 0L) return false
        return box.area.toFloat() / pageArea.toFloat() > GIANT_FRAME_AREA_FRACTION
    }

    fun eliminateNested(
        boxes: List<DetectedBubble>,
        pageWidth: Int = 0,
        pageHeight: Int = 0,
        observer: StageTraceObserver? = null,
    ): List<DetectedBubble> {
        val kept = mutableListOf<DetectedBubble>()
        for (candidate in sortedByPriority(boxes)) {
            var nestedBy: DetectedBubble? = null
            var nestedReason: String? = null
            var nestedIoa = 0f
            var giantExempt = false
            val nested = kept.any { keeper ->
                if (keeper.pageIndex != candidate.pageIndex) return@any false
                if (pageWidth > 0 && pageHeight > 0 &&
                    (isGiantFrame(keeper.box, pageWidth, pageHeight) ||
                        isGiantFrame(candidate.box, pageWidth, pageHeight))
                ) {
                    if (keeper.box.intersectionOverSmallerArea(candidate.box) >= NESTED_CONTAINED_IOA) {
                        giantExempt = true
                    }
                    return@any false
                }
                val ioa = keeper.box.intersectionOverSmallerArea(candidate.box)
                if (ioa < NESTED_CONTAINED_IOA) return@any false
                val textsMatch = BubbleNormalizer.isNestedTextMatch(keeper.ocrText, candidate.ocrText)
                val keeperBlank = keeper.ocrText.isNullOrBlank()
                val candidateBlank = candidate.ocrText.isNullOrBlank()
                if (keeperBlank && !candidateBlank) return@any false
                val matched = textsMatch || candidateBlank
                if (matched) {
                    nestedBy = keeper
                    nestedIoa = ioa
                    nestedReason = if (textsMatch) "nested_texts_match" else "nested_candidate_blank"
                }
                matched
            }
            observer?.onStageTrace(
                StageTrace(
                    stage = "nested",
                    action = if (nested) "eliminated" else "kept",
                    candidateId = candidate.id,
                    candidateBox = candidate.box,
                    againstId = nestedBy?.id,
                    againstBox = nestedBy?.box,
                    ioa = nestedBy?.let { nestedIoa },
                    candidatePriority = DetectionPolicy.priorityRank(candidate),
                    againstPriority = nestedBy?.let { DetectionPolicy.priorityRank(it) } ?: 0,
                    reason = when {
                        nested -> nestedReason
                        giantExempt -> "giant_frame_exempt"
                        else -> null
                    },
                    extra = mapOf(
                        "candidateText" to candidate.ocrText,
                        "keeperText" to nestedBy?.ocrText,
                    ),
                ),
            )
            if (!nested) kept += candidate
        }
        return kept
    }

    fun postProcess(
        boxes: List<DetectedBubble>,
        pageWidth: Int = 0,
        pageHeight: Int = 0,
        observer: StageTraceObserver? = null,
    ): List<DetectedBubble> =
        assignReadingOrder(eliminateNested(applyNms(boxes, observer = observer), pageWidth, pageHeight, observer))
            .also { ordered ->
                observer?.onStageTrace(
                    StageTrace(
                        stage = "reading_order",
                        action = "output",
                        candidateId = "",
                        candidateBox = BubbleBox(0, 0, 0, 0),
                        extra = mapOf(
                            "order" to ordered.map { bubble ->
                                mapOf(
                                    "id" to bubble.id,
                                    "readingOrder" to bubble.readingOrder,
                                    "box" to bubble.box,
                                    "type" to bubble.effectiveType.name,
                                )
                            },
                        ),
                    ),
                )
            }

    /**
     * ONNX sınıf tercihi: sınıf-0 (bubble) kutusu içinde bir veya daha fazla
     * sınıf-1 (text_bubble) kutusu varsa dıştaki sınıf-0 atılır; sınıf-1 kutuları
     * sıkı metin kutusu olarak BUBBLE kalır ve `hasBubbleRegion=true` taşır.
     *
     * Ek koruma (tek baloncuk bölünmesi önlemi): Aynı sınıf-0 baloncuğunun içinde
     * dikeyde yakın ve yatayda aynı sütunda hizalı birden fazla sınıf-1 parçası
     * varsa (ör. paragraf boşluğundan bölünmüş tek baloncuk), bunlar tek bir
     * sınıf-1 metin kutusunda birleştirilir. Çapraz/çift loblu baloncuklar
     * yatayda hizalı olmadığından ayrı kalır.
     */
    fun <T> preferTextBubbleRegions(
        candidates: List<Pair<DetectedBubble, T>>,
        observer: StageTraceObserver? = null,
        classIndexOf: (T) -> Int?,
    ): List<Pair<DetectedBubble, T>> {
        val class0Parents = candidates
            .filter { classIndexOf(it.second) == 0 }
            .map { it.first }
        val indexedClass1 = candidates.withIndex()
            .filter { classIndexOf(it.value.second) == 1 }

        if (indexedClass1.isEmpty()) return candidates

        val consumedClass1 = HashSet<Int>()
        val mergedClass1Results = mutableListOf<Pair<DetectedBubble, T>>()

        for (parent in class0Parents.sortedBy { it.box.area }) {
            val inside = indexedClass1.filter { (idx, pair) ->
                idx !in consumedClass1 &&
                    parent.box.intersectionOverSmallerArea(pair.first.box) >= NESTED_CONTAINED_IOA
            }
            if (inside.isNotEmpty()) {
                observer?.onStageTrace(
                    StageTrace(
                        stage = "prefer_text_regions",
                        action = "class0_considered",
                        candidateId = parent.id,
                        candidateBox = parent.box,
                        candidatePriority = DetectionPolicy.priorityRank(parent),
                        reason = if (inside.size < 2) "inside_class1_below_merge_min" else null,
                        extra = mapOf(
                            "class0Score" to parent.score,
                            "insideClass1" to inside.map { (_, pair) ->
                                mapOf(
                                    "id" to pair.first.id,
                                    "box" to pair.first.box,
                                    "ioa" to parent.box.intersectionOverSmallerArea(pair.first.box),
                                    "score" to pair.first.score,
                                )
                            },
                        ),
                    ),
                )
            }
            if (inside.size < 2) continue

            val sortedInside = inside.sortedWith(
                compareBy<IndexedValue<Pair<DetectedBubble, T>>> { it.value.first.box.top }
                    .thenBy { it.value.first.box.left },
            )
            val clusters = mutableListOf<MutableList<IndexedValue<Pair<DetectedBubble, T>>>>()
            for (item in sortedInside) {
                val itemBox = item.value.first.box
                val targetCluster = clusters.firstOrNull { cluster ->
                    cluster.any { member ->
                        val mBox = member.value.first.box
                        val isDuplicate = mBox.iouWith(itemBox) >= NMS_IOU_THRESHOLD ||
                            mBox.intersectionOverSmallerArea(itemBox) >= NESTED_CONTAINED_IOA
                        if (isDuplicate) return@any true

                        val overlapX = (minOf(mBox.right, itemBox.right) -
                            maxOf(mBox.left, itemBox.left)).coerceAtLeast(0)
                        val minW = minOf(mBox.width, itemBox.width).coerceAtLeast(1)
                        val horizOverlap = overlapX.toFloat() / minW.toFloat()
                        val centerDiff = abs(mBox.centerX - itemBox.centerX)
                        val horizontallyAligned = horizOverlap >= 0.45f ||
                            centerDiff <= parent.box.width * 0.16f

                        val verticalGap = maxOf(itemBox.top - mBox.bottom, mBox.top - itemBox.bottom)
                        val maxGap = maxOf(28, (parent.box.height * 0.22f).toInt())
                        horizontallyAligned && verticalGap <= maxGap
                    }
                }
                if (targetCluster != null) {
                    targetCluster += item
                } else {
                    clusters += mutableListOf(item)
                }
            }

            for (cluster in clusters) {
                if (cluster.size < 2) continue
                val uniqueFragments = mutableListOf<Pair<DetectedBubble, T>>()
                val sortedCluster = cluster.map { it.value }.sortedWith(
                    compareBy<Pair<DetectedBubble, T>> { it.first.touchesInternalEdge }
                        .thenByDescending { it.first.score },
                )
                for (frag in sortedCluster) {
                    val dup = uniqueFragments.any { existing ->
                        existing.first.box.iouWith(frag.first.box) >= NMS_IOU_THRESHOLD ||
                            existing.first.box.intersectionOverSmallerArea(frag.first.box) >= NESTED_CONTAINED_IOA
                    }
                    if (!dup) uniqueFragments += frag
                }
                if (uniqueFragments.size >= 2) {
                    val best = uniqueFragments.first()
                    var combinedBox = best.first.box
                    var bestScore = best.first.score
                    for (frag in uniqueFragments.drop(1)) {
                        combinedBox = combinedBox.unionWith(frag.first.box)
                        bestScore = maxOf(bestScore, frag.first.score)
                    }
                    mergedClass1Results += best.first.copy(
                        box = combinedBox,
                        score = bestScore,
                        hasBubbleRegion = true,
                    ) to best.second
                    observer?.onStageTrace(
                        StageTrace(
                            stage = "prefer_text_regions",
                            action = "class1_cluster_merged",
                            candidateId = best.first.id,
                            candidateBox = combinedBox,
                            againstId = parent.id,
                            againstBox = parent.box,
                            candidatePriority = DetectionPolicy.priorityRank(best.first),
                            againstPriority = DetectionPolicy.priorityRank(parent),
                            reason = "horizontally_aligned_cluster",
                            extra = mapOf(
                                "memberIds" to uniqueFragments.map { it.first.id },
                                "memberBoxes" to uniqueFragments.map { it.first.box },
                                "mergedScore" to bestScore,
                            ),
                        ),
                    )
                    cluster.forEach { consumedClass1 += it.index }
                }
            }
        }

        val textBubbles = indexedClass1.map { it.value.first } + mergedClass1Results.map { it.first }
        val output = mutableListOf<Pair<DetectedBubble, T>>()
        candidates.forEachIndexed { idx, (bubble, extra) ->
            if (idx in consumedClass1) return@forEachIndexed
            val classIndex = classIndexOf(extra)
            if (classIndex == 0 && textBubbles.any { inner ->
                    bubble.box.intersectionOverSmallerArea(inner.box) >= NESTED_CONTAINED_IOA
                }
            ) {
                val inner = textBubbles.first {
                    bubble.box.intersectionOverSmallerArea(it.box) >= NESTED_CONTAINED_IOA
                }
                observer?.onStageTrace(
                    StageTrace(
                        stage = "prefer_text_regions",
                        action = "eliminated",
                        candidateId = bubble.id,
                        candidateBox = bubble.box,
                        againstId = inner.id,
                        againstBox = inner.box,
                        ioa = bubble.box.intersectionOverSmallerArea(inner.box),
                        candidatePriority = DetectionPolicy.priorityRank(bubble),
                        againstPriority = DetectionPolicy.priorityRank(inner),
                        reason = "class0_contains_class1",
                        extra = mapOf("classIndex" to classIndex),
                    ),
                )
                return@forEachIndexed
            }
            if (classIndex == 1 && !bubble.hasBubbleRegion) {
                output += bubble.copy(hasBubbleRegion = true) to extra
            } else {
                output += bubble to extra
            }
        }
        output += mergedClass1Results
        observer?.onStageTrace(
            StageTrace(
                stage = "prefer_text_regions",
                action = "output",
                candidateId = "",
                candidateBox = BubbleBox(0, 0, 0, 0),
                extra = mapOf(
                    "output" to output.map { (bubble, _) ->
                        mapOf(
                            "id" to bubble.id,
                            "box" to bubble.box,
                            "source" to bubble.detectionSource.name,
                            "type" to bubble.effectiveType.name,
                            "score" to bubble.score,
                        )
                    },
                ),
            ),
        )
        return output
    }

    /**
     * Tercih sonrası kurtarma kararı.
     *
     * Eski sıra yüzünden: kurtarma kutusu, sınıf-0 dış baloncukla fazlalık
     * sayılıp atılıyordu; sonra preferTextBubbleRegions o dış baloncuğu
     * eliyordu ve kutu tamamen kayboluyordu. Artık:
     * - kurtarma kutusu elenen bir sınıf-0 dış baloncuğun içindeyse
     *   BUBBLE + hasBubbleRegion=true olarak terfi eder (kayıp kutu yok),
     * - aksi halde kalan kutulara göre fazlalıksa elenir, değilse olduğu gibi kalır.
     */
    fun rescueAfterPreference(
        rescue: DetectedBubble,
        survivors: List<DetectedBubble>,
        eliminatedOuterBoxes: List<BubbleBox>,
    ): DetectedBubble? {
        val insideEliminated = eliminatedOuterBoxes.any { outer ->
            outer.intersectionOverSmallerArea(rescue.box) >= NESTED_CONTAINED_IOA
        }
        if (insideEliminated) {
            return rescue.copy(
                type = com.example.panelceviri.domain.analysis.BubbleType.BUBBLE,
                hasBubbleRegion = true,
            )
        }
        return if (DetectionPolicy.isRescueRedundantWithExisting(
                rescue.box,
                survivors.map { it.box },
            )
        ) {
            null
        } else {
            rescue
        }
    }

    /**
     * Okuma sırası: satır toleransı içinde üst→alt; satır içinde
     * [rightToLeft] false ise sol→sağ (manhwa), true ise sağ→sol (Japon manga).
     * Sonuç sayfa içinde 1'den başlayan sıra numarasıyla döner.
     */
    fun assignReadingOrder(boxes: List<DetectedBubble>, rightToLeft: Boolean = false): List<DetectedBubble> {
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
        val ordered = rows.flatMap { row ->
            if (rightToLeft) row.sortedByDescending { it.box.right } else row.sortedBy { it.box.left }
        }
        return ordered.mapIndexed { index, bubble -> bubble.copy(readingOrder = index + 1) }
    }
}
