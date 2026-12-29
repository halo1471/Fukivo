package com.fukivo.app.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.fukivo.app.domain.settings.AppLanguage
import com.fukivo.app.domain.theme.AppPalette
import com.fukivo.app.domain.theme.DEFAULT_CUSTOM_THEME_COLOR
import com.fukivo.app.domain.theme.DragonAccentMode
import com.fukivo.app.domain.theme.ThemeMode
import com.fukivo.app.domain.theme.ThemePreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val THEME_STORE_NAME = "theme_preferences"
private val THEME_PREFERENCES_KEY = stringPreferencesKey("theme_preferences_json")
private val CUSTOM_THEME_COLOR_KEY = intPreferencesKey("custom_theme_color")
private val APP_LANGUAGE_KEY = stringPreferencesKey("app_language")

val Context.themePreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = THEME_STORE_NAME,
)

private val themeJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

/** Görünüm tercihlerini (mod, palet, AMOLED) DataStore'da saklar. */
class ThemePreferencesStore(
    private val dataStore: DataStore<Preferences>,
) {

    val preferences: Flow<ThemePreferences> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences.decode() }

    val appLanguage: Flow<AppLanguage> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> AppLanguage.fromStorage(preferences[APP_LANGUAGE_KEY]) }

    suspend fun saveAppLanguage(language: AppLanguage) {
        dataStore.edit { it[APP_LANGUAGE_KEY] = language.storageValue }
    }

    suspend fun save(preferences: ThemePreferences) {
        dataStore.edit {
            it[THEME_PREFERENCES_KEY] = themeJson.encodeToString(preferences.toDto())
            it[CUSTOM_THEME_COLOR_KEY] = preferences.customThemeColor
        }
    }

    suspend fun reset() = save(ThemePreferences.DEFAULTS)

    private fun Preferences.decode(): ThemePreferences {
        val storedCustomColor = this[CUSTOM_THEME_COLOR_KEY]
        val raw = this[THEME_PREFERENCES_KEY]
        val base = if (raw == null) {
            ThemePreferences.DEFAULTS
        } else {
            runCatching {
                themeJson.decodeFromString<ThemePreferencesDto>(raw).toDomain()
            }.getOrDefault(ThemePreferences.DEFAULTS)
        }
        return if (storedCustomColor != null) {
            base.copy(customThemeColor = storedCustomColor)
        } else {
            base
        }
    }
}

@Serializable
internal data class ThemePreferencesDto(
    val mode: String = ThemeMode.SYSTEM.name,
    val palette: String = AppPalette.INK_PAPER.name,
    val amoledBlack: Boolean = false,
    @SerialName("custom_theme_color")
    val customThemeColor: Int = DEFAULT_CUSTOM_THEME_COLOR,
    @SerialName("dragon_background_enabled")
    val dragonBackgroundEnabled: Boolean = true,
    @SerialName("dragon_accent_mode")
    val dragonAccentMode: String = DragonAccentMode.THEME.name,
)

internal fun ThemePreferences.toDto(): ThemePreferencesDto = ThemePreferencesDto(
    mode = mode.name,
    palette = palette.name,
    amoledBlack = amoledBlack,
    customThemeColor = customThemeColor,
    dragonBackgroundEnabled = dragonBackgroundEnabled,
    dragonAccentMode = dragonAccentMode.name,
)

internal fun ThemePreferencesDto.toDomain(): ThemePreferences = ThemePreferences(
    mode = runCatching { ThemeMode.valueOf(mode) }.getOrDefault(ThemeMode.SYSTEM),
    palette = runCatching { AppPalette.valueOf(palette) }.getOrDefault(AppPalette.INK_PAPER),
    amoledBlack = amoledBlack,
    customThemeColor = customThemeColor,
    dragonBackgroundEnabled = dragonBackgroundEnabled,
    dragonAccentMode = runCatching { DragonAccentMode.valueOf(dragonAccentMode) }
        .getOrDefault(DragonAccentMode.THEME),
)
