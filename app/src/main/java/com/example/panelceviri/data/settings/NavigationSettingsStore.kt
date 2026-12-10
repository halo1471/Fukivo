package com.example.panelceviri.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.panelceviri.domain.navigation.MainTab
import com.example.panelceviri.domain.navigation.NavigationPreferences
import com.example.panelceviri.domain.navigation.sanitizeNavigationOrder
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val DATA_STORE_NAME = "navigation_settings"
private val ORDER_KEY = stringPreferencesKey("tab_order_json")
private val VISIBLE_KEY = stringPreferencesKey("tab_visible_json")

val Context.navigationSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = DATA_STORE_NAME,
)

private val navigationJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

/**
 * Alt gezinme sırası/görünürlüğü tercihi. Bozuk veya eksik kayıt güvenli
 * varsayılanlara düşer; SETTINGS sanitize ile her zaman görünür kalır.
 */
@Singleton
class NavigationSettingsStore(
    private val dataStore: DataStore<Preferences>,
) {

    val preferences: Flow<NavigationPreferences> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences.toNavigationPreferences() }

    suspend fun save(preferences: NavigationPreferences) {
        val sanitized = preferences.sanitized()
        dataStore.edit { prefs ->
            prefs[ORDER_KEY] = navigationJson.encodeToString(
                sanitized.order.map { it.name },
            )
            prefs[VISIBLE_KEY] = navigationJson.encodeToString(
                sanitized.visible.map { it.name },
            )
        }
    }

    suspend fun reset() {
        dataStore.edit { prefs ->
            prefs.remove(ORDER_KEY)
            prefs.remove(VISIBLE_KEY)
        }
    }

    private fun Preferences.toNavigationPreferences(): NavigationPreferences {
        val order = decodeTabs(this[ORDER_KEY])?.let { sanitizeNavigationOrder(it) }
        val visible = decodeTabs(this[VISIBLE_KEY])?.toSet()
        return NavigationPreferences(
            order = order ?: NavigationPreferences.DEFAULTS.order,
            visible = visible ?: NavigationPreferences.DEFAULTS.visible,
        ).sanitized()
    }

    private fun decodeTabs(raw: String?): List<MainTab>? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            navigationJson.decodeFromString<List<String>>(raw)
                .mapNotNull { name -> runCatching { MainTab.valueOf(name) }.getOrNull() }
        }.getOrNull()
    }
}
