package com.example.panelceviri.ml.ocr.paddle

import com.example.panelceviri.domain.analysis.BubbleBox
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * PaddleOCR DB (det) çıktısının saf Kotlin post-process'i.
 *
 * Girdi, modelin olasılık haritasıdır (0..1, `height × width`). Eşik üstü
 * pikseller bağlı bileşenlere ayrılır; bileşenin ortalama olasılığı kutu
 * güvenidir. `unclip_ratio` pyclipper benzeri şekilde alan/çevre oranıyla
 * dikdörtgeni genişletir (döndürülmüş poligon desteği 13.2'ye bırakıldı;
 * okuma yönü zaten sayfa dik kabul edilir).
 *
 * Varsayılanlar model `inference.yml` ile aynıdır: thresh 0.2,
 * box_thresh 0.45, unclip 1.4, max_candidates 3000.
 */
object PaddleDbPostProcess {

    data class Params(
        val thresh: Float = 0.2f,
        val boxThresh: Float = 0.45f,
        val unclipRatio: Float = 1.4f,
        val maxCandidates: Int = 3000,
        val minSize: Int = 3,
    )

    data class DetectedBox(
        val box: BubbleBox,
        val score: Float,
    )

    fun process(
        probability: FloatArray,
        width: Int,
        height: Int,
        params: Params = Params(),
    ): List<DetectedBox> {
        if (width <= 0 || height <= 0 || probability.size < width * height) return emptyList()
        val visited = BooleanArray(width * height)
        val queue = IntArray(width * height)
        val results = mutableListOf<DetectedBox>()

        for (start in 0 until width * height) {
            if (visited[start]) continue
            if (probability[start] <= params.thresh) {
                visited[start] = true
                continue
            }
            var head = 0
            var tail = 0
            queue[tail++] = start
            visited[start] = true
            var minX = width
            var maxX = -1
            var minY = height
            var maxY = -1
            var sum = 0f
            var count = 0
            while (head < tail) {
                val index = queue[head++]
                val x = index % width
                val y = index / width
                sum += probability[index]
                count += 1
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
                fun visit(nx: Int, ny: Int) {
                    if (nx < 0 || ny < 0 || nx >= width || ny >= height) return
                    val next = ny * width + nx
                    if (visited[next]) return
                    visited[next] = true
                    if (probability[next] > params.thresh) queue[tail++] = next
                }
                visit(x - 1, y)
                visit(x + 1, y)
                visit(x, y - 1)
                visit(x, y + 1)
            }
            if (count == 0) continue
            val score = sum / count
            if (score < params.boxThresh) continue
            val boxWidth = maxX - minX + 1
            val boxHeight = maxY - minY + 1
            if (boxWidth < params.minSize || boxHeight < params.minSize) continue
            val perimeter = 2f * (boxWidth + boxHeight)
            if (perimeter <= 0f) continue
            val distance = (boxWidth * boxHeight * params.unclipRatio / perimeter)
                .coerceAtLeast(1f)
            val left = (minX - distance).roundToInt().coerceIn(0, width)
            val top = (minY - distance).roundToInt().coerceIn(0, height)
            val right = (maxX + 1 + distance).roundToInt().coerceIn(0, width)
            val bottom = (maxY + 1 + distance).roundToInt().coerceIn(0, height)
            if (right - left < params.minSize || bottom - top < params.minSize) continue
            results += DetectedBox(BubbleBox.of(left, top, right, bottom), score)
            if (results.size >= params.maxCandidates) break
        }
        return results.sortedWith(compareBy({ it.box.centerY }, { it.box.left }))
    }
}
