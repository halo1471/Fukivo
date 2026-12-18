package com.example.panelceviri.ml.ocr

import android.graphics.Bitmap
import com.example.panelceviri.domain.analysis.SourceLang

/** Tek OCR sonucu. [confidence] ML Kit güven vermezse null olabilir. */
data class OcrResult(
    val text: String,
    val confidence: Float?,
    val maxLineAngleDeg: Float = 0f,
    val maxLineHeightPx: Int = 0,
    /** AUTO modda seçilen script (teşhis için; davranışa etkisi yok). */
    val script: String? = null,
    /** Sonucu üreten OCR motoru (teşhis için: ML_KIT / PADDLE_ONNX). */
    val engine: String? = null,
    /** Uzun panel birden fazla parçaya bölünerek okundu (Baberu akıllı parçalama). */
    val chunked: Boolean = false,
) {
    val isLowConfidence: Boolean get() = confidence != null && confidence < LOW_CONFIDENCE_THRESHOLD
    val isEffectivelyEmpty: Boolean get() = text.isBlank() || (confidence != null && confidence < 0.35f)

    companion object {
        const val LOW_CONFIDENCE_THRESHOLD = 0.60f
    }
}

interface OcrEngine {
    suspend fun recognize(bitmap: Bitmap, sourceLang: SourceLang): OcrResult
}

/**
 * AUTO dil seçimi saf mantığı: Latin baskınken düşük güvenli CJK kayması engellenir.
 * Latin oranı yüksekse (≥0.35) veya metin Latin harf içerip güven düşükse Latin korunur;
 * aksi halde CJK adayı denenebilir.
 */
object ScriptDetector {

    const val LATIN_DOMINANT_RATIO = 0.35f

    fun shouldKeepLatin(text: String, confidence: Float?): Boolean {
        if (text.isBlank()) return false
        val latinRatio = com.example.panelceviri.domain.analysis.DetectionPolicy.latinLetterRatio(text)
        if (latinRatio >= LATIN_DOMINANT_RATIO) return true
        // Düşük güvenli ama Latin içeren sonuç CJK'ya kaydırılmaz.
        val lowConfidence = confidence == null || confidence < 0.40f
        return lowConfidence && latinRatio > 0.15f
    }

    fun resolveAutoScript(text: String, confidence: Float?): SourceLang =
        if (shouldKeepLatin(text, confidence)) SourceLang.LATIN else SourceLang.KOREAN
}

/** İkinci geçiş OCR aday seçimi: metin uzunluğu + harf oranı + güven. */
object OcrSecondPassSelector {

    /** Tek token içinde Latin + CJK/Hangul karışımı: script halüsinasyonu (ör. 에ATTER). */
    private val CJK_TOKEN = Regex("[\\u1100-\\u11FF\\u3040-\\u30FF\\u3130-\\u318F\\u3400-\\u9FFF\\uAC00-\\uD7AF]")
    private val LATIN_TOKEN = Regex("[A-Za-z]")

    fun hasMixedScriptToken(text: String): Boolean =
        text.split(Regex("\\s+")).any { token ->
            CJK_TOKEN.containsMatchIn(token) && LATIN_TOKEN.containsMatchIn(token)
        }

    fun score(result: OcrResult): Float {
        val letterRatio = com.example.panelceviri.domain.analysis.DetectionPolicy.letterRatio(result.text)
        val length = result.text.trim().length.toFloat()
        val confidence = result.confidence ?: 0.5f
        // Rakam gürültülü aday (örn. "BE 60 SURE", "I5") uzun olsa bile
        // temiz adayın gerisinde kalır.
        val digitNoisePenalty = if (OcrTextCleaner.hasSuspiciousDigitNoise(result.text)) 0.60f else 1f
        // Aynı token içinde Latin + CJK karışımı bariz halüsinasyondur.
        val mixedScriptPenalty = if (hasMixedScriptToken(result.text)) 0.35f else 1f
        return length * letterRatio * (0.5f + confidence) * digitNoisePenalty * mixedScriptPenalty
    }

    fun chooseBest(candidates: List<OcrResult>): OcrResult? =
        candidates.maxByOrNull { score(it) }?.takeIf { it.text.isNotBlank() }

    fun needsSecondPass(result: OcrResult): Boolean =
        result.isEffectivelyEmpty || result.isLowConfidence
}
