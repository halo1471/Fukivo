package com.example.panelceviri.ml.detection

import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.DetectedBubble
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** OCR sızıntı korumaları: padding komşu sınırı, dilim kenar bandı. */
object BubbleLeakGuard {

    /** Padding oranı: kutu genişliği/yüksekliğinin %8'i. */
    const val PADDING_FRACTION = 0.08f

    /**
     * %8 padding'i komşu kutu sınırında keser ve sayfa sınırına kenetler.
     * OCR kırpması bu fonksiyonla genişletilir; komşu baloncuğun metni
     * bu kutunun OCR'ına sızamaz.
     */
    fun clampPaddingAgainstNeighbors(
        target: BubbleBox,
        neighbors: List<BubbleBox>,
        pageWidth: Int,
        pageHeight: Int,
        paddingFraction: Float = PADDING_FRACTION,
    ): BubbleBox {
        var left = target.left - (target.width * paddingFraction).roundToInt()
        var top = target.top - (target.height * paddingFraction).roundToInt()
        var right = target.right + (target.width * paddingFraction).roundToInt()
        var bottom = target.bottom + (target.height * paddingFraction).roundToInt()

        for (neighbor in neighbors) {
            if (neighbor == target) continue
            // Yatayda komşu ise sol/sağ kenarı komşu sınırında kes.
            val overlapsY = top < neighbor.bottom && bottom > neighbor.top
            if (overlapsY && neighbor.left >= target.centerX) {
                right = min(right, neighbor.left)
            }
            if (overlapsY && neighbor.right <= target.centerX) {
                left = max(left, neighbor.right)
            }
            // Dikeyde komşu ise üst/alt kenarı komşu sınırında kes.
            val overlapsX = left < neighbor.right && right > neighbor.left
            if (overlapsX && neighbor.top >= target.centerY) {
                bottom = min(bottom, neighbor.top)
            }
            if (overlapsX && neighbor.bottom <= target.centerY) {
                top = max(top, neighbor.bottom)
            }
        }
        return BubbleBox.of(left, top, right, bottom).clampTo(pageWidth, pageHeight)
    }

    fun edgeBandPx(pageHeight: Int): Int = max(4, (pageHeight * 0.005f).roundToInt())

    /**
     * Dilim kenar bandına sızan ince şeritleri eler: iç dilim kenarına değen
     * ve bant yüksekliğinden ince kutular kesilmiş parça artığı sayılır.
     */
    fun filterEdgeBandLeaks(boxes: List<DetectedBubble>, pageHeight: Int): List<DetectedBubble> {
        val band = edgeBandPx(pageHeight)
        return boxes.filter { bubble ->
            !(bubble.touchesInternalEdge && bubble.box.height <= band)
        }
    }

    fun isEdgeBandLeak(bubble: DetectedBubble, pageHeight: Int): Boolean =
        bubble.touchesInternalEdge && bubble.box.height <= edgeBandPx(pageHeight)

    /** Koyu kenar bileşenleri için parlaklık eşiği (panel çizgisi/kontur ~siyah). */
    const val EDGE_DARK_LUM_THRESHOLD = 80f

    /**
     * Kenara bağlı koyu bileşenlerin kırpımdaki toplam oranı bu eşiği aşarsa
     * maskeleme yapılmaz (koyu zeminli baloncuk gibi geniş koyu alanlar
     * gerçek içeriktir; kenardaki ince kontur/çizgi ise kırpım alanının
     * küçük bölümüdür).
     */
    const val EDGE_MASK_MAX_FRACTION = 0.30f

    /**
     * OCR kırpımının kenarlarına bitişik koyu sürekli bileşenleri (panel
     * çizgisi, kırpım kenarından giren baloncuk konturu) beyazla maskeler;
     * böylece kenardaki çizgi OCR'da "s/o" harfi diye okunmaz (Foto 1-2:
     * "sOYOURE / BROTHERo"). İçerideki gerçek harf gliflerine dokunulmaz:
     * yalnız kenardan bağlı koyu bileşenler boyanır ve bileşen kırpımın
     * %30'undan büyükse (koyu zemin) hiçbiri boyanmaz. Saf fonksiyon; birim
     * test edilebilir.
     */
    fun maskEdgeConnectedDark(
        pixels: IntArray,
        width: Int,
        height: Int,
        darkLumThreshold: Float = EDGE_DARK_LUM_THRESHOLD,
        maxFraction: Float = EDGE_MASK_MAX_FRACTION,
    ): IntArray {
        if (width <= 0 || height <= 0 || pixels.size < width * height) return pixels
        val visited = BooleanArray(width * height)
        val queue = IntArray(width * height)
        var head = 0
        var tail = 0
        fun isDark(index: Int): Boolean {
            val pixel = pixels[index]
            val lum = 0.299f * ((pixel shr 16 and 0xFF)) +
                0.587f * ((pixel shr 8 and 0xFF)) +
                0.114f * ((pixel and 0xFF))
            return lum <= darkLumThreshold
        }
        fun seed(index: Int) {
            if (!visited[index] && isDark(index)) {
                visited[index] = true
                queue[tail++] = index
            }
        }
        for (x in 0 until width) {
            seed(x)
            seed((height - 1) * width + x)
        }
        for (y in 0 until height) {
            seed(y * width)
            seed(y * width + (width - 1))
        }
        while (head < tail) {
            val index = queue[head++]
            val x = index % width
            val y = index / width
            if (x > 0) seed(index - 1)
            if (x + 1 < width) seed(index + 1)
            if (y > 0) seed(index - width)
            if (y + 1 < height) seed(index + width)
        }
        val visitedCount = tail
        if (visitedCount == 0) return pixels
        if (visitedCount.toFloat() / (width * height).toFloat() > maxFraction) return pixels
        val masked = pixels.copyOf()
        for (i in 0 until tail) {
            masked[queue[i]] = WHITE_PIXEL
        }
        return masked
    }

    /** Bitmap sürümü: sahip olunan geçici kırpımı yerinde maskeler. */
    fun maskEdgeDarkContours(bitmap: android.graphics.Bitmap): android.graphics.Bitmap {
        if (bitmap.width <= 0 || bitmap.height <= 0) return bitmap
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val masked = maskEdgeConnectedDark(pixels, bitmap.width, bitmap.height)
        if (masked !== pixels) {
            bitmap.setPixels(masked, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        }
        return bitmap
    }

    private const val WHITE_PIXEL = 0xFFFFFFFF.toInt()
}
