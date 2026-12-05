package com.example.panelceviri.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.panelceviri.domain.reader.ReaderSettingsStore
import com.example.panelceviri.domain.reader.ReaderThemeMode
import kotlinx.coroutines.flow.first

private const val DATA_STORE_NAME = "reader_settings"
private val THEME_MODE_KEY = stringPreferencesKey("theme_mode")

/** Okuyucu ayarları için uygulama genelinde tek DataStore. */
val Context.readerSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = DATA_STORE_NAME,
)

/** Okuyucu tercihlerini DataStore'da saklar. */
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

    private fun String?.toReaderThemeMode(): ReaderThemeMode =
        this?.let { value -> runCatching { ReaderThemeMode.valueOf(value) }.getOrNull() }
            ?: ReaderThemeMode.SYSTEM
}
