package com.example.panelceviri.domain.render

/**
 * Baloncuk metin rengi + dış kontur (stroke) çözümü (#53, #56 Paket 3).
 *
 * Saf piksel matematiği: Android bağımlılığı yoktur, birim testle doğrulanır.
 * Kural: koyu zeminde (luminance < 128) asla siyah yazı basılmaz; açık/açık
 * kontrastlı renk kullanılır. Stroke rengi metin renginin karşıtıdır
 * (koyu yazıya beyaz, açık yazıya siyah).
 */
object BubbleTextStyle {

    const val BLACK: Int = 0xFF000000.toInt()
    const val WHITE: Int = 0xFFFFFFFF.toInt()

    /** Karanlık zemin eşiği (0–255 parlaklık). */
    const val DARK_LUMINANCE_THRESHOLD = 128f

    fun luminance(argb: Int): Float {
        val r = (argb shr 16 and 0xFF).toFloat()
        val g = (argb shr 8 and 0xFF).toFloat()
        val b = (argb and 0xFF).toFloat()
        return 0.299f * r + 0.587f * g + 0.114f * b
    }

    /** Baskın zemine göre metin rengi: koyu zeminde beyaz, açık zeminde siyah. */
    fun resolveTextColor(dominantBgArgb: Int): Int =
        if (luminance(dominantBgArgb) < DARK_LUMINANCE_THRESHOLD) WHITE else BLACK

    /** Dış kontur rengi: koyu yazıya beyaz, açık yazıya siyah. */
    fun strokeColorFor(textColor: Int): Int =
        if (luminance(textColor) < DARK_LUMINANCE_THRESHOLD) WHITE else BLACK

    /**
     * Piksel dizisinin kenar halkasından (2px kenar bandı, adım 2) baskın
     * arka plan rengini ortalar. Örnek yoksa beyaz döner.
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
                sumR += (pixel shr 16 and 0xFF)
                sumG += (pixel shr 8 and 0xFF)
                sumB += (pixel and 0xFF)
                count++
            }
        }
        if (count == 0) return WHITE
        val r = (sumR / count).toInt()
        val g = (sumG / count).toInt()
        val b = (sumB / count).toInt()
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    /** Zemin baskın renginden metin + stroke çifti üretir. */
    fun analyze(dominantBgArgb: Int): Pair<Int, Int> {
        val text = resolveTextColor(dominantBgArgb)
        return text to strokeColorFor(text)
    }
}
