package com.example.panelceviri.ml.detection

import com.example.panelceviri.domain.analysis.BubbleBox
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** ML Kit satırı (dilim/sayfa koordinatında). Zemin bilgileri dedektörden gelir. */
data class TextLineBox(
    val text: String,
    val box: BubbleBox,
    val angleDeg: Float = 0f,
    /** Kutu çevresindeki halka örnekleminden ortalama zemin parlaklığı (0–255). */
    val bgLum: Float? = null,
    /** Halka parlaklık standart sapması; yüksekse dokulu/renkli zemin. */
    val bgVariance: Float? = null,
    /** Halka ortalama doygunluğu (0–1). */
    val bgSaturation: Float? = null,
)

/** Birleştirilmiş metin bloğu. */
data class MergedTextBlock(
    val box: BubbleBox,
    val text: String,
    val maxAngleDeg: Float,
    val maxLineHeightPx: Int,
    val lines: List<TextLineBox>,
    val bgLum: Float? = null,
    val bgVariance: Float? = null,
    val bgSaturation: Float? = null,
)

/**
 * Yedek (ML Kit) dedektörün satır birleştiricisi (#47–#52).
 *
 * İki birleştirme yolu vardır:
 * 1. Garantili yol: bariyer yok + uyumlu zeminler + overlap/min(w) >= 0.38 +
 *    merkez hizalaması <= 0.35*max(w) iken `dy <= 2.2 * tekSatırYüksekliği`
 *    (çiftin ortalama satır yüksekliği baz alınır; 4–5 satırlı baloncuk zincirlenir).
 * 2. Eski yol: `dy <= 1.45 * avgLineHeight` + gevşek aynı-kolon koşulu.
 * Her iki yolda da bariyer (tam genişlik çizgi veya çift bazlı ışın) ve
 * uyumsuz zeminler birleştirmeyi yasaklar.
 */
object BlockMerger {

    /** Satırlar arası dikey boşluk bu çarpandan küçükse birleştirilir (eski yol). */
    const val LINE_GAP_FACTOR = 1.45f

    /** Garantili yol dikey boşluk çarpanı (tek satır yüksekliğine göre). */
    const val GUARANTEED_GAP_FACTOR = 2.2f

    /** Yatay örtüşme oranı alt sınırı (min genişliğe göre). */
    const val MIN_OVERLAP_RATIO = 0.38f

    /** Merkez hizalama sapma üst sınırı (max genişliğe göre oran). */
    const val MAX_CENTER_OFFSET_RATIO = 0.35f

    fun merge(
        lines: List<TextLineBox>,
        barrierY: List<Int> = emptyList(),
        barrierBetween: (TextLineBox, TextLineBox) -> Boolean = { _, _ -> false },
    ): List<MergedTextBlock> {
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
                bgLum = current.mapNotNull { it.bgLum }.takeIf { it.isNotEmpty() }?.average()?.toFloat(),
                bgVariance = current.mapNotNull { it.bgVariance }.takeIf { it.isNotEmpty() }?.average()?.toFloat(),
                bgSaturation = current.mapNotNull { it.bgSaturation }.takeIf { it.isNotEmpty() }?.average()?.toFloat(),
            )
            current = mutableListOf()
        }

        for (line in sorted.drop(1)) {
            val last = current.last()
            val dy = (line.box.top - last.box.bottom).toFloat()
            val crossesBarrier = barriers.any { it > last.box.bottom && it < line.box.top } ||
                barrierBetween(last, line)
            val minWidth = min(last.box.width, line.box.width).coerceAtLeast(1)
            val maxWidth = max(last.box.width, line.box.width).coerceAtLeast(1)
            val overlapRatio = last.box.horizontalOverlapWith(line.box).toFloat() / minWidth.toFloat()
            val centerOffset = abs(last.box.centerX - line.box.centerX)
            val aligned = overlapRatio >= MIN_OVERLAP_RATIO &&
                centerOffset <= MAX_CENTER_OFFSET_RATIO * maxWidth
            val legacySameColumn = overlapRatio >= 0.25f ||
                max(line.box.left, last.box.left) <= min(line.box.right, last.box.right)
            val compatible = !hasIncompatibleBackgrounds(last, line)
            val pairAvgHeight = ((last.box.height + line.box.height) / 2f).coerceAtLeast(1f)
            val guaranteedGap = aligned && compatible && dy <= GUARANTEED_GAP_FACTOR * pairAvgHeight
            val legacyGap = legacySameColumn && dy <= gapThreshold
            if (!crossesBarrier && compatible && (guaranteedGap || legacyGap)) {
                current += line
            } else {
                flush()
                current = mutableListOf(line)
            }
        }
        flush()
        return blocks
    }

    /**
     * Düz açık renkli baloncuk içi metin bloğu ile hemen dışındaki renkli/koyu/
     * yüksek varyanslı çizim üstü metin bloğu asla tek kutuda birleşmesin (#50).
     * Zemin bilgisi yoksa (null) uyumsuz sayılmaz.
     */
    fun hasIncompatibleBackgrounds(a: TextLineBox, b: TextLineBox): Boolean {
        val la = a.bgLum ?: return false
        val lb = b.bgLum ?: return false
        val va = a.bgVariance ?: 0f
        val vb = b.bgVariance ?: 0f
        val sa = a.bgSaturation ?: 0f
        val sb = b.bgSaturation ?: 0f

        fun flatLight(lum: Float, variance: Float) = lum >= 190f && variance <= 28f
        fun incompatibleSide(lum: Float, variance: Float, saturation: Float) =
            lum <= 140f || variance >= 60f || saturation >= 0.35f

        return (flatLight(la, va) && incompatibleSide(lb, vb, sb)) ||
            (flatLight(lb, vb) && incompatibleSide(la, va, sa))
    }
}
