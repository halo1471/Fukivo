package com.example.panelceviri.data.analysis

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.panelceviri.domain.analysis.DetectionPipelineMode
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val USE_FALLBACK_DETECTOR = booleanPreferencesKey("use_fallback_detector")
private val DETECTION_PIPELINE_MODE = stringPreferencesKey("detection_pipeline_mode")
private val INCLUDE_TEXT_FREE = booleanPreferencesKey("include_text_free")

val Context.detectionSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "detection_settings",
)

/** Algılama ayarlarının değişmez anlık görüntüsü. */
data class DetectionSettings(
    val pipelineMode: DetectionPipelineMode = DetectionSettingsStore.DEFAULT_MODE,
    /** Baloncuk dışı/anlatı yazıları (text_free) da algılansın mı; varsayılan kapalı. */
    val includeTextFree: Boolean = false,
)

/**
 * Algılama ayarları (Aşama 13).
 *
 * Aşama 12.2'deki tek boolean `use_fallback_detector` anahtarı 4 modlu
 * [DetectionPipelineMode] ayarına göç eder:
 * - Anahtar yoksa güvenli varsayılan [DetectionSettingsStore.DEFAULT_MODE].
 * - Eski `true` -> [DetectionPipelineMode.MLKIT_FALLBACK].
 * - Eski `false` -> [DetectionPipelineMode.BUBBLE_PLUS_MLKIT] (Ascon modeli
 *   yoksa çalışma anında ML Kit yedeğine düşülür; uygulama engellenmez).
 *
 * Yeni anahtar yazıldıktan sonra eski anahtar yalnızca geriye dönük yedek
 * eşlemesi için okunur; öncelik her zaman yeni mod anahtarındadır.
 */
@Singleton
class DetectionSettingsStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    val settings: Flow<DetectionSettings> = context.detectionSettingsDataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> resolve(preferences) }
        .catch { emit(DetectionSettings()) }

    val pipelineMode: Flow<DetectionPipelineMode> = settings
        .map { it.pipelineMode }
        .distinctUntilChanged()

    val includeTextFree: Flow<Boolean> = settings
        .map { it.includeTextFree }
        .distinctUntilChanged()

    /** Geriye dönük API: yedek dedektör yalnızca ML Kit modunda zorlanır. */
    val useFallbackDetector: Flow<Boolean> = pipelineMode
        .map { it == DetectionPipelineMode.MLKIT_FALLBACK }
        .distinctUntilChanged()

    suspend fun settingsNow(): DetectionSettings = settings.first()

    suspend fun pipelineModeNow(): DetectionPipelineMode = pipelineMode.first()

    suspend fun includeTextFreeNow(): Boolean = includeTextFree.first()

    suspend fun useFallbackDetectorNow(): Boolean =
        pipelineModeNow() == DetectionPipelineMode.MLKIT_FALLBACK

    suspend fun setPipelineMode(mode: DetectionPipelineMode) {
        context.detectionSettingsDataStore.edit { preferences ->
            preferences[DETECTION_PIPELINE_MODE] = mode.name
        }
    }

    suspend fun setIncludeTextFree(enabled: Boolean) {
        context.detectionSettingsDataStore.edit { preferences ->
            preferences[INCLUDE_TEXT_FREE] = enabled
        }
    }

    /**
     * Aşama 12.2 uyumluluğu: eski boolean yazıldığında moda eşlenir ve eski
     * anahtar da güncellenir (eski sürüme geri dönüş yedeği için).
     */
    suspend fun setUseFallbackDetector(enabled: Boolean) {
        context.detectionSettingsDataStore.edit { preferences ->
            preferences[USE_FALLBACK_DETECTOR] = enabled
            preferences[DETECTION_PIPELINE_MODE] = DetectionPipelineMode
                .fromLegacyFallback(enabled).name
        }
    }

    companion object {
        const val DEFAULT_USE_FALLBACK = false

        /**
         * Varsayılan mod: Ascon baloncuk modeli + ML Kit OCR. Ascon indirilmediyse
         * çalışma anında ML Kit yedeğine düşülür (uygulama engellenmez).
         */
        val DEFAULT_MODE: DetectionPipelineMode = DetectionPipelineMode.BUBBLE_PLUS_MLKIT

        /** Saf çözümleme: DataStore testlerinde ve göçte doğrudan kullanılır. */
        fun resolve(preferences: Preferences): DetectionSettings {
            val stored = DetectionPipelineMode.fromStored(
                preferences[DETECTION_PIPELINE_MODE],
            )
            val legacy = preferences[USE_FALLBACK_DETECTOR]
            val mode = stored
                ?: if (legacy != null) {
                    DetectionPipelineMode.fromLegacyFallback(legacy)
                } else {
                    DEFAULT_MODE
                }
            return DetectionSettings(
                pipelineMode = mode,
                includeTextFree = preferences[INCLUDE_TEXT_FREE] ?: false,
            )
        }
    }
}
