package com.example.panelceviri.ml.ocr

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Uzun çok satırlı panel kırpımlarını Baberu'nun 224x224 girişine sıkıştırmadan
 * önce yatay parçalara böler.
 *
 * Kesim satırı, ideal nokta çevresinde (±%16) en az mürekkep yoğunluklu boşluk
 * satırıdır; böylece bir harf satırı asla ortasından kesilmez. Normal boyuttaki
 * baloncukların çoğu (%90) tek parça kalır ve ek yük getirmez.
 */
object BaberuChunkSplitter {

    /** Bunun altındaki yükseklikler tek parça kalır. */
    const val MIN_SPLITTABLE_HEIGHT = 280

    /** Uzun panel sayılmak için yükseklik/genişlik oranı alt sınırı. */
    const val MIN_ASPECT_RATIO = 0.85f

    const val MIN_CHUNK_HEIGHT = 48
    const val OVERLAP_PX = 4
    const val SPLIT_SEARCH_FRACTION = 0.16f

    /** Her satırın "mürekkep" yoğunluğu: satır kenar renginden farklı piksellerin toplamı. */
    fun rowInk(pixels: IntArray, width: Int, height: Int): IntArray {
        if (width <= 0 || height <= 0 || pixels.size < width * height) return IntArray(0)
        val ink = IntArray(height)
        for (y in 0 until height) {
            val rowStart = y * width
            val left = pixels[rowStart]
            val right = pixels[rowStart + width - 1]
            var sum = 0
            for (x in 0 until width) {
                val pixel = pixels[rowStart + x]
                val d = minOf(colorDistance(pixel, left), colorDistance(pixel, right))
                if (d > INK_MIN_DISTANCE) sum += d.toInt()
            }
            ink[y] = sum
        }
        return ink
    }

    /** Bölme satırları (üstten alta). Gerekmiyorsa boş liste. */
    fun splitRows(width: Int, height: Int, rowInk: IntArray): List<Int> {
        if (width <= 0 || height <= MIN_SPLITTABLE_HEIGHT ||
            height <= width * MIN_ASPECT_RATIO
        ) {
            return emptyList()
        }
        val chunkCount = if (height > 560) 3 else 2
        val cuts = ArrayList<Int>(chunkCount - 1)
        for (k in 1 until chunkCount) {
            val ideal = height * k / chunkCount
            val margin = (height * SPLIT_SEARCH_FRACTION).toInt().coerceAtLeast(1)
            val lo = maxOf(
                if (cuts.isEmpty()) MIN_CHUNK_HEIGHT else cuts.last() + MIN_CHUNK_HEIGHT,
                ideal - margin,
            )
            val hi = minOf(
                height - MIN_CHUNK_HEIGHT * (chunkCount - k),
                ideal + margin,
            )
            if (lo > hi) {
                cuts += ideal
                continue
            }
            var best = lo
            for (y in lo..hi) {
                val current = rowInk.getOrElse(y) { 0 }
                val bestInk = rowInk.getOrElse(best) { 0 }
                if (current < bestInk ||
                    (current == bestInk && abs(y - ideal) < abs(best - ideal))
                ) {
                    best = y
                }
            }
            cuts += best
        }
        return cuts
    }

    /**
     * Kesim satırlarının ±[OVERLAP_PX] payıyla parça aralıkları (dahil).
     * Sonuç boşsa tek parça tamamıdır ve hiçbir zaman boş aralık üretmez.
     */
    fun chunkRanges(width: Int, height: Int, rowInk: IntArray): List<IntRange> {
        if (height <= 0) return emptyList()
        val cuts = splitRows(width, height, rowInk)
        if (cuts.isEmpty()) return listOf(0 until height)
        val bounds = listOf(0) + cuts + listOf(height)
        return (0 until bounds.size - 1).map { k ->
            val start = if (k == 0) 0 else (bounds[k] - OVERLAP_PX).coerceAtLeast(0)
            val end = if (k == bounds.size - 2) {
                height - 1
            } else {
                (bounds[k + 1] + OVERLAP_PX).coerceAtMost(height - 1)
            }
            start..end
        }
    }

    private const val INK_MIN_DISTANCE = 40f

    private fun colorDistance(a: Int, b: Int): Float {
        val dr = ((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)
        val dg = ((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)
        val db = (a and 0xFF) - (b and 0xFF)
        return sqrt((dr * dr + dg * dg + db * db).toFloat())
    }
}
