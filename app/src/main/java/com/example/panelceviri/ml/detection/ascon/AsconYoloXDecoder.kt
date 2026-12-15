package com.example.panelceviri.ml.detection.ascon

import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.DetectionRegion
import com.example.panelceviri.domain.analysis.DetectionRegionKind
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Ascon baloncuk modeli çözücüsü (saf Kotlin).
 *
 * Model çıktısı `[1, 4116, 8]`: her satır `cx, cy, w, h, objectness, c0, c1, c2`.
 * 4116 = 56² + 28² + 14² (adım 8/16/32, çapa yok). Sınıf olasılığı objectness
 * ile çarpılır; sınıf başına NMS uygulanır. Girdi görüntüsü sağ/alt tarafa
 * letterbox'landığı için geri eşlemede `padLeft = padTop = 0` kullanılır.
 *
 * Eski `OnnxBubbleDetector.parseOutputs` bu çıktıyı transpoze YOLO sanıp
 * objectness'ı sınıf skoru kabul ediyordu; bu çözücü onun yerini alır.
 */
object AsconYoloXDecoder {

    const val ROW_COUNT = 4116
    const val ROW_SIZE = 8
    const val CLASS_COUNT = 3
    const val DEFAULT_SCORE_THRESHOLD = 0.35f
    const val DEFAULT_IOU_THRESHOLD = 0.45f
    const val MIN_BOX_PX = 6

    /** Kare karo boyutu (sayfa px): 1500px dilimin 448'e ezilmesi yerine. */
    const val TILE_SIZE_PX = 896

    /** Karo adımı: %25 bindirme ile kenar baloncukları iki karoda da tam görünür. */
    const val TILE_STEP_PX = 672

    /**
     * Bir boyutta karo başlangıçları: ilk karo 0'da, adım TILE_STEP_PX;
     * son karo boyuta kenetlenir (kapsama tam). Boyut <= karo ise [0].
     */
    fun tileOrigins(length: Int, tileSize: Int = TILE_SIZE_PX, step: Int = TILE_STEP_PX): List<Int> {
        if (length <= 0) return emptyList()
        if (length <= tileSize) return listOf(0)
        val origins = mutableListOf<Int>()
        var origin = 0
        while (true) {
            origins += origin
            if (origin + tileSize >= length) break
            origin = minOf(origin + step, length - tileSize)
        }
        return origins
    }

    fun decode(
        output: FloatArray,
        sourceWidth: Int,
        sourceHeight: Int,
        scale: Float,
        padLeft: Int = 0,
        padTop: Int = 0,
        rowCount: Int = ROW_COUNT,
        rowSize: Int = ROW_SIZE,
        scoreThreshold: Float = DEFAULT_SCORE_THRESHOLD,
        iouThreshold: Float = DEFAULT_IOU_THRESHOLD,
        minSizePx: Int = MIN_BOX_PX,
    ): List<DetectionRegion> {
        if (scale <= 0f || sourceWidth <= 0 || sourceHeight <= 0 || rowSize < 6) return emptyList()
        val availableRows = output.size / rowSize
        val rows = minOf(rowCount, availableRows)
        if (rows <= 0) return emptyList()

        val candidates = mutableListOf<DetectionRegion>()
        for (row in 0 until rows) {
            val base = row * rowSize
            val objectness = output[base + 4]
            if (objectness <= 0f) continue
            var bestClass = 0
            var bestScore = 0f
            val classes = minOf(CLASS_COUNT, rowSize - 5)
            for (c in 0 until classes) {
                val score = output[base + 5 + c]
                if (score > bestScore) {
                    bestScore = score
                    bestClass = c
                }
            }
            val score = objectness * bestScore
            if (score < scoreThreshold) continue

            val cx = output[base]
            val cy = output[base + 1]
            val w = output[base + 2]
            val h = output[base + 3]
            if (w <= 0f || h <= 0f) continue
            val left = ((cx - w / 2f - padLeft) / scale).roundToInt().coerceIn(0, sourceWidth)
            val top = ((cy - h / 2f - padTop) / scale).roundToInt().coerceIn(0, sourceHeight)
            val right = ((cx + w / 2f - padLeft) / scale).roundToInt().coerceIn(0, sourceWidth)
            val bottom = ((cy + h / 2f - padTop) / scale).roundToInt().coerceIn(0, sourceHeight)
            if (right - left < minSizePx || bottom - top < minSizePx) continue
            candidates += DetectionRegion(
                box = BubbleBox.of(left, top, right, bottom),
                kind = kindForClass(bestClass),
                score = score,
            )
        }

        // Sınıf başına NMS: aynı baloncuğun farklı sınıf etiketleri birleşmez.
        val kept = mutableListOf<DetectionRegion>()
        for (kind in DetectionRegionKind.entries) {
            val perClass = candidates.filter { it.kind == kind }
                .sortedByDescending { it.score }
            val selected = mutableListOf<DetectionRegion>()
            for (candidate in perClass) {
                val overlaps = selected.any {
                    it.box.iouWith(candidate.box) >= iouThreshold
                }
                if (!overlaps) selected += candidate
            }
            kept += selected
        }
        return kept.sortedWith(compareByDescending<DetectionRegion> { it.score })
    }

    /** Sınıf sırası README'deki gibidir: 0 bubble, 1 text_bubble, 2 text_free. */
    fun kindForClass(classIndex: Int): DetectionRegionKind = when (classIndex) {
        1 -> DetectionRegionKind.TEXT_BUBBLE
        2 -> DetectionRegionKind.TEXT_FREE
        else -> DetectionRegionKind.BUBBLE
    }

    /** Sağ/alt letterbox: görüntü sol üstte, kalan alan 114 grisiyle doldurulur. */
    fun letterbox(width: Int, height: Int, inputSize: Int = 448): Letterbox {
        val scale = minOf(inputSize.toFloat() / max(1, width), inputSize.toFloat() / max(1, height))
        val scaledWidth = (width * scale).roundToInt().coerceIn(1, inputSize)
        val scaledHeight = (height * scale).roundToInt().coerceIn(1, inputSize)
        return Letterbox(scale, scaledWidth, scaledHeight, padLeft = 0, padTop = 0)
    }

    data class Letterbox(
        val scale: Float,
        val width: Int,
        val height: Int,
        val padLeft: Int,
        val padTop: Int,
    )
}
