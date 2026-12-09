package com.example.panelceviri.domain.reader

/**
 * Özel filtre için Android `ColorMatrix` ile uyumlu 4×5 matrisi saf olarak üretir.
 *
 * Değerler `android.graphics.ColorMatrix(float[])` sözleşmesinde döner:
 * RGB katsayıları 0..1 ölçeğinde, öteleme (translation) bileşenleri 0..255 ölçeğindedir.
 * Parlaklık offset'i `brightness * 255f` olarak uygulanır.
 *
 * Sıra: gri tonlama → ters çevirme → parlaklık → RGB/alfa renk bindirme.
 * Bindirme formülü: `out = bindirmeRengi * alfa + giris * (1 - alfa)` (alfa kanalı korunur).
 */
fun readerColorMatrixValues(settings: ReaderSettings): FloatArray {
    val normalized = settings.normalized()

    // Gri tonlama veya identity satır katsayıları.
    val luma = floatArrayOf(0.2126f, 0.7152f, 0.0722f)
    fun baseCoefficients(row: Int): FloatArray =
        if (normalized.grayscale) luma.copyOf() else FloatArray(3).also { it[row] = 1f }

    val brightnessOffset = normalized.brightness * 255f
    val alpha = normalized.overlayAlpha
    val keep = 1f - alpha
    val overlayChannels = floatArrayOf(
        normalized.overlayRed,
        normalized.overlayGreen,
        normalized.overlayBlue,
    )

    val values = FloatArray(20)
    for (row in 0 until 3) {
        val coefficients = baseCoefficients(row)
        val invertSign = if (normalized.invertColors) -1f else 1f
        val baseTranslation = if (normalized.invertColors) 255f else 0f
        for (column in 0 until 3) {
            values[row * 5 + column] = keep * invertSign * coefficients[column]
        }
        // Alfa katsayısı saturasyon/renk satırlarına karışmaz.
        values[row * 5 + 3] = 0f
        values[row * 5 + 4] =
            keep * (baseTranslation + brightnessOffset) + alpha * overlayChannels[row] * 255f
    }
    // Alfa kanalı aynen korunur.
    values[15] = 0f
    values[16] = 0f
    values[17] = 0f
    values[18] = 1f
    values[19] = 0f
    return values
}

/** Filtre tamamen nötr mü? (UI tarafında ColorFilter'ı null geçmek için ipucu.) */
fun ReaderSettings.hasNeutralColorFilter(): Boolean {
    val normalized = normalized()
    return normalized.brightness == 0f &&
        !normalized.grayscale &&
        !normalized.invertColors &&
        normalized.overlayAlpha == 0f
}
