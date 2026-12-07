package com.example.panelceviri.extension

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private const val DATA_STORE_NAME = "extension_settings"
private val NETWORK_LOG_ENABLED = booleanPreferencesKey("network_log_enabled")
private val SHOW_NSFW_SOURCES = booleanPreferencesKey("show_nsfw_sources")
private val FAVORITE_SOURCES = stringSetPreferencesKey("favorite_sources")
private const val LANGUAGES_KEY_PREFIX = "selected_languages:"

val Context.extensionSettingsDataStore: DataStore<Preferences> by preferencesDataStore(name = DATA_STORE_NAME)

private fun languagesKey(pkgName: String) = stringSetPreferencesKey(LANGUAGES_KEY_PREFIX + pkgName)

/** Uzanti hata ayiklama ve dil tercihleri. */
@Singleton
class ExtensionSettingsStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    val networkLogEnabled: Flow<Boolean> = context.extensionSettingsDataStore.data.map { preferences ->
        preferences[NETWORK_LOG_ENABLED] ?: false
    }

    /**
     * Eklenti basina secilen diller. Uzantilar ekrani ve ileride Kesfet ekrani
     * ayni kaynagi buradan okur.
     */
    val selectedLanguagesByExtension: Flow<Map<String, Set<String>>> =
        context.extensionSettingsDataStore.data.map { preferences ->
            preferences.asMap().mapNotNull { (key, value) ->
                if (!key.name.startsWith(LANGUAGES_KEY_PREFIX)) return@mapNotNull null

                val pkgName = key.name.removePrefix(LANGUAGES_KEY_PREFIX)
                val languages = (value as? Set<*>)
                    .orEmpty()
                    .filterIsInstance<String>()
                    .toSet()
                pkgName to languages
            }.toMap()
        }

    /** Tek bir eklentinin secimi (tek eklenti ekranlari icin). */
    fun selectedLanguages(pkgName: String): Flow<Set<String>> =
        context.extensionSettingsDataStore.data.map { preferences ->
            preferences[languagesKey(pkgName)].orEmpty()
        }

    suspend fun setSelectedLanguages(pkgName: String, languages: Set<String>) {
        context.extensionSettingsDataStore.edit { preferences ->
            preferences[languagesKey(pkgName)] = languages
        }
    }

    /** NSFW uzantilarinin kaynaklari varsayilan olarak gizlidir. */
    val showNsfwSources: Flow<Boolean> = context.extensionSettingsDataStore.data.map { preferences ->
        preferences[SHOW_NSFW_SOURCES] ?: false
    }

    suspend fun setShowNsfwSources(show: Boolean) {
        context.extensionSettingsDataStore.edit { preferences ->
            preferences[SHOW_NSFW_SOURCES] = show
        }
    }

    /** Favori kaynak kimlikleri: `<uzanti paketi>#<kaynak id>`. */
    val favoriteSources: Flow<Set<String>> = context.extensionSettingsDataStore.data.map { preferences ->
        preferences[FAVORITE_SOURCES] ?: emptySet()
    }

    suspend fun toggleFavoriteSource(key: String) {
        if (key.isBlank()) return
        context.extensionSettingsDataStore.edit { preferences ->
            val current = preferences[FAVORITE_SOURCES] ?: emptySet()
            preferences[FAVORITE_SOURCES] = if (key in current) current - key else current + key
        }
    }

    suspend fun setNetworkLogEnabled(enabled: Boolean) {
        context.extensionSettingsDataStore.edit { preferences ->
            preferences[NETWORK_LOG_ENABLED] = enabled
        }
    }
}
