package com.example.panelceviri.domain.render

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
     * Zemin baskın renginden metin + stroke çifti üretir.
     * Açık zeminde stroke null (düz metin); koyu zeminde beyaz metin + siyah stroke.
     * [texturedBackground] true (TELEA/LaMa ile onarılmış dokulu zemin) ise açık
     * zeminde bile net kontrastlı dış kontur üretilir: yazı kaybolmaz.
     */
    fun analyze(dominantBgArgb: Int, texturedBackground: Boolean = false): Pair<Int, Int?> {
        val text = resolveTextColor(dominantBgArgb)
        val darkBackground = luminance(dominantBgArgb) < DARK_LUMINANCE_THRESHOLD
        val stroke = if (darkBackground || texturedBackground) {
            strokeColorFor(text)
        } else {
            null
        }
        return text to stroke
    }
}
