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
private val PERFORMANCE_MODE = stringPreferencesKey("performance_mode")
private val READING_DIRECTION_RTL = booleanPreferencesKey("reading_direction_rtl")
private val KOHARU_BRIDGE_ENABLED = booleanPreferencesKey("koharu_bridge_enabled")
private val KOHARU_BRIDGE_URL = stringPreferencesKey("koharu_bridge_url")
private val KOHARU_BRIDGE_TOKEN = stringPreferencesKey("koharu_bridge_token")
private val KOHARU_BRIDGE_FULL_PIPELINE = booleanPreferencesKey("koharu_bridge_full_pipeline")
private val KOHARU_BRIDGE_AUTO_ON_READ = booleanPreferencesKey("koharu_bridge_auto_on_read")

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

    /**
     * Performans/pil modu. `BATTERY_SAVER`: hızlı ML Kit OCR + SOLID/TELEA
     * (ağır ONNX OCR ve LaMa atlanır). `BALANCED` (varsayılan) ve
     * `MAX_QUALITY`: seçili OCR (Baberu) + LaMa AI onarımı aktif.
     */
    val performanceMode: Flow<String> = context.detectionSettingsDataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[PERFORMANCE_MODE] ?: DEFAULT_PERFORMANCE_MODE }
        .catch { emit(DEFAULT_PERFORMANCE_MODE) }

    suspend fun performanceModeNow(): String = performanceMode.first()

    suspend fun setPerformanceMode(mode: String) {
        context.detectionSettingsDataStore.edit { preferences ->
            preferences[PERFORMANCE_MODE] = mode
        }
    }

    /**
     * Okuma yönü sağdan-sola (Japon manga) mı? Varsayılan **false** (manhwa
     * soldan-sağa). Yalnız okuma sırasını etkiler.
     */
    val readingDirectionRtl: Flow<Boolean> = context.detectionSettingsDataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[READING_DIRECTION_RTL] ?: false }
        .catch { emit(false) }

    suspend fun readingDirectionRtlNow(): Boolean = readingDirectionRtl.first()

    suspend fun setReadingDirectionRtl(enabled: Boolean) {
        context.detectionSettingsDataStore.edit { preferences ->
            preferences[READING_DIRECTION_RTL] = enabled
        }
    }

    /**
     * PC hızlandırma köprüsü (Koharu Bridge). Varsayılan **false**: kullanıcı
     * Ayarlar'dan açmadıkça hiçbir ağ çağrısı yapılmaz; açık ama PC kapalıysa
     * [com.example.panelceviri.data.analysis.KoharuBridgeClient] hızla null döner
     * ve mevcut telefon içi hattı çalışır.
     */
    val koharuBridgeEnabled: Flow<Boolean> = context.detectionSettingsDataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[KOHARU_BRIDGE_ENABLED] ?: false }
        .catch { emit(false) }

    suspend fun koharuBridgeEnabledNow(): Boolean = koharuBridgeEnabled.first()

    suspend fun setKoharuBridgeEnabled(enabled: Boolean) {
        context.detectionSettingsDataStore.edit { preferences ->
            preferences[KOHARU_BRIDGE_ENABLED] = enabled
        }
    }

    val koharuBridgeUrl: Flow<String> = context.detectionSettingsDataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[KOHARU_BRIDGE_URL] ?: KOHARU_DEFAULT_URL }
        .catch { emit(KOHARU_DEFAULT_URL) }

    suspend fun koharuBridgeUrlNow(): String = koharuBridgeUrl.first()

    suspend fun setKoharuBridgeUrl(url: String) {
        context.detectionSettingsDataStore.edit { preferences ->
            preferences[KOHARU_BRIDGE_URL] = url
        }
    }

    val koharuBridgeToken: Flow<String> = context.detectionSettingsDataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[KOHARU_BRIDGE_TOKEN] ?: "" }
        .catch { emit("") }

    suspend fun koharuBridgeTokenNow(): String = koharuBridgeToken.first()

    suspend fun setKoharuBridgeToken(token: String) {
        context.detectionSettingsDataStore.edit { preferences ->
            preferences[KOHARU_BRIDGE_TOKEN] = token
        }
    }

    /**
     * Tam mod: Koharu çeviriyi ve yazı yerleşimini de yapar (bitmiş sayfa).
     * Varsayılan **true**; kapalıysa yalnız tespit + OCR + temizleme PC'de yapılır.
     */
    val koharuBridgeFullPipeline: Flow<Boolean> = context.detectionSettingsDataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[KOHARU_BRIDGE_FULL_PIPELINE] ?: true }
        .catch { emit(true) }

    suspend fun koharuBridgeFullPipelineNow(): Boolean = koharuBridgeFullPipeline.first()

    suspend fun setKoharuBridgeFullPipeline(enabled: Boolean) {
        context.detectionSettingsDataStore.edit { preferences ->
            preferences[KOHARU_BRIDGE_FULL_PIPELINE] = enabled
        }
    }

    /**
     * Okuyucuda otomatik işleme: "Çevir"e basmadan mevcut + sonraki 2 sayfa
     * hazırlanır. Varsayılan **true**; PC/Koharu hazır değilse sessizce durur.
     */
    val koharuBridgeAutoOnRead: Flow<Boolean> = context.detectionSettingsDataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences[KOHARU_BRIDGE_AUTO_ON_READ] ?: true }
        .catch { emit(true) }

    suspend fun koharuBridgeAutoOnReadNow(): Boolean = koharuBridgeAutoOnRead.first()

    suspend fun setKoharuBridgeAutoOnRead(enabled: Boolean) {
        context.detectionSettingsDataStore.edit { preferences ->
            preferences[KOHARU_BRIDGE_AUTO_ON_READ] = enabled
        }
    }

    companion object {
        const val DEFAULT_USE_FALLBACK = false
        const val OCR_MODE_PADDLE = "PADDLE_ONNX"
        const val OCR_MODE_ML_KIT = "ML_KIT"
        const val OCR_MODE_BABERU = "BABERU_ONNX"

        const val PERFORMANCE_BALANCED = "BALANCED"
        const val PERFORMANCE_BATTERY_SAVER = "BATTERY_SAVER"
        const val PERFORMANCE_MAX_QUALITY = "MAX_QUALITY"
        const val DEFAULT_PERFORMANCE_MODE = PERFORMANCE_BALANCED

        /**
         * Varsayılan Baberu OCR: model indirilmemişse veya Korece seçiliyse
         * [com.example.panelceviri.ml.ocr.DelegatingOcrEngine] sessizce ML Kit'e düşer,
         * yani model olmadan sıfır kopukluk olur.
         */
        const val DEFAULT_OCR_MODE = OCR_MODE_BABERU

        /** Koharu köprüsü varsayılan adresi (LDPlayer/emülatörden PC'ye 10.0.2.2). */
        const val KOHARU_DEFAULT_URL = "http://10.0.2.2:8787"
    }
}
