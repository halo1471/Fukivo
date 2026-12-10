package com.example.panelceviri.domain.translation

/**
 * Kirpilmis baloncuk gorselinin gonderilip gonderilmeyecegine karar verir.
 *
 * Kesin kurallar:
 * - Gorsel yalnizca kullanici acikca izin verdiyse gonderilir.
 * - Motor gorsel desteklemiyorsa hic gonderilmez.
 * - Yalnizca kirpilmis baloncuk; tam sayfa/tam ekran asla.
 * - En uzun kenar 768 px'i asamaz.
 */
object BubbleImagePolicy {

    const val MAX_LONG_EDGE = 768
    const val JPEG_QUALITY = 80
    const val AUTO_FALLBACK_CONFIDENCE = 0.40f

    /**
     * Baloncuk gorselinin istege dahil edilip edilmeyecegini dondurur.
     * Uygun olmayan gorsel `null` yapilir, boyut sinirlari asilirsa kirpilir.
     */
    fun sanitize(
        bubble: TranslationBubble,
        settings: TranslationSettings,
        supportsVision: Boolean,
    ): TranslationBubble {
        val image = bubble.croppedImage
        if (image == null) return bubble

        val allowed = when {
            !supportsVision -> false
            !settings.imageSendingEnabled -> false
            !settings.imageSendingConsent -> false
            settings.mode == TranslationMode.TEXT_ONLY -> false
            settings.mode == TranslationMode.AUTO_FALLBACK ->
                bubble.ocrConfidence < AUTO_FALLBACK_CONFIDENCE
            settings.mode == TranslationMode.IMAGE_AND_TEXT -> true
            else -> false
        }

        if (!allowed) return bubble.copy(croppedImage = null)
        if (image.longestEdge <= MAX_LONG_EDGE) return bubble.copy(croppedImage = image)

        // Boyut sinirini asan gorsel gonderilmez; onceden olceklendirilmis olmali.
        return bubble.copy(croppedImage = null)
    }

    fun hasSendableImage(bubble: TranslationBubble): Boolean =
        bubble.croppedImage != null && bubble.croppedImage.longestEdge <= MAX_LONG_EDGE
}
