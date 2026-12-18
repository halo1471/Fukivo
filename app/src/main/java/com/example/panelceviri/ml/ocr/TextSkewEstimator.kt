package com.example.panelceviri.ml.ocr

import com.example.panelceviri.domain.analysis.BubbleBox
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Kırpım içindeki metin satırlarının eğim açısını (derece, ekran koordinatında
 * saat yönü pozitif) tahmin eder. Saf Kotlin: zemin eşiği + yatay bağlama +
 * bağlı bileşen PCA. Baberu açı döndürmediği için deskew tetikleyicisidir.
 */
object TextSkewEstimator {

    const val MIN_BOX_WIDTH = 60
    const val MIN_BOX_HEIGHT = 40
    const val MIN_ANGLE_DEG = 10f

    private const val FG_LUMA_DELTA = 55f
    private const val MIN_COMPONENT_AREA = 24
    private const val MIN_ELONGATION = 2.0f

    /** Eşik altı sonuç 0f (düz kabul); aksi halde [-45, 45] derece. */
    fun estimateAngleDeg(pixels: IntArray, width: Int, height: Int, box: BubbleBox): Float {
        if (width <= 0 || height <= 0) return 0f
        val left = box.left.coerceIn(0, width)
        val right = box.right.coerceIn(0, width)
        val top = box.top.coerceIn(0, height)
        val bottom = box.bottom.coerceIn(0, height)
        val bw = right - left
        val bh = bottom - top
        if (bw < MIN_BOX_WIDTH || bh < MIN_BOX_HEIGHT) return 0f

        val border = ArrayList<Float>(2 * (bw + bh))
        for (x in left until right) {
            border += luma(pixels[top * width + x])
            border += luma(pixels[(bottom - 1) * width + x])
        }
        for (y in top until bottom) {
            border += luma(pixels[y * width + left])
            border += luma(pixels[y * width + right - 1])
        }
        if (border.isEmpty()) return 0f
        border.sort()
        val bg = border[border.size / 2]

        val fg = BooleanArray(bw * bh)
        var fgCount = 0
        for (y in 0 until bh) {
            val row = (top + y) * width + left
            for (x in 0 until bw) {
                if (abs(luma(pixels[row + x]) - bg) > FG_LUMA_DELTA) {
                    fg[y * bw + x] = true
                    fgCount++
                }
            }
        }
        if (fgCount < MIN_COMPONENT_AREA) return 0f

        // Yatay kapatma (dilate): harfler satır bloklarına birleşir.
        val kw = maxOf(9, bw / 20).coerceAtMost(25)
        val kh = 5
        val merged = dilateRect(fg, bw, bh, kw, kh)

        val visited = BooleanArray(bw * bh)
        val stack = IntArray(bw * bh)
        var sumSin = 0f
        var sumCos = 0f
        var totalWeight = 0f
        for (start in merged.indices) {
            if (!merged[start] || visited[start]) continue
            var sp = 0
            stack[sp++] = start
            visited[start] = true
            var count = 0
            var sx = 0.0
            var sy = 0.0
            var sxx = 0.0
            var syy = 0.0
            var sxy = 0.0
            while (sp > 0) {
                val i = stack[--sp]
                val x = i % bw
                val y = i / bw
                count++
                sx += x; sy += y
                sxx += x.toDouble() * x
                syy += y.toDouble() * y
                sxy += x.toDouble() * y
                if (x > 0 && merged[i - 1] && !visited[i - 1]) {
                    visited[i - 1] = true; stack[sp++] = i - 1
                }
                if (x < bw - 1 && merged[i + 1] && !visited[i + 1]) {
                    visited[i + 1] = true; stack[sp++] = i + 1
                }
                if (y > 0 && merged[i - bw] && !visited[i - bw]) {
                    visited[i - bw] = true; stack[sp++] = i - bw
                }
                if (y < bh - 1 && merged[i + bw] && !visited[i + bw]) {
                    visited[i + bw] = true; stack[sp++] = i + bw
                }
            }
            if (count < MIN_COMPONENT_AREA) continue
            val n = count.toDouble()
            val covXx = sxx / n - (sx / n) * (sx / n)
            val covYy = syy / n - (sy / n) * (sy / n)
            val covXy = sxy / n - (sx / n) * (sy / n)
            val trace = covXx + covYy
            val diff = sqrt((covXx - covYy) * (covXx - covYy) + 4.0 * covXy * covXy)
            val l1 = (trace + diff) / 2.0
            val l2 = (trace - diff) / 2.0
            if (l2 <= 1e-3) continue
            val elongation = sqrt(l1 / l2)
            if (elongation < MIN_ELONGATION) continue
            val angleRad = 0.5 * atan2(2.0 * covXy, covXx - covYy)
            // Normalize [-45, 45].
            var deg = Math.toDegrees(angleRad).toFloat()
            if (deg > 45f) deg -= 90f
            if (deg < -45f) deg += 90f
            val weight = count.toFloat()
            sumSin += weight * sin(2.0 * Math.toRadians(deg.toDouble())).toFloat()
            sumCos += weight * cos(2.0 * Math.toRadians(deg.toDouble())).toFloat()
            totalWeight += weight
        }
        if (totalWeight <= 0f) return 0f
        return Math.toDegrees(0.5 * atan2(sumSin.toDouble(), sumCos.toDouble())).toFloat()
    }

    private fun luma(pixel: Int): Float {
        val r = (pixel shr 16) and 0xFF
        val g = (pixel shr 8) and 0xFF
        val b = pixel and 0xFF
        return 0.299f * r + 0.587f * g + 0.114f * b
    }

    /** Kare yapı elemanıyla genişletme (dilate); kapatma için yeterli. */
    private fun dilateRect(src: BooleanArray, w: Int, h: Int, kw: Int, kh: Int): BooleanArray {
        val out = BooleanArray(w * h)
        val rx = kw / 2
        val ry = kh / 2
        for (y in 0 until h) {
            for (x in 0 until w) {
                if (!src[y * w + x]) continue
                val y0 = (y - ry).coerceAtLeast(0)
                val y1 = (y + ry).coerceAtMost(h - 1)
                val x0 = (x - rx).coerceAtLeast(0)
                val x1 = (x + rx).coerceAtMost(w - 1)
                for (yy in y0..y1) {
                    val row = yy * w
                    for (xx in x0..x1) out[row + xx] = true
                }
            }
        }
        return out
    }
}
