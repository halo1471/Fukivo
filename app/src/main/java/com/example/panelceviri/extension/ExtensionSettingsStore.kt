package com.example.panelceviri.extension

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private const val DATA_STORE_NAME = "extension_settings"
private val NETWORK_LOG_ENABLED = booleanPreferencesKey("network_log_enabled")

val Context.extensionSettingsDataStore: DataStore<Preferences> by preferencesDataStore(name = DATA_STORE_NAME)

/** Uzanti hata ayiklama tercihleri. */
@Singleton
class ExtensionSettingsStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    val networkLogEnabled: Flow<Boolean> = context.extensionSettingsDataStore.data.map { preferences ->
        preferences[NETWORK_LOG_ENABLED] ?: false
    }

    suspend fun setNetworkLogEnabled(enabled: Boolean) {
        context.extensionSettingsDataStore.edit { preferences ->
            preferences[NETWORK_LOG_ENABLED] = enabled
        }
    }
}
