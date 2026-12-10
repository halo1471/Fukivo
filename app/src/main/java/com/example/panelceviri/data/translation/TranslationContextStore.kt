package com.example.panelceviri.data.translation

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.panelceviri.domain.reader.ReaderSeriesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val CONTEXT_STORE_NAME = "translation_context"
private val CONTEXT_KEY = stringPreferencesKey("context_json")
private const val MAX_LINES = 5

val Context.translationContextDataStore: DataStore<Preferences> by preferencesDataStore(
    name = CONTEXT_STORE_NAME,
)

private val contextJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

/**
 * Seri bazli son cevrilmis satirlar (baglam). Aşama 10 sayfa cevirisi
 * tamamlandikca burayi dolduracak; bu adimda API hazir.
 */
class TranslationContextStore(
    private val dataStore: DataStore<Preferences>,
) {

    fun observe(key: ReaderSeriesKey): Flow<List<String>> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences.decode()[key.storageKey].orEmpty() }

    suspend fun getLastLines(key: ReaderSeriesKey): List<String> = observe(key).first()

    suspend fun saveLastLines(key: ReaderSeriesKey, lines: List<String>) {
        val cleaned = lines.map { it.trim() }.filter { it.isNotEmpty() }.takeLast(MAX_LINES)
        dataStore.edit { preferences ->
            val all = preferences.decode().toMutableMap()
            if (cleaned.isEmpty()) all.remove(key.storageKey) else all[key.storageKey] = cleaned
            preferences[CONTEXT_KEY] = contextJson.encodeToString(all)
        }
    }

    suspend fun clear(key: ReaderSeriesKey) = saveLastLines(key, emptyList())

    private fun Preferences.decode(): Map<String, List<String>> {
        val raw = this[CONTEXT_KEY] ?: return emptyMap()
        return runCatching {
            contextJson.decodeFromString<Map<String, List<String>>>(raw)
        }.getOrDefault(emptyMap())
    }
}
