package com.example.panelceviri.ml.ocr.paddle

import com.example.panelceviri.domain.analysis.BubbleBox
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Paddle hatlarına özel panel-çizgisi bariyeri ve halka zemin istatistiği
 * (Aşama 13.2 cihaz düzeltmesi; YALNIZ `ml/ocr/paddle` paketinde izole).
 *
 * Foto 1 davası: siyah yatay panel çizgisi beyaz baloncuk tarafından
 * kesildiği için dilimin tam %98'i boyunca uzanmaz; bu yüzden koyu çizgi
 * bariyeri %70 kapsama + komşu satırların açık olması koşuluyla tanınır
 * (koyu gece sahnesi yanlış bariyer üretmez). Eski `MlKitBlockDetector`'a
 * bağımlılık yoktur; Mod 1/Mod 2 sınıflarına dokunulmaz.
 */
object PaddlePanelBarriers {

    const val BRIGHT_THRESHOLD = 235.0
    const val BRIGHT_COVERAGE = 0.98f
    const val DARK_THRESHOLD = 60.0
    const val DARK_COVERAGE = 0.70f
    const val DARK_MAX_RUN_PX = 16
    const val DARK_NEIGHBOR_MIN_LUM = 100f

    data class BgStats(val lum: Float, val variance: Float, val saturation: Float)

    /**
     * Sürekli parlak veya koyu yatay çizgi satırlarının merkez Y'leri.
     * Koyu çizgide komşu satırlar açık olmalı (ince panel çizgisi ayırt edilir;
     * geniş koyu alanlar elenir).
     */
    fun scan(pixels: IntArray, width: Int, height: Int): List<Int> {
        if (width <= 0 || height <= 0 || pixels.size < width * height) return emptyList()
        val stepX = maxOf(1, width / 120)
        val brightFrac = FloatArray(height)
        val darkFrac = FloatArray(height)
        val meanLum = FloatArray(height)
        for (y in 0 until height) {
            var bright = 0
            var dark = 0
            var sampled = 0
            var lumSum = 0.0
            var x = 0
            while (x < width) {
                val pixel = pixels[y * width + x]
                val lum = luminanceOf(pixel)
                lumSum += lum
                if (lum > BRIGHT_THRESHOLD) bright++
                if (lum <= DARK_THRESHOLD) dark++
                sampled++
                x += stepX
            }
            if (sampled > 0) {
                brightFrac[y] = bright.toFloat() / sampled
                darkFrac[y] = dark.toFloat() / sampled
                meanLum[y] = (lumSum / sampled).toFloat()
            }
        }
        val barriers = mutableListOf<Int>()
        var y = 0
        while (y < height) {
            val isBright = brightFrac[y] >= BRIGHT_COVERAGE
            val isDark = darkFrac[y] >= DARK_COVERAGE
            if (!isBright && !isDark) {
                y++
                continue
            }
            val start = y
            while (y < height &&
                ((brightFrac[y] >= BRIGHT_COVERAGE) == isBright &&
                    (darkFrac[y] >= DARK_COVERAGE) == isDark)
            ) {
                y++
            }
            val end = y - 1
            val runLength = end - start + 1
            if (runLength < 2) continue
            if (isDark) {
                if (runLength > DARK_MAX_RUN_PX) continue
                val above = if (start > 0) meanLum[start - 1] else meanLum[start]
                val below = if (end + 1 < height) meanLum[end + 1] else meanLum[end]
                if (minOf(above, below) < DARK_NEIGHBOR_MIN_LUM) continue
            }
            barriers += (start + end) / 2
        }
        return barriers
    }

    /** [upper] ile [lower] arasında panel çizgisi bariyeri var mı? */
    fun isBarrierBetween(barriers: List<Int>, upper: BubbleBox, lower: BubbleBox): Boolean =
        barriers.any { barrierY -> barrierY > upper.bottom && barrierY < lower.top }

    /** Kutu çevresindeki 3 px halkadan zemin parlaklığı/varyansı/doygunluğu. */
    fun ringBackground(
        pixels: IntArray,
        width: Int,
        height: Int,
        box: BubbleBox,
    ): BgStats? {
        if (width <= 0 || height <= 0 || pixels.size < width * height) return null
        val ring = 3
        val x0 = (box.left - ring).coerceAtLeast(0)
        val x1 = (box.right + ring).coerceAtMost(width - 1)
        val y0 = (box.top - ring).coerceAtLeast(0)
        val y1 = (box.bottom + ring).coerceAtMost(height - 1)
        if (x1 < x0 || y1 < y0) return null
        val samples = mutableListOf<Pair<Float, Float>>()
        for (y in y0..y1 step 2) {
            for (x in x0..x1 step 2) {
                val inside = x in box.left..box.right && y in box.top..box.bottom
                if (inside) continue
                val pixel = pixels[y * width + x]
                val lum = luminanceOf(pixel)
                val r = (pixel shr 16 and 0xFF).toFloat()
                val g = (pixel shr 8 and 0xFF).toFloat()
                val b = (pixel and 0xFF).toFloat()
                val maxC = maxOf(r, g, b)
                val sat = if (maxC > 1f) (maxC - minOf(r, g, b)) / maxC else 0f
                samples += lum to sat
            }
        }
        if (samples.isEmpty()) return null
        val median = samples.map { it.first }.sorted()[samples.size / 2]
        val bg = samples.filter { abs(it.first - median) <= 40f }
        val effective = if (bg.isEmpty()) samples else bg
        val meanL = effective.sumOf { it.first.toDouble() } / effective.size
        val variance = sqrt(
            effective.sumOf { (it.first - meanL) * (it.first - meanL) } / effective.size,
        ).toFloat()
        val meanSat = effective.sumOf { it.second.toDouble() } / effective.size
        return BgStats(meanL.toFloat(), variance, meanSat.toFloat())
    }

    /** Kutu içi glif piksellerinin ortalama doygunluğu (zeminden uzak pikseller). */
    fun foregroundSaturation(
        pixels: IntArray,
        width: Int,
        height: Int,
        box: BubbleBox,
        bgLum: Float,
    ): Float? {
        if (width <= 0 || height <= 0 || pixels.size < width * height) return null
        val x0 = box.left.coerceAtLeast(0)
        val x1 = box.right.coerceAtMost(width - 1)
        val y0 = box.top.coerceAtLeast(0)
        val y1 = box.bottom.coerceAtMost(height - 1)
        if (x1 < x0 || y1 < y0) return null
        var count = 0
        var sumSat = 0.0
        for (y in y0..y1 step 2) {
            for (x in x0..x1 step 2) {
                val pixel = pixels[y * width + x]
                val lum = luminanceOf(pixel)
                if (abs(lum - bgLum) <= 40f) continue
                val r = (pixel shr 16 and 0xFF).toFloat()
                val g = (pixel shr 8 and 0xFF).toFloat()
                val b = (pixel and 0xFF).toFloat()
                val maxC = maxOf(r, g, b)
                val sat = if (maxC > 1f) (maxC - minOf(r, g, b)) / maxC else 0f
                sumSat += sat
                count++
            }
        }
        return if (count == 0) null else (sumSat / count).toFloat()
    }

    fun luminanceOf(pixel: Int): Float {
        val r = (pixel shr 16 and 0xFF).toFloat()
        val g = (pixel shr 8 and 0xFF).toFloat()
        val b = (pixel and 0xFF).toFloat()
        return 0.299f * r + 0.587f * g + 0.114f * b
    }
}
