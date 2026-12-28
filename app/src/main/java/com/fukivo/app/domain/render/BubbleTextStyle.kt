package com.fukivo.app.domain.render

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Baloncuk metin rengi + dış kontur (stroke) çözümü (#53, #56 Paket 3).
 *
 * Zemin rengi, şeffaf (alpha) piksellerden DEĞİL gerçek baskın zeminden
 * (InpaintPixelCore.dominantBg) alınır. Açık zeminde (lum >= 110) metin her
 * zaman düz #111111 ve stroke yoktur; beyaz metin + siyah stroke yalnızca
 * gerçekten koyu zeminde (lum < 110) kullanılır.
 *
 * Saf piksel matematiği: Android bağımlılığı yoktur, birim testle doğrulanır.
 */
object BubbleTextStyle {

    const val BLACK: Int = 0xFF000000.toInt()
    const val WHITE: Int = 0xFFFFFFFF.toInt()

    /** Açık zemin düz metin rengi. */
    const val DARK_TEXT: Int = 0xFF111111.toInt()

    /** Koyu zemin eşiği (0–255 parlaklık); altında beyaz metin + stroke. */
    const val DARK_LUMINANCE_THRESHOLD = 110f

    fun luminance(argb: Int): Float {
        val r = (argb shr 16 and 0xFF).toFloat()
        val g = (argb shr 8 and 0xFF).toFloat()
        val b = (argb and 0xFF).toFloat()
        return 0.299f * r + 0.587f * g + 0.114f * b
    }

    /** Baskın zemine göre metin rengi: koyu zeminde beyaz, açık zeminde #111111. */
    fun resolveTextColor(dominantBgArgb: Int): Int =
        if (luminance(dominantBgArgb) < DARK_LUMINANCE_THRESHOLD) WHITE else DARK_TEXT

    /** Dış kontur rengi: koyu yazıya beyaz, açık yazıya siyah. */
    fun strokeColorFor(textColor: Int): Int =
        if (luminance(textColor) < DARK_LUMINANCE_THRESHOLD) WHITE else BLACK

    /**
     * Piksel dizisinin kenar halkasından (2px kenar bandı, adım 2) baskın
     * arka plan rengini ortalar. Şeffaf (alpha < 128) pikseller yok sayılır;
     * hiç opak piksel yoksa beyaz döner (açık zemin varsayılanı).
     */
    fun dominantBorderColor(pixels: IntArray, width: Int, height: Int): Int {
        if (width <= 0 || height <= 0 || pixels.size < width * height) return WHITE
        val inset = 2
        var count = 0
        var sumR = 0L
        var sumG = 0L
        var sumB = 0L
        for (y in 0 until height step 2) {
            for (x in 0 until width step 2) {
                val onBorder = x < inset || y < inset || x >= width - inset || y >= height - inset
                if (!onBorder) continue
                val pixel = pixels[y * width + x]
                if ((pixel ushr 24) < 128) continue
                sumR += (pixel shr 16 and 0xFF)
                sumG += (pixel shr 8 and 0xFF)
                sumB += (pixel and 0xFF)
                count++
            }
        }
        // Yama kenarı şeffafsa (normal inpaint yamaları yalnız maskeli içi opak taşır),
        // tüm bitmap içindeki opak piksellerin ortalama rengini al.
        if (count < 8) {
            var allCount = 0
            var allR = 0L
            var allG = 0L
            var allB = 0L
            for (i in pixels.indices step 2) {
                val pixel = pixels[i]
                if ((pixel ushr 24) < 128) continue
                allR += (pixel shr 16 and 0xFF)
                allG += (pixel shr 8 and 0xFF)
                allB += (pixel and 0xFF)
                allCount++
            }
            if (allCount > 0) {
                return (0xFF shl 24) or
                    ((allR / allCount).toInt() shl 16) or
                    ((allG / allCount).toInt() shl 8) or
                    (allB / allCount).toInt()
            }
            if (count == 0) return WHITE
        }
        val r = (sumR / count).toInt()
        val g = (sumG / count).toInt()
        val b = (sumB / count).toInt()
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    /**
     * Maskedeki (harf) piksellerden baskın doygun renkli mürekkebi örnekler.
     * Siyah/gri/beyaz normal yazıda, renk oranı düşükse, doygun pikseller tek bir
     * dar tonda kümelenmiyorsa veya saf siyah harfler baskınsa null döner; böylece
     * mevcut DARK_TEXT/WHITE davranışı değişmez ve sızan renkli arka plan siyah
     * harfleri boyamaz.
     */
    fun sampleChromaticInkColor(
        pixels: IntArray,
        mask: BooleanArray,
        dominantBgArgb: Int,
    ): Int? {
        val count = min(pixels.size, mask.size)
        var letterPixels = 0
        var darkNeutralPixels = 0
        var chromaticPixels = 0
        val binCount = IntArray(HUE_BINS)
        val binR = LongArray(HUE_BINS)
        val binG = LongArray(HUE_BINS)
        val binB = LongArray(HUE_BINS)
        for (i in 0 until count) {
            if (!mask[i]) continue
            val pixel = pixels[i]
            if ((pixel ushr 24) < 128) continue
            if (colorDistance(pixel, dominantBgArgb) <= INK_BG_DISTANCE) continue
            letterPixels++
            val r = (pixel shr 16) and 0xFF
            val g = (pixel shr 8) and 0xFF
            val b = pixel and 0xFF
            val hi = max(r, max(g, b))
            val lo = min(r, min(g, b))
            val chroma = hi - lo
            val saturation = if (hi > 0) chroma / hi.toFloat() else 0f
            if (chroma < BLACK_GLYPH_MAX_CHROMA && luminance(pixel) < BLACK_GLYPH_MAX_LUMINANCE) {
                darkNeutralPixels++
            }
            if (chroma >= INK_MIN_CHROMA && saturation >= INK_MIN_SATURATION) {
                chromaticPixels++
                val bin = hueBin(r, g, b)
                binCount[bin]++
                binR[bin] += r
                binG[bin] += g
                binB[bin] += b
            }
        }
        if (letterPixels == 0 || chromaticPixels < INK_MIN_CHROMATIC_PIXELS) return null
        if (chromaticPixels.toFloat() / letterPixels < INK_MIN_CHROMATIC_RATIO) return null
        // Koyu nötr glifler baskınsa (beyaz baloncuk + siyah yazı) sızan renkli
        // arka plan çizgileri mürekkep rengi sayılmaz.
        if (darkNeutralPixels > 0 &&
            (darkNeutralPixels >= chromaticPixels ||
                darkNeutralPixels * 4 >= letterPixels)
        ) {
            return null
        }
        var dominantBin = 0
        for (bin in 1 until HUE_BINS) {
            if (binCount[bin] > binCount[dominantBin]) dominantBin = bin
        }
        var clusterCount = 0
        var sumR = 0L
        var sumG = 0L
        var sumB = 0L
        for (offset in -1..1) {
            val bin = (dominantBin + offset + HUE_BINS) % HUE_BINS
            clusterCount += binCount[bin]
            sumR += binR[bin]
            sumG += binG[bin]
            sumB += binB[bin]
        }
        val minCluster = max(
            INK_MIN_CHROMATIC_PIXELS,
            kotlin.math.ceil(chromaticPixels * INK_MIN_HUE_CLUSTER_RATIO).toInt(),
        )
        if (clusterCount < minCluster) return null
        var r = (sumR / clusterCount).toInt()
        var g = (sumG / clusterCount).toInt()
        var b = (sumB / clusterCount).toInt()
        val sampled = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        // Çok karanlık mürekkep zemin üstünde kaybolmasın: hafif parlaklık güvenliği.
        val lum = luminance(sampled)
        if (lum < INK_MIN_READABLE_LUMINANCE) {
            val factor = min(1.8f, INK_MIN_READABLE_LUMINANCE / max(lum, 1f))
            r = (r * factor).toInt().coerceIn(0, 255)
            g = (g * factor).toInt().coerceIn(0, 255)
            b = (b * factor).toInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun hueBin(r: Int, g: Int, b: Int): Int {
        val hi = max(r, max(g, b))
        val lo = min(r, min(g, b))
        val delta = hi - lo
        if (delta == 0) return 0
        val rawHue = when (hi) {
            r -> ((g - b).toFloat() / delta) * 60f
            g -> 120f + ((b - r).toFloat() / delta) * 60f
            else -> 240f + ((r - g).toFloat() / delta) * 60f
        }
        val hue = ((rawHue % 360f) + 360f) % 360f
        return (hue / (360f / HUE_BINS)).toInt().coerceIn(0, HUE_BINS - 1)
    }

    /**
     * Zemin baskın renginden metin + stroke çifti üretir.
     * Açık zeminde stroke null (düz metin); koyu zeminde beyaz metin + siyah stroke.
     * [texturedBackground] true (TELEA/LaMa ile onarılmış dokulu zemin) ise açık
     * zeminde bile net kontrastlı dış kontur üretilir: yazı kaybolmaz.
     * [sampledInkColor] doluysa metin bu renkle çizilir ve her zaman yüksek
     * kontrastlı zıt bir dış kontur seçilir.
     */
    fun analyze(
        dominantBgArgb: Int,
        texturedBackground: Boolean = false,
        sampledInkColor: Int? = null,
    ): Pair<Int, Int?> {
        if (sampledInkColor != null) {
            return sampledInkColor to contrastingStrokeColor(sampledInkColor, dominantBgArgb)
        }
        val text = resolveTextColor(dominantBgArgb)
        val darkBackground = luminance(dominantBgArgb) < DARK_LUMINANCE_THRESHOLD
        val stroke = if (darkBackground || texturedBackground) {
            strokeColorFor(text)
        } else {
            null
        }
        return text to stroke
    }

    private fun contrastingStrokeColor(textColor: Int, background: Int): Int {
        val blackScore = contrastRatio(textColor, BLACK) + contrastRatio(background, BLACK)
        val whiteScore = contrastRatio(textColor, WHITE) + contrastRatio(background, WHITE)
        return if (whiteScore > blackScore) WHITE else BLACK
    }

    private fun contrastRatio(a: Int, b: Int): Float {
        val la = relativeLuminance(a)
        val lb = relativeLuminance(b)
        val lighter = max(la, lb)
        val darker = min(la, lb)
        return (lighter + 0.05f) / (darker + 0.05f)
    }

    private fun relativeLuminance(argb: Int): Float {
        fun channel(value: Int): Float {
            val c = value / 255f
            return if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
        }
        val r = channel((argb shr 16) and 0xFF)
        val g = channel((argb shr 8) and 0xFF)
        val b = channel(argb and 0xFF)
        return 0.2126f * r + 0.7152f * g + 0.0722f * b
    }

    private fun colorDistance(a: Int, b: Int): Float {
        val dr = ((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)
        val dg = ((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)
        val db = (a and 0xFF) - (b and 0xFF)
        val rgb = sqrt((dr * dr + dg * dg + db * db).toFloat())
        return rgb + 0.5f * abs(chroma(a) - chroma(b))
    }

    private fun chroma(argb: Int): Int {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return max(r, max(g, b)) - min(r, min(g, b))
    }

    private const val INK_BG_DISTANCE = 56f
    private const val INK_MIN_CHROMA = 55
    private const val INK_MIN_SATURATION = 0.38f
    private const val INK_MIN_CHROMATIC_PIXELS = 24
    private const val INK_MIN_CHROMATIC_RATIO = 0.35f
    private const val INK_MIN_READABLE_LUMINANCE = 42f
    private const val HUE_BINS = 24
    private const val INK_MIN_HUE_CLUSTER_RATIO = 0.70f
    private const val BLACK_GLYPH_MAX_LUMINANCE = 45f
    private const val BLACK_GLYPH_MAX_CHROMA = 45
}
