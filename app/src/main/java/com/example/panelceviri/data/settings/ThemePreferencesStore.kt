package com.example.panelceviri.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.panelceviri.domain.theme.AppPalette
import com.example.panelceviri.domain.theme.ThemeMode
import com.example.panelceviri.domain.theme.ThemePreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val THEME_STORE_NAME = "theme_preferences"
private val THEME_PREFERENCES_KEY = stringPreferencesKey("theme_preferences_json")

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

    suspend fun save(preferences: ThemePreferences) {
        dataStore.edit { it[THEME_PREFERENCES_KEY] = themeJson.encodeToString(preferences.toDto()) }
    }

    suspend fun reset() = save(ThemePreferences.DEFAULTS)

    private fun Preferences.decode(): ThemePreferences {
        val raw = this[THEME_PREFERENCES_KEY] ?: return ThemePreferences.DEFAULTS
        return runCatching {
            themeJson.decodeFromString<ThemePreferencesDto>(raw).toDomain()
        }.getOrDefault(ThemePreferences.DEFAULTS)
    }
}

@Serializable
internal data class ThemePreferencesDto(
    val mode: String = ThemeMode.SYSTEM.name,
    val palette: String = AppPalette.INK_PAPER.name,
    val amoledBlack: Boolean = false,
)

internal fun ThemePreferences.toDto(): ThemePreferencesDto = ThemePreferencesDto(
    mode = mode.name,
    palette = palette.name,
    amoledBlack = amoledBlack,
)

internal fun ThemePreferencesDto.toDomain(): ThemePreferences = ThemePreferences(
    mode = runCatching { ThemeMode.valueOf(mode) }.getOrDefault(ThemeMode.SYSTEM),
    palette = runCatching { AppPalette.valueOf(palette) }.getOrDefault(AppPalette.INK_PAPER),
    amoledBlack = amoledBlack,
)
