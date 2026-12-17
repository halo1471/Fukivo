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
        minPadPx: Int = 4,
    ): BubbleBox {
        // Küçük kutularda oran çok küçük kalır; en az 4 px taban payı korunur
        // (komşu sınırı yine keser, hedef kutu her zaman tam kapsanır).
        val padX = max(minPadPx, (target.width * paddingFraction).roundToInt())
        val padY = max(minPadPx, (target.height * paddingFraction).roundToInt())
        var left = target.left - padX
        var top = target.top - padY
        var right = target.right + padX
        var bottom = target.bottom + padY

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
        // Komşu kutu hedefle örtüşüyorsa padding hedef kutunun İÇİNE daralabilir;
        // kırpım hedefi her zaman tam içermeli (metin kesilmesin).
        left = min(left, target.left)
        top = min(top, target.top)
        right = max(right, target.right)
        bottom = max(bottom, target.bottom)
        return BubbleBox.of(left, top, right, bottom).clampTo(pageWidth, pageHeight)
    }

    fun edgeBandPx(pageHeight: Int): Int = max(4, (pageHeight * 0.005f).roundToInt())

    /** Salt-okuma sızıntı teşhisi; varsayılan null. */
    fun interface LeakTraceObserver {
        fun onLeakTrace(bubble: DetectedBubble, bandPx: Int, eliminated: Boolean)
    }

    /**
     * Dilim kenar bandına sızan ince şeritleri eler: iç dilim kenarına değen
     * ve bant yüksekliğinden ince kutular kesilmiş parça artığı sayılır.
     */
    fun filterEdgeBandLeaks(
        boxes: List<DetectedBubble>,
        pageHeight: Int,
        observer: LeakTraceObserver? = null,
    ): List<DetectedBubble> {
        val band = edgeBandPx(pageHeight)
        return boxes.filter { bubble ->
            val leak = bubble.touchesInternalEdge && bubble.box.height <= band
            observer?.onLeakTrace(bubble, band, leak)
            !leak
        }
    }

    fun isEdgeBandLeak(bubble: DetectedBubble, pageHeight: Int): Boolean =
        bubble.touchesInternalEdge && bubble.box.height <= edgeBandPx(pageHeight)

    /** Koyu kenar bileşenleri için parlaklık eşiği (panel çizgisi/kontur ~siyah). */
    const val EDGE_DARK_LUM_THRESHOLD = 80f

    /** Kenara bağlı koyu bileşenler kırpımın %30'undan büyükse (koyu zemin) maskeleme yapılmaz. */
    const val EDGE_MASK_MAX_FRACTION = 0.30f

    /**
     * OCR kırpımının kenarlarına bitişik koyu sürekli bileşenleri (panel
     * çizgisi, kırpım kenarından giren baloncuk konturu) beyazla maskeler;
     * böylece kenardaki çizgi OCR'da harf diye okunmaz. İçerideki gerçek
     * harf gliflerine dokunulmaz: yalnız kenardan bağlı koyu bileşenler
     * boyanır ve bileşen kırpımın %30'undan büyükse hiçbiri boyanmaz.
     */
    fun maskEdgeConnectedDark(
        pixels: IntArray,
        width: Int,
        height: Int,
        darkLumThreshold: Float = EDGE_DARK_LUM_THRESHOLD,
        maxFraction: Float = EDGE_MASK_MAX_FRACTION,
        protect: BubbleBox? = null,
    ): IntArray {
        if (width <= 0 || height <= 0 || pixels.size < width * height) return pixels
        val visited = BooleanArray(width * height)
        val queue = IntArray(width * height)
        var head = 0
        var tail = 0
        // Korumalı bölge (hedef baloncuk dikdörtgeni) bariyerdir: kenara değen
        // harf glifleri de maskelenmez; yalnız bölgenin dışındaki kenar bileşenleri boyanır.
        fun isProtected(index: Int): Boolean {
            if (protect == null) return false
            val x = index % width
            val y = index / width
            return x in protect.left until protect.right && y in protect.top until protect.bottom
        }
        fun isDark(index: Int): Boolean {
            val pixel = pixels[index]
            val lum = 0.299f * ((pixel shr 16 and 0xFF)) +
                0.587f * ((pixel shr 8 and 0xFF)) +
                0.114f * ((pixel and 0xFF))
            return lum <= darkLumThreshold
        }
        fun seed(index: Int) {
            if (!visited[index] && !isProtected(index) && isDark(index)) {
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
        if (tail == 0) return pixels
        if (tail.toFloat() / (width * height).toFloat() > maxFraction) return pixels
        val masked = pixels.copyOf()
        for (i in 0 until tail) {
            masked[queue[i]] = WHITE_PIXEL
        }
        return masked
    }

    /** Bitmap sürümü: sahip olunan geçici kırpımı yerinde maskeler. */
    fun maskEdgeDarkContours(bitmap: android.graphics.Bitmap, protect: BubbleBox? = null): android.graphics.Bitmap {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return bitmap
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val masked = maskEdgeConnectedDark(pixels, bitmap.width, bitmap.height, protect = protect)
        if (masked !== pixels) {
            bitmap.setPixels(masked, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        }
        return bitmap
    }

    private const val WHITE_PIXEL = 0xFFFFFFFF.toInt()
}
