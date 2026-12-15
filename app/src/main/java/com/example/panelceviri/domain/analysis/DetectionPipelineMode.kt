package com.example.panelceviri.domain.analysis

/**
 * Algılama hattı modu (Aşama 13, 5 mod + tam izolasyon).
 *
 * Mod yalnızca **hangi yerel sınıfların/modellerin kullanılacağını** belirler;
 * orijinal sayfa görseline hiçbir modda yazılmaz. Model dosyaları APK'ya
 * gömülmez, kullanıcı Ayarlar'dan indirir veya SAF ile içe aktarır.
 *
 * - [ONNX_MLKIT]: eski ana dedektör (APK asset ONNX) + ML Kit OCR. Yalnız
 *   asset varsa aktif; yoksa resolver loglayıp [MLKIT_FALLBACK]'a düşer.
 * - [MLKIT_FALLBACK]: yalnızca ML Kit satır dedektörü (güvenli yol).
 * - [ASCON_MLKIT]: Ascon baloncuk modeli + baloncuk kırpımında ML Kit OCR.
 * - [PADDLE_GROUPED]: PP-OCRv6 det+rec; satır gruplama saf Kotlin'de.
 * - [BUBBLE_PLUS_PADDLE]: Ascon baloncukları içinde Paddle det tek-satır
 *   şeritleri + batch-8 rec (çok satırlı kırpım doğrudan 48 px Rec'e verilmez).
 */
enum class DetectionPipelineMode(
    val displayName: String,
    val requiresBubbleModel: Boolean,
    val requiresPaddle: Boolean,
    val requiresLegacyOnnxAsset: Boolean = false,
) {
    ONNX_MLKIT("ONNX + ML Kit (Eski Ana)", requiresBubbleModel = false, requiresPaddle = false, requiresLegacyOnnxAsset = true),
    MLKIT_FALLBACK("ML Kit (yedek)", requiresBubbleModel = false, requiresPaddle = false),
    ASCON_MLKIT("Ascon + ML Kit", requiresBubbleModel = true, requiresPaddle = false),
    PADDLE_GROUPED("PaddleOCR", requiresBubbleModel = false, requiresPaddle = true),
    BUBBLE_PLUS_PADDLE("Ascon + PaddleOCR", requiresBubbleModel = true, requiresPaddle = true);

    /** Modun çalışması için en az bir indirilmiş model gerekir mi? */
    val needsAnyModel: Boolean get() = requiresBubbleModel || requiresPaddle

    companion object {
        /** Aşama 13.1/13.2'de depolanan eski ad; Ascon + ML Kit'e eşlenir. */
        const val LEGACY_BUBBLE_PLUS_MLKIT = "BUBBLE_PLUS_MLKIT"

        fun fromStored(raw: String?): DetectionPipelineMode? {
            val trimmed = raw?.trim()
            if (trimmed == LEGACY_BUBBLE_PLUS_MLKIT) return ASCON_MLKIT
            return entries.firstOrNull { it.name == trimmed }
        }

        /**
         * Aşama 12.2 ayarından göç: `useFallbackDetector=true` yedeği zorluyordu,
         * `false` ise Ascon + ML Kit yoluyordu.
         */
        fun fromLegacyFallback(useFallbackDetector: Boolean): DetectionPipelineMode =
            if (useFallbackDetector) MLKIT_FALLBACK else ASCON_MLKIT
    }
}
