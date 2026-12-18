package com.example.panelceviri.data.analysis

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import androidx.datastore.preferences.preferencesDataStore

private val USE_FALLBACK_DETECTOR = booleanPreferencesKey("use_fallback_detector")
private val DEBUG_TRACE_ENABLED = booleanPreferencesKey("debug_trace_enabled")
private val OCR_ENGINE_MODE = stringPreferencesKey("ocr_engine_mode")
private val AI_INPAINT_ENABLED = booleanPreferencesKey("ai_inpaint_enabled")
private val SMART_STITCH_WEBTOON_ENABLED = booleanPreferencesKey("smart_stitch_webtoon_enabled")

val Context.detectionSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "detection_settings",
)

/**
 * Algılama ayarları.
 *
 * `useFallbackDetector` varsayılanı **false**'tur:
 * - false iken `assets/bubble_detector.onnx` mevcutsa ONNX çalışır;
 *   model dosyası yoksa otomatik olarak ML Kit yedeğine (MlKitBlockDetector) düşülür.
 * - true iken kullanıcı yedeği zorlamıştır; ONNX varken bile yedek dedektör çalışır.
 */
@Singleton
class DetectionSettingsStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    val useFallbackDetector: Flow<Boolean> = context.detectionSettingsDataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[USE_FALLBACK_DETECTOR] ?: DEFAULT_USE_FALLBACK }
        .catch { emit(DEFAULT_USE_FALLBACK) }

    suspend fun useFallbackDetectorNow(): Boolean = useFallbackDetector.first()

    suspend fun setUseFallbackDetector(enabled: Boolean) {
        context.detectionSettingsDataStore.edit { preferences ->
            preferences[USE_FALLBACK_DETECTOR] = enabled
        }
    }

    /**
     * Teşhis izi kaydı. Varsayılan **false**: kapalıyken AnalysisTrace hiçbir
     * dosya açmaz, bitmap kopyalamaz ve callback çağırmaz.
     */
    val debugTraceEnabled: Flow<Boolean> = context.detectionSettingsDataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[DEBUG_TRACE_ENABLED] ?: false }
        .catch { emit(false) }

    suspend fun debugTraceEnabledNow(): Boolean = debugTraceEnabled.first()

    suspend fun setDebugTraceEnabled(enabled: Boolean) {
        context.detectionSettingsDataStore.edit { preferences ->
            preferences[DEBUG_TRACE_ENABLED] = enabled
        }
    }

    /**
     * OCR motoru seçimi: "ML_KIT" (varsayılan) veya "PADDLE_ONNX" (deneysel).
     * Model asset'te yoksa DelegatingOcrEngine otomatik ML Kit'e düşer.
     */
    val ocrEngineMode: Flow<String> = context.detectionSettingsDataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[OCR_ENGINE_MODE] ?: DEFAULT_OCR_MODE }
        .catch { emit(DEFAULT_OCR_MODE) }

    suspend fun ocrEngineModeNow(): String = ocrEngineMode.first()

    suspend fun setOcrEngineMode(mode: String) {
        context.detectionSettingsDataStore.edit { preferences ->
            preferences[OCR_ENGINE_MODE] = mode
        }
    }

    /**
     * AI arka plan onarımı (LaMa). Varsayılan **true**: model cihazda varsa
     * kullanılır, yoksa sessizce OpenCV TELEA'ya düşülür.
     */
    val aiInpaintEnabled: Flow<Boolean> = context.detectionSettingsDataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[AI_INPAINT_ENABLED] ?: true }
        .catch { emit(true) }

    suspend fun aiInpaintEnabledNow(): Boolean = aiInpaintEnabled.first()

    suspend fun setAiInpaintEnabled(enabled: Boolean) {
        context.detectionSettingsDataStore.edit { preferences ->
            preferences[AI_INPAINT_ENABLED] = enabled
        }
    }

    /**
     * Webtoon akıllı dilimleme (SmartStitch). Varsayılan **true**: yeni bölüm
     * içe aktarılırken/indirilirken dikey şerit seriler güvenli dilimlenir;
     * klasik manga sayfalarına [com.example.panelceviri.ml.stitch.WebtoonSmartStitcher.isWebtoonSeries]
     * kapısı yüzünden asla dokunulmaz.
     */
    val smartStitchWebtoonEnabled: Flow<Boolean> = context.detectionSettingsDataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[SMART_STITCH_WEBTOON_ENABLED] ?: true }
        .catch { emit(true) }

    suspend fun smartStitchWebtoonEnabledNow(): Boolean = smartStitchWebtoonEnabled.first()

    suspend fun setSmartStitchWebtoonEnabled(enabled: Boolean) {
        context.detectionSettingsDataStore.edit { preferences ->
            preferences[SMART_STITCH_WEBTOON_ENABLED] = enabled
        }
    }

    companion object {
        const val DEFAULT_USE_FALLBACK = false
        const val OCR_MODE_PADDLE = "PADDLE_ONNX"
        const val OCR_MODE_ML_KIT = "ML_KIT"
        const val OCR_MODE_BABERU = "BABERU_ONNX"

        /**
         * Varsayılan Baberu OCR: model indirilmemişse veya Korece seçiliyse
         * [com.example.panelceviri.ml.ocr.DelegatingOcrEngine] sessizce ML Kit'e düşer,
         * yani model olmadan sıfır kopukluk olur.
         */
        const val DEFAULT_OCR_MODE = OCR_MODE_BABERU
    }
}
