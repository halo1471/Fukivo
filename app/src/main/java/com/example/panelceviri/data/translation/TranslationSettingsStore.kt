package com.example.panelceviri.data.translation

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.panelceviri.domain.translation.TranslationSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val SETTINGS_STORE_NAME = "translation_settings"
private val SETTINGS_KEY = stringPreferencesKey("translation_settings_json")

val Context.translationSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = SETTINGS_STORE_NAME,
)

private val settingsJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

/** Ceviri, gizlilik, SFX ve tekrar deneme tercihlerini DataStore'da saklar. */
class TranslationSettingsStore(
    private val dataStore: DataStore<Preferences>,
) {

    val settings: Flow<TranslationSettings> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences.decode() }

    suspend fun current(): TranslationSettings = settings.first()

    suspend fun update(transform: (TranslationSettings) -> TranslationSettings) {
        dataStore.edit { preferences ->
            val current = preferences.decode()
            preferences[SETTINGS_KEY] =
                settingsJson.encodeToString(transform(current).normalized().toDto())
        }
    }

    suspend fun setActiveProfile(profileId: String?) = update {
        it.copy(activeProfileId = profileId)
    }

    suspend fun reset() = update { TranslationSettings.DEFAULTS }

    private fun Preferences.decode(): TranslationSettings {
        val raw = this[SETTINGS_KEY] ?: return TranslationSettings.DEFAULTS
        return runCatching {
            settingsJson.decodeFromString<TranslationSettingsDto>(raw).toDomain().normalized()
        }.getOrDefault(TranslationSettings.DEFAULTS)
    }
}

@Serializable
private data class TranslationSettingsDto(
    val activeProfileId: String? = null,
    val mode: String = "TEXT_ONLY",
    val sourceLanguage: String = "auto",
    val targetLanguage: String = "tr",
    val translateSfx: Boolean = false,
    val replaceSfx: Boolean = false,
    val translateFreeText: Boolean = false,
    val autoRetryFailedPagesAtEnd: Boolean = true,
    val liveAutoTranslate: Boolean = false,
    val imageSendingEnabled: Boolean = false,
    val imageSendingConsent: Boolean = false,
    val overlayFont: String = "PATRICK_HAND",
    val overlayMinFontSize: Float = 11f,
    val overlayMaxFontSize: Float = 25f,
    val customFontPath: String? = null,
    val customFontName: String? = null,
)

private fun TranslationSettings.toDto(): TranslationSettingsDto = TranslationSettingsDto(
    activeProfileId = activeProfileId,
    mode = mode.name,
    sourceLanguage = sourceLanguage,
    targetLanguage = targetLanguage,
    translateSfx = translateSfx,
    replaceSfx = replaceSfx,
    translateFreeText = translateFreeText,
    autoRetryFailedPagesAtEnd = autoRetryFailedPagesAtEnd,
    liveAutoTranslate = liveAutoTranslate,
    imageSendingEnabled = imageSendingEnabled,
    imageSendingConsent = imageSendingConsent,
    overlayFont = overlayFont.name,
    overlayMinFontSize = overlayMinFontSize,
    overlayMaxFontSize = overlayMaxFontSize,
    customFontPath = customFontPath,
    customFontName = customFontName,
)

private fun TranslationSettingsDto.toDomain(): TranslationSettings = TranslationSettings(
    activeProfileId = activeProfileId,
    mode = runCatching { com.example.panelceviri.domain.translation.TranslationMode.valueOf(mode) }
        .getOrDefault(com.example.panelceviri.domain.translation.TranslationMode.TEXT_ONLY),
    sourceLanguage = sourceLanguage,
    targetLanguage = targetLanguage,
    translateSfx = translateSfx,
    replaceSfx = replaceSfx,
    translateFreeText = translateFreeText,
    autoRetryFailedPagesAtEnd = autoRetryFailedPagesAtEnd,
    liveAutoTranslate = liveAutoTranslate,
    imageSendingEnabled = imageSendingEnabled,
    imageSendingConsent = imageSendingConsent,
    overlayFont = runCatching { com.example.panelceviri.domain.translation.TranslationFont.valueOf(overlayFont) }
        .getOrDefault(com.example.panelceviri.domain.translation.TranslationFont.PATRICK_HAND),
    overlayMinFontSize = overlayMinFontSize,
    overlayMaxFontSize = overlayMaxFontSize,
    customFontPath = customFontPath,
    customFontName = customFontName,
)
