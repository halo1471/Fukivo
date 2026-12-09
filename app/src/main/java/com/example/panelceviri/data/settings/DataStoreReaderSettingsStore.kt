package com.example.panelceviri.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.panelceviri.domain.reader.ReaderSeriesKey
import com.example.panelceviri.domain.reader.ReaderSettings
import com.example.panelceviri.domain.reader.ReaderSettingsOverride
import com.example.panelceviri.domain.reader.ReaderSettingsStore
import com.example.panelceviri.domain.reader.ReaderThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val DATA_STORE_NAME = "reader_settings"
private val THEME_MODE_KEY = stringPreferencesKey("theme_mode")
private val GLOBAL_SETTINGS_KEY = stringPreferencesKey("reader_global_json")
private val SERIES_OVERRIDES_KEY = stringPreferencesKey("reader_series_overrides_json")

private val readerSettingsJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

/** Okuyucu ayarları için uygulama genelinde tek DataStore. */
val Context.readerSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = DATA_STORE_NAME,
)

/** Okuyucu tercihlerini DataStore'da saklar. Room şemasına dokunmaz. */
class DataStoreReaderSettingsStore(
    private val dataStore: DataStore<Preferences>,
) : ReaderSettingsStore {

    override suspend fun themeMode(): ReaderThemeMode = runCatching {
        dataStore.data.first()[THEME_MODE_KEY].toReaderThemeMode()
    }.getOrDefault(ReaderThemeMode.SYSTEM)

    override suspend fun setThemeMode(mode: ReaderThemeMode) {
        dataStore.edit { preferences ->
            preferences[THEME_MODE_KEY] = mode.name
        }
    }

    override fun observeGlobal(): Flow<ReaderSettings> =
        dataStore.data
            .catch { emit(emptyPreferences()) }
            .map { preferences -> preferences.decodeGlobal() }

    override fun observeSeriesOverride(key: ReaderSeriesKey): Flow<ReaderSettingsOverride?> =
        dataStore.data
            .catch { emit(emptyPreferences()) }
            .map { preferences -> preferences.decodeOverrides()[key.storageKey] }

    override suspend fun saveGlobal(settings: ReaderSettings) {
        runCatching {
            dataStore.edit { preferences ->
                preferences[GLOBAL_SETTINGS_KEY] =
                    readerSettingsJson.encodeToString(settings.normalized().toDto())
            }
        }
    }

    override suspend fun saveSeriesOverride(key: ReaderSeriesKey, override: ReaderSettingsOverride?) {
        runCatching {
            dataStore.edit { preferences ->
                val current = preferences.decodeOverrides().toMutableMap()
                if (override == null || override.isEmpty()) {
                    current.remove(key.storageKey)
                } else {
                    current[key.storageKey] = override
                }
                preferences[SERIES_OVERRIDES_KEY] =
                    readerSettingsJson.encodeToString(
                        current.mapValues { (_, value) -> value.toDto() },
                    )
            }
        }
    }

    override suspend fun resetSeries(key: ReaderSeriesKey) = saveSeriesOverride(key, null)

    override suspend fun resetGlobal() = saveGlobal(ReaderSettings.DEFAULTS)

    private fun Preferences.decodeGlobal(): ReaderSettings {
        val raw = this[GLOBAL_SETTINGS_KEY] ?: return ReaderSettings.DEFAULTS
        return runCatching {
            readerSettingsJson.decodeFromString<ReaderSettingsDto>(raw).toDomain()
        }.getOrDefault(ReaderSettings.DEFAULTS)
    }

    private fun Preferences.decodeOverrides(): Map<String, ReaderSettingsOverride> {
        val raw = this[SERIES_OVERRIDES_KEY] ?: return emptyMap()
        return runCatching {
            readerSettingsJson.decodeFromString<Map<String, ReaderSettingsOverrideDto>>(raw)
                .mapValues { (_, dto) -> dto.toDomain() }
        }.getOrDefault(emptyMap())
    }

    private fun String?.toReaderThemeMode(): ReaderThemeMode =
        this?.let { value -> runCatching { ReaderThemeMode.valueOf(value) }.getOrNull() }
            ?: ReaderThemeMode.SYSTEM
}
