package com.example.panelceviri.domain.analysis

/**
 * Algılama hattı modu (Aşama 13).
 *
 * Mod yalnızca **hangi yerel modellerin kullanılacağını** belirler; orijinal
 * sayfa görseline hiçbir modda yazılmaz. Model dosyaları APK'ya gömülmez,
 * kullanıcı Ayarlar'dan indirir veya SAF ile içe aktarır.
 *
 * - [MLKIT_FALLBACK]: yalnızca ML Kit satır dedektörü (bugünkü güvenli yol).
 * - [BUBBLE_PLUS_MLKIT]: Ascon baloncuk modeli + baloncuk kırpımında ML Kit OCR.
 * - [PADDLE_GROUPED]: PP-OCRv6 det+rec; satır gruplama saf Kotlin'de.
 * - [BUBBLE_PLUS_PADDLE]: Ascon baloncuk modeli + baloncuk kırpımında PaddleOCR.
 */
enum class DetectionPipelineMode(
    val displayName: String,
    val requiresBubbleModel: Boolean,
    val requiresPaddle: Boolean,
) {
    MLKIT_FALLBACK("ML Kit (yedek)", requiresBubbleModel = false, requiresPaddle = false),
    BUBBLE_PLUS_MLKIT("Ascon + ML Kit", requiresBubbleModel = true, requiresPaddle = false),
    PADDLE_GROUPED("PaddleOCR", requiresBubbleModel = false, requiresPaddle = true),
    BUBBLE_PLUS_PADDLE("Ascon + Paddle", requiresBubbleModel = true, requiresPaddle = true);

    /** Modun çalışması için en az bir indirilmiş model gerekir mi? */
    val needsAnyModel: Boolean get() = requiresBubbleModel || requiresPaddle

    companion object {
        fun fromStored(raw: String?): DetectionPipelineMode? =
            entries.firstOrNull { it.name == raw?.trim() }

        /**
         * Aşama 12.2 ayarından göç: `useFallbackDetector=true` yedeği zorluyordu,
         * `false` ise ONNX (baloncuk) + ML Kit OCR yoluydu.
         */
        fun fromLegacyFallback(useFallbackDetector: Boolean): DetectionPipelineMode =
            if (useFallbackDetector) MLKIT_FALLBACK else BUBBLE_PLUS_MLKIT
    }
}
