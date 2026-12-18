package com.example.panelceviri.ml.ocr

import android.graphics.Bitmap
import com.example.panelceviri.data.analysis.DetectionSettingsStore
import com.example.panelceviri.domain.analysis.DetectionPolicy
import com.example.panelceviri.domain.analysis.SourceLang
import javax.inject.Inject
import javax.inject.Singleton

/** OCR yönlendirme kararı (saf; JVM'de test edilir). */
enum class OcrRoute { PADDLE, ML_KIT, BABERU }

/**
 * Ayar anahtarına göre OCR motorunu seçer:
 * - `ocr_engine_mode = PADDLE_ONNX` ve model asset'te varsa PaddleOCR,
 * - `BABERU_ONNX` ve model indirildiyse Baberu OCR (Korece hariç),
 * - `ML_KIT`, model yoksa veya Korece seçiliyse ML Kit.
 *
 * AUTO modda Paddle sonucu boş/çok düşük güvenliyse ML Kit'e de sorulur ve en iyi
 * aday seçilir. [useEngineForTest] ADIM 4B A/B kıyaslaması için geçici motor
 * takmaya izin verir; kalıcı ayara dokunmaz.
 */
@Singleton
class DelegatingOcrEngine @Inject constructor(
    private val detectionSettings: DetectionSettingsStore,
    private val paddle: PaddleOcrEngine,
    private val baberu: BaberuOcrEngine,
    private val mlKit: MlKitOcrEngine,
) : OcrEngine {

    @Volatile
    private var overrideForTest: OcrEngine? = null

    /** Son yönlendirme kararı (teşhis/benchmark için; davranışa etkisi yok). */
    @Volatile
    var lastRoute: OcrRoute? = null
        private set

    fun useEngineForTest(engine: OcrEngine?) {
        overrideForTest = engine
    }

    override suspend fun recognize(bitmap: Bitmap, sourceLang: SourceLang): OcrResult {
        overrideForTest?.let {
            lastRoute = null
            return it.recognize(bitmap, sourceLang)
        }
        val mode = runCatching { detectionSettings.ocrEngineModeNow() }.getOrDefault(MODE_PADDLE)
        val performanceMode = runCatching { detectionSettings.performanceModeNow() }
            .getOrDefault(com.example.panelceviri.data.analysis.DetectionSettingsStore.DEFAULT_PERFORMANCE_MODE)
        val paddleAvailable = runCatching { paddle.isAvailable() }.getOrDefault(false)
        val baberuAvailable = runCatching { baberu.isAvailable() }.getOrDefault(false)
        val route = decideRoute(
            sourceLang,
            paddleAvailable,
            mode,
            baberuAvailable,
            batterySaver = performanceMode ==
                com.example.panelceviri.data.analysis.DetectionSettingsStore.PERFORMANCE_BATTERY_SAVER,
        )
        lastRoute = route
        return when (route) {
            OcrRoute.ML_KIT -> mlKit.recognize(bitmap, sourceLang)
            OcrRoute.BABERU -> {
                val baberuResult = baberu.recognize(bitmap, sourceLang)
                if (needsMlKitFallback(baberuResult, sourceLang)) {
                    chooseBaberuResult(baberuResult, mlKit.recognize(bitmap, sourceLang), sourceLang)
                } else {
                    baberuResult
                }
            }
            OcrRoute.PADDLE -> {
                val result = paddle.recognize(bitmap, sourceLang)
                if (sourceLang == SourceLang.AUTO && result.isEffectivelyEmpty) {
                    val fallback = mlKit.recognize(bitmap, sourceLang)
                    OcrSecondPassSelector.chooseBest(listOf(result, fallback)) ?: result
                } else {
                    result
                }
            }
        }
    }

    companion object {
        const val MODE_PADDLE = "PADDLE_ONNX"
        const val MODE_ML_KIT = "ML_KIT"
        const val MODE_BABERU = "BABERU_ONNX"

        fun decideRoute(
            sourceLang: SourceLang,
            paddleAvailable: Boolean,
            mode: String,
            baberuAvailable: Boolean = false,
            batterySaver: Boolean = false,
        ): OcrRoute = when {
            // Pil tasarrufu: agir ONNX OCR atlanir, hizli ML Kit.
            batterySaver -> OcrRoute.ML_KIT
            mode == MODE_BABERU ->
                if (!baberuAvailable || sourceLang == SourceLang.KOREAN) OcrRoute.ML_KIT else OcrRoute.BABERU
            mode != MODE_PADDLE -> OcrRoute.ML_KIT
            !paddleAvailable -> OcrRoute.ML_KIT
            sourceLang == SourceLang.KOREAN ||
                sourceLang == SourceLang.JAPANESE ||
                sourceLang == SourceLang.CHINESE -> OcrRoute.ML_KIT
            else -> OcrRoute.PADDLE
        }

        /** Metinde Japonca kana veya CJK/Hangul ideografik karakter var mı? */
        fun hasCjk(text: String): Boolean = text.any { ch ->
            ch.code in 0x3040..0x30FF || ch.code in 0x31F0..0x31FF ||
                ch.code in 0x3400..0x9FFF || ch.code in 0xF900..0xFAFF ||
                ch.code in 0x1100..0x11FF || ch.code in 0xAC00..0xD7AF
        }

        /**
         * Yalnızca kısa kana/sembolden oluşan metin (ör. `ン`, `そういえば、`):
         * boş/doku kırpımında Baberu halüsinasyonu olabilir.
         */
        fun isShortKanaOnly(text: String): Boolean {
            val meaningful = text.filterNot { it.isWhitespace() || !it.isLetterOrDigit() }
            if (meaningful.isEmpty() || meaningful.length > 6) return false
            return meaningful.all { ch ->
                ch.code in 0x3040..0x30FF || ch.code in 0x31F0..0x31FF || ch.code in 0xFF66..0xFF9D
            }
        }

        /**
         * Baberu sonucu için ML Kit çapraz kontrolü gerekli mi?
         * - boş veya yalnızca noktalama (kartvizit/çok küçük baskı),
         * - LATIN modunda CJK halüsinasyonu (Latin oranı < 0.30),
         * - AUTO modunda kısa kana halüsinasyonu.
         */
        fun needsMlKitFallback(result: OcrResult, sourceLang: SourceLang): Boolean {
            if (result.text.isBlank() || DetectionPolicy.isPunctuationOnly(result.text)) return true
            // Uzun panel parçalanmışsa ve birleşik metin çöp ise hızlı ML Kit yedeğine düş.
            if (result.chunked && DetectionPolicy.isGarbageOcrText(result.text)) return true
            return when (sourceLang) {
                SourceLang.LATIN ->
                    hasCjk(result.text) && DetectionPolicy.latinLetterRatio(result.text) < 0.30f
                SourceLang.AUTO -> isShortKanaOnly(result.text)
                else -> false
            }
        }

        /**
         * Baberu ile ML Kit adaylarını global kurallarla birleştirir:
         * 1) LATIN modunda CJK halüsinasyonu → ML Kit,
         * 2) Baberu boş/noktalama ve ML Kit gerçek metin bulduysa → ML Kit,
         * 3) AUTO modunda kısa kana: ML Kit boşsa boş, yüksek güvenli Latin ise Latin.
         */
        fun chooseBaberuResult(baberu: OcrResult, mlKit: OcrResult, sourceLang: SourceLang): OcrResult {
            val blankOrPunctuation =
                baberu.text.isBlank() || DetectionPolicy.isPunctuationOnly(baberu.text)
            if (blankOrPunctuation) {
                val usableMlKit = mlKit.text.isNotBlank() &&
                    !DetectionPolicy.isPunctuationOnly(mlKit.text) &&
                    !DetectionPolicy.isGarbageOcrText(mlKit.text)
                return if (usableMlKit) mlKit else baberu
            }
            if (sourceLang == SourceLang.LATIN && hasCjk(baberu.text) &&
                DetectionPolicy.latinLetterRatio(baberu.text) < 0.30f
            ) {
                return mlKit
            }
            if (sourceLang == SourceLang.AUTO && isShortKanaOnly(baberu.text)) {
                if (mlKit.text.isBlank()) return baberu.copy(text = "")
                val highConfidenceLatin = DetectionPolicy.latinLetterRatio(mlKit.text) >= 0.35f &&
                    !mlKit.isLowConfidence
                if (highConfidenceLatin) return mlKit
            }
            return baberu
        }
    }
}
