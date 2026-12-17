package com.example.panelceviri.ml.ocr

import android.graphics.Bitmap
import com.example.panelceviri.data.analysis.DetectionSettingsStore
import com.example.panelceviri.domain.analysis.SourceLang
import javax.inject.Inject
import javax.inject.Singleton

/** OCR yönlendirme kararı (saf; JVM'de test edilir). */
enum class OcrRoute { PADDLE, ML_KIT }

/**
 * Ayar anahtarına göre OCR motorunu seçer:
 * - `ocr_engine_mode = PADDLE_ONNX` (varsayılan) ve model asset'te varsa PaddleOCR,
 * - `ML_KIT`, model yoksa veya Korece/Japonca/Çince seçiliyse ML Kit.
 *
 * AUTO modda Paddle sonucu boş/çok düşük güvenliyse ML Kit'e de sorulur ve en iyi
 * aday seçilir. [useEngineForTest] ADIM 4B A/B kıyaslaması için geçici motor
 * takmaya izin verir; kalıcı ayara dokunmaz.
 */
@Singleton
class DelegatingOcrEngine @Inject constructor(
    private val detectionSettings: DetectionSettingsStore,
    private val paddle: PaddleOcrEngine,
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
        val paddleAvailable = runCatching { paddle.isAvailable() }.getOrDefault(false)
        val route = decideRoute(sourceLang, paddleAvailable, mode)
        lastRoute = route
        return when (route) {
            OcrRoute.ML_KIT -> mlKit.recognize(bitmap, sourceLang)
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

        fun decideRoute(
            sourceLang: SourceLang,
            paddleAvailable: Boolean,
            mode: String,
        ): OcrRoute = when {
            mode != MODE_PADDLE -> OcrRoute.ML_KIT
            !paddleAvailable -> OcrRoute.ML_KIT
            sourceLang == SourceLang.KOREAN ||
                sourceLang == SourceLang.JAPANESE ||
                sourceLang == SourceLang.CHINESE -> OcrRoute.ML_KIT
            else -> OcrRoute.PADDLE
        }
    }
}
