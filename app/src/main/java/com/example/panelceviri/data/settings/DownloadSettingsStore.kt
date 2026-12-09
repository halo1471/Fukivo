package com.example.panelceviri.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private const val DATA_STORE_NAME = "download_settings"
private val DOWNLOAD_WIFI_ONLY = booleanPreferencesKey("download_wifi_only")
private val DOWNLOAD_MAX_CONCURRENT = intPreferencesKey("download_max_concurrent_chapters")

val Context.downloadSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = DATA_STORE_NAME,
)

/**
 * İndirme ayarları. Yalnızca Wi-Fi varsayılanı kapalı (mevcut davranış),
 * eşzamanlı bölüm sayısı varsayılanı 1'dir (1..3 aralığında tutulur).
 */
@Singleton
class DownloadSettingsStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    val wifiOnly: Flow<Boolean> = context.downloadSettingsDataStore.data.map { preferences ->
        preferences[DOWNLOAD_WIFI_ONLY] ?: false
    }

    suspend fun setWifiOnly(enabled: Boolean) {
        context.downloadSettingsDataStore.edit { preferences ->
            preferences[DOWNLOAD_WIFI_ONLY] = enabled
        }
    }

    val maxConcurrentChapters: Flow<Int> = context.downloadSettingsDataStore.data.map { preferences ->
        (preferences[DOWNLOAD_MAX_CONCURRENT] ?: DEFAULT_MAX_CONCURRENT_CHAPTERS)
            .coerceIn(MIN_CONCURRENT_CHAPTERS, MAX_CONCURRENT_CHAPTERS)
    }

    suspend fun setMaxConcurrentChapters(count: Int) {
        context.downloadSettingsDataStore.edit { preferences ->
            preferences[DOWNLOAD_MAX_CONCURRENT] =
                count.coerceIn(MIN_CONCURRENT_CHAPTERS, MAX_CONCURRENT_CHAPTERS)
        }
    }

    companion object {
        const val MIN_CONCURRENT_CHAPTERS = 1
        const val MAX_CONCURRENT_CHAPTERS = 3
        const val DEFAULT_MAX_CONCURRENT_CHAPTERS = 1
    }
}
