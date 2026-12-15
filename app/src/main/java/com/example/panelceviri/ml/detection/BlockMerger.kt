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
    /** ML Kit textBlock kimliği; aynı bloktan gelen satırlar grup sinyalidir (-1 yok). */
    val blockIndex: Int = -1,
    /** Kutu içi glif piksellerinin ortalama doygunluğu (neon/tabela ayrımı için). */
    val fgSaturation: Float? = null,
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
    val fgSaturation: Float? = null,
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

    /** Aynı blok + düz açık zeminlerde dikey aralık toleransı (Tur 1 kalan). */
    const val WIDE_SAME_BLOCK_GAP_FACTOR = 2.8f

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
                fgSaturation = current.mapNotNull { it.fgSaturation }.takeIf { it.isNotEmpty() }?.average()?.toFloat(),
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
            // Cerrahi gevşetme (Tur 1): aynı MLKit bloğunda, iki satırın da
            // halkası açık sayılabilir aralıktaysa (lum>=100) ve ikisi de
            // doygun değilse (neon/tabela sinyali yoksa), kenar halkasının
            // siyah konturla kirlenmesi zinciri koparamaz. raysFormBarrier
            // (crossesBarrier) ASLA gevşetilmez: ayrı baloncuklar ve mor
            // SFX/tabela bu bariyerle ayrılır.
            val bothLight = (last.bgLum ?: 0f) >= 170f && (line.bgLum ?: 0f) >= 170f
            val sameBlockIndex = last.blockIndex >= 0 && last.blockIndex == line.blockIndex
            val sameBlockLightRelax = sameBlockIndex &&
                (last.bgLum ?: 0f) >= 80f && (line.bgLum ?: 0f) >= 80f &&
                (last.bgSaturation ?: 0f) < 0.35f && (line.bgSaturation ?: 0f) < 0.35f
            val compatibleRelaxed = compatible || sameBlockLightRelax || bothLight
            val pairAvgHeight = ((last.box.height + line.box.height) / 2f).coerceAtLeast(1f)
            val guaranteedGap = aligned && compatibleRelaxed && dy <= GUARANTEED_GAP_FACTOR * pairAvgHeight
            val legacyGap = legacySameColumn && dy <= gapThreshold
            // ML Kit'in kendi blok gruplaması: aynı bloktan gelen satırlar
            // bariyer yoksa ve aralarındaki dikey boşluk tek satır yüksekliğinin
            // 2.2 katını aşmıyorsa, zeminleri uyumluysa birleşir (Aşama 13:
            // aynı blok artık sınırsız boşluğu ve uyumsuz zemini aşamaz).
            val minPairHeight = min(last.box.height, line.box.height).toFloat().coerceAtLeast(1f)
            // Tur 1 kalan: aynı blok + iki taraf da düz açık zeminli (lum>=170,
            // sat<0.25) ise bariyer yokken tolerans 2.8x (geniş aralıklı beyaz
            // baloncuk satırları tek kutuda birleşir; bariyer CHATTER/neonu ayırır).
            val bothFlatLight = (last.bgLum ?: 0f) >= 170f && (line.bgLum ?: 0f) >= 170f &&
                (last.bgSaturation ?: 0f) < 0.25f && (line.bgSaturation ?: 0f) < 0.25f
            val wideSameBlockGap = sameBlockIndex && bothFlatLight &&
                dy <= WIDE_SAME_BLOCK_GAP_FACTOR * minPairHeight
            val sameBlock = sameBlockIndex &&
                compatibleRelaxed && (dy <= GUARANTEED_GAP_FACTOR * minPairHeight || wideSameBlockGap)
            // Bloklar arası kısa satır: küçük satırın merkezi geniş satırın
            // aralığındaysa, dy küçükse ve zeminler açık/uyumlu ise birleşir.
            val crossBlockShort = compatibleRelaxed && isCrossBlockShortMerge(last, line, dy)
            if (!crossesBarrier &&
                (sameBlock || crossBlockShort || (compatibleRelaxed && (guaranteedGap || legacyGap)))
            ) {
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
     * Bloklar arası kısa satır birleştirme kuralı: küçük satırın merkezi geniş
     * satırın yatay aralığı içindeyse, dy <= 2.5 * min(satır yükseklikleri) ise
     * ve küçük alanlı kutu ya da iki açık zeminli kutu söz konusuysa birleşir;
     * uyumsuz-zemin kapısı bu yolda atlanır (küçük kutuda halka istatistiği güvenilmez).
     */
    private fun isCrossBlockShortMerge(last: TextLineBox, line: TextLineBox, dy: Float): Boolean {
        val (small, large) = if (last.box.width <= line.box.width) last to line else line to last
        val centerInSpan = small.box.centerX >= large.box.left &&
            small.box.centerX <= large.box.right
        if (!centerInSpan) return false
        val minHeight = min(last.box.height, line.box.height).toFloat().coerceAtLeast(1f)
        if (dy > 2.5f * minHeight) return false
        val minArea = min(last.box.area, line.box.area)
        val smallArea = minArea < 48L * 20L
        val bothLight = (last.bgLum ?: 0f) >= 170f && (line.bgLum ?: 0f) >= 170f
        return smallArea || bothLight
    }

    /**
     * Düz açık renkli baloncuk içi metin bloğu ile hemen dışındaki renkli/koyu/
     * yüksek varyanslı çizim üstü metin bloğu asla tek kutuda birleşmesin (#50).
     * Zemin bilgisi yoksa (null) uyumsuz sayılmaz.
     */
    fun hasIncompatibleBackgrounds(a: TextLineBox, b: TextLineBox): Boolean {
        // Küçük kutuda halka istatistiği komşu gliflerle kirlenir; güvenilmez.
        if (min(a.box.area, b.box.area) < 48L * 20L) return false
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
