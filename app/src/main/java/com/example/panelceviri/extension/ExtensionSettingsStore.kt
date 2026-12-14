package com.example.panelceviri.extension

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private const val DATA_STORE_NAME = "extension_settings"
private val NETWORK_LOG_ENABLED = booleanPreferencesKey("network_log_enabled")
private val SHOW_NSFW_SOURCES = booleanPreferencesKey("show_nsfw_sources")
private val FAVORITE_SOURCES = stringSetPreferencesKey("favorite_sources")
private val EXTENSION_UPDATE_LAST_CHECKED_AT = longPreferencesKey("extension_update_last_checked_at")
private val EXTENSION_UPDATE_INTERVAL = stringPreferencesKey("extension_update_interval")
private val EXTENSION_UPDATE_WIFI_ONLY = booleanPreferencesKey("extension_update_wifi_only")
private val SOURCES_LANGUAGE_FILTER = stringPreferencesKey("sources_language_filter")
private const val LANGUAGES_KEY_PREFIX = "selected_languages:"
private const val STORE_ETAG_PREFIX = "extension_store_etag:"
private const val STORE_LAST_MODIFIED_PREFIX = "extension_store_last_modified:"

val Context.extensionSettingsDataStore: DataStore<Preferences> by preferencesDataStore(name = DATA_STORE_NAME)

private fun languagesKey(pkgName: String) = stringSetPreferencesKey(LANGUAGES_KEY_PREFIX + pkgName)
private fun storeEtagKey(url: String) = stringPreferencesKey(STORE_ETAG_PREFIX + url.trim())
private fun storeLastModifiedKey(url: String) = stringPreferencesKey(STORE_LAST_MODIFIED_PREFIX + url.trim())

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

    /** Yedek içe aktarımı için dil seçimlerini toplu değiştirir (eski anahtarlar temizlenir). */
    suspend fun setSelectedLanguagesByExtension(selected: Map<String, Set<String>>) {
        context.extensionSettingsDataStore.edit { preferences ->
            preferences.asMap().keys
                .filter { it.name.startsWith(LANGUAGES_KEY_PREFIX) }
                .forEach { preferences.remove(it) }
            selected.forEach { (pkgName, languages) ->
                preferences[languagesKey(pkgName)] = languages
            }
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

    /** Yedek içe aktarımı için favori kaynakları toplu değiştirir. */
    suspend fun setFavoriteSources(keys: Set<String>) {
        context.extensionSettingsDataStore.edit { preferences ->
            preferences[FAVORITE_SOURCES] = keys
        }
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

    /** Conditional repo request metadata; no repo content is stored here. */
    fun storeHttpEtag(url: String): Flow<String?> =
        context.extensionSettingsDataStore.data.map { preferences -> preferences[storeEtagKey(url)] }

    fun storeHttpLastModified(url: String): Flow<String?> =
        context.extensionSettingsDataStore.data.map { preferences -> preferences[storeLastModifiedKey(url)] }

    suspend fun storeHttpValidator(url: String): StoreHttpValidator {
        val preferences = context.extensionSettingsDataStore.data.first()
        return StoreHttpValidator(
            etag = preferences[storeEtagKey(url)],
            lastModified = preferences[storeLastModifiedKey(url)],
        )
    }

    suspend fun setStoreHttpValidator(url: String, etag: String?, lastModified: String?) {
        context.extensionSettingsDataStore.edit { preferences ->
            val etagKey = storeEtagKey(url)
            val lastModifiedKey = storeLastModifiedKey(url)
            val cleanEtag = etag?.trim()?.takeIf { it.isNotEmpty() }
            val cleanLastModified = lastModified?.trim()?.takeIf { it.isNotEmpty() }
            if (cleanEtag == null) preferences.remove(etagKey) else preferences[etagKey] = cleanEtag
            if (cleanLastModified == null) {
                preferences.remove(lastModifiedKey)
            } else {
                preferences[lastModifiedKey] = cleanLastModified
            }
        }
    }

    val extensionUpdateLastCheckedAt: Flow<Long?> =
        context.extensionSettingsDataStore.data.map { preferences -> preferences[EXTENSION_UPDATE_LAST_CHECKED_AT] }

    suspend fun setExtensionUpdateLastCheckedAt(timestamp: Long) {
        context.extensionSettingsDataStore.edit { preferences ->
            preferences[EXTENSION_UPDATE_LAST_CHECKED_AT] = timestamp
        }
    }

    val extensionUpdateInterval: Flow<String> =
        context.extensionSettingsDataStore.data.map { preferences ->
            preferences[EXTENSION_UPDATE_INTERVAL] ?: "off"
        }

    suspend fun setExtensionUpdateInterval(value: String) {
        context.extensionSettingsDataStore.edit { preferences ->
            preferences[EXTENSION_UPDATE_INTERVAL] = value
        }
    }

    val extensionUpdateWifiOnly: Flow<Boolean> =
        context.extensionSettingsDataStore.data.map { preferences ->
            preferences[EXTENSION_UPDATE_WIFI_ONLY] ?: false
        }

    suspend fun setExtensionUpdateWifiOnly(enabled: Boolean) {
        context.extensionSettingsDataStore.edit { preferences ->
            preferences[EXTENSION_UPDATE_WIFI_ONLY] = enabled
        }
    }

    /** Kaynaklar ekranındaki genel dil filtresi; null/yoksa "Tümü". */
    val sourcesLanguageFilter: Flow<String?> =
        context.extensionSettingsDataStore.data.map { preferences ->
            preferences[SOURCES_LANGUAGE_FILTER]?.trim()?.takeIf { it.isNotEmpty() }
        }

    suspend fun setSourcesLanguageFilter(language: String?) {
        context.extensionSettingsDataStore.edit { preferences ->
            val clean = language?.trim()?.takeIf { it.isNotEmpty() }
            if (clean == null) {
                preferences.remove(SOURCES_LANGUAGE_FILTER)
            } else {
                preferences[SOURCES_LANGUAGE_FILTER] = clean
            }
        }
    }
}

data class StoreHttpValidator(
    val etag: String?,
    val lastModified: String?,
)
