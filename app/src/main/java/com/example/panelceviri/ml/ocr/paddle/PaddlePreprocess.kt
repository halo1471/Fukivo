package com.example.panelceviri.ml.ocr.paddle

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * PaddleOCR ön işleme yardımcıları (saf Kotlin; Bitmap/Android bağımlılığı yok).
 *
 * - Det: küçük kenar en az 960 px olacak şekilde ölçeklenir, iki boyut 32'nin
 *   katına yuvarlanır (model 32 katı ister).
 * - Rec: yükseklik 48; genişlik orana göre 320..3200 aralığına kenetlenir.
 * - Normalizasyon: BGR sırasında `(piksel/255 - mean) / std`.
 */
object PaddlePreprocess {

    const val DET_MIN_SIDE = 960
    const val DET_MAX_SIDE = 4000
    const val SIZE_MULTIPLE = 32
    const val REC_HEIGHT = 48
    const val REC_MIN_WIDTH = 320
    const val REC_MAX_WIDTH = 3200

    val DET_MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
    val DET_STD = floatArrayOf(0.229f, 0.224f, 0.225f)

    data class DetSize(
        val width: Int,
        val height: Int,
        val scaleX: Float,
        val scaleY: Float,
    )

    data class RecSize(
        val width: Int,
        val height: Int,
    )

    /** Det girdisi: küçük kenar [minSide] olacak şekilde ölçek; 32'nin katı. */
    fun detResize(
        sourceWidth: Int,
        sourceHeight: Int,
        minSide: Int = DET_MIN_SIDE,
        maxSide: Int = DET_MAX_SIDE,
        multiple: Int = SIZE_MULTIPLE,
    ): DetSize {
        require(sourceWidth > 0 && sourceHeight > 0) { "geçersiz görüntü boyutu" }
        require(minSide > 0 && multiple > 0) { "geçersiz hedef boyut" }
        val small = min(sourceWidth, sourceHeight)
        var scale = minSide.toFloat() / small.toFloat()
        var width = ceilToMultiple(sourceWidth * scale, multiple)
        var height = ceilToMultiple(sourceHeight * scale, multiple)
        val longSide = max(width, height)
        if (longSide > maxSide) {
            scale *= maxSide.toFloat() / longSide.toFloat()
            width = ceilToMultiple(sourceWidth * scale, multiple).coerceAtLeast(multiple)
            height = ceilToMultiple(sourceHeight * scale, multiple).coerceAtLeast(multiple)
        }
        return DetSize(
            width = max(multiple, min(width, maxSide)),
            height = max(multiple, min(height, maxSide)),
            scaleX = width.toFloat() / sourceWidth.toFloat(),
            scaleY = height.toFloat() / sourceHeight.toFloat(),
        )
    }

    /** Rec girdisi: yükseklik 48, genişlik orana göre ve 320..3200 aralığında. */
    fun recResize(
        sourceWidth: Int,
        sourceHeight: Int,
        height: Int = REC_HEIGHT,
        minWidth: Int = REC_MIN_WIDTH,
        maxWidth: Int = REC_MAX_WIDTH,
    ): RecSize {
        require(sourceWidth > 0 && sourceHeight > 0) { "geçersiz kırpım boyutu" }
        val targetHeight = max(1, height)
        val ratio = targetHeight.toFloat() / sourceHeight.toFloat()
        val width = (sourceWidth * ratio).roundToInt()
            .coerceIn(minWidth, maxWidth)
        return RecSize(width = width, height = targetHeight)
    }

    /** ARGB pikselleri BGR, CHW, normalize edilmiş FloatArray'e çevirir. */
    fun toChwBgr(
        pixels: IntArray,
        width: Int,
        height: Int,
        mean: FloatArray = DET_MEAN,
        std: FloatArray = DET_STD,
    ): FloatArray {
        require(pixels.size >= width * height) { "piksel sayısı yetersiz" }
        val plane = width * height
        val out = FloatArray(plane * 3)
        for (i in 0 until plane) {
            val pixel = pixels[i]
            val r = (pixel shr 16) and 0xFF
            val g = (pixel shr 8) and 0xFF
            val b = pixel and 0xFF
            out[i] = ((b / 255f) - mean[0]) / std[0]
            out[plane + i] = ((g / 255f) - mean[1]) / std[1]
            out[2 * plane + i] = ((r / 255f) - mean[2]) / std[2]
        }
        return out
    }

    private fun ceilToMultiple(value: Float, multiple: Int): Int {
        if (value <= 0f) return multiple
        val units = ceil(value / multiple).toInt()
        return max(multiple, units * multiple)
    }
}
