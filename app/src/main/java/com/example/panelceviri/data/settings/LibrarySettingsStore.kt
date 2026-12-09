package com.example.panelceviri.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private const val DATA_STORE_NAME = "library_settings"
private val LIBRARY_UPDATE_INTERVAL = stringPreferencesKey("library_update_interval")
private val LIBRARY_UPDATE_WIFI_ONLY = booleanPreferencesKey("library_update_wifi_only")
private val LIBRARY_AUTO_DOWNLOAD = booleanPreferencesKey("library_auto_download")

val Context.librarySettingsDataStore: DataStore<Preferences> by preferencesDataStore(name = DATA_STORE_NAME)

/** Takip edilen kutuphane guncelleme tercihleri. */
@Singleton
class LibrarySettingsStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    val updateInterval: Flow<String> = context.librarySettingsDataStore.data.map { preferences ->
        preferences[LIBRARY_UPDATE_INTERVAL] ?: "12"
    }

    suspend fun setUpdateInterval(value: String) {
        context.librarySettingsDataStore.edit { preferences ->
            preferences[LIBRARY_UPDATE_INTERVAL] = value
        }
    }

    val updateWifiOnly: Flow<Boolean> = context.librarySettingsDataStore.data.map { preferences ->
        preferences[LIBRARY_UPDATE_WIFI_ONLY] ?: false
    }

    suspend fun setUpdateWifiOnly(enabled: Boolean) {
        context.librarySettingsDataStore.edit { preferences ->
            preferences[LIBRARY_UPDATE_WIFI_ONLY] = enabled
        }
    }

    /** Gorsel indirme varsayilan olarak kapali; yalnizca kullanici acarsa calisir. */
    val autoDownload: Flow<Boolean> = context.librarySettingsDataStore.data.map { preferences ->
        preferences[LIBRARY_AUTO_DOWNLOAD] ?: false
    }

    suspend fun setAutoDownload(enabled: Boolean) {
        context.librarySettingsDataStore.edit { preferences ->
            preferences[LIBRARY_AUTO_DOWNLOAD] = enabled
        }
    }
}
