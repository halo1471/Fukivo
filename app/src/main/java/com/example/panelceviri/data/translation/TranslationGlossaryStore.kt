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

private const val GLOSSARY_STORE_NAME = "translation_glossary"
private val GLOSSARY_KEY = stringPreferencesKey("glossary_json")

val Context.translationGlossaryDataStore: DataStore<Preferences> by preferencesDataStore(
    name = GLOSSARY_STORE_NAME,
)

private val glossaryJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

/** Seri bazli karakter/terim sozlugu. */
class TranslationGlossaryStore(
    private val dataStore: DataStore<Preferences>,
) {

    fun observe(key: ReaderSeriesKey): Flow<Map<String, String>> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences.decode()[key.storageKey].orEmpty() }

    suspend fun get(key: ReaderSeriesKey): Map<String, String> = observe(key).first()

    /** Ayar yedeği için tüm sözlükleri döner (seri storageKey -> terimler). */
    suspend fun all(): Map<String, Map<String, String>> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences.decode() }
        .first()

    /** Ayar yedeği içe aktarımı için sözlüklerin tamamını değiştirir. */
    suspend fun replaceAll(all: Map<String, Map<String, String>>) {
        dataStore.edit { preferences ->
            val clean = all.entries
                .mapNotNull { (seriesKey, terms) ->
                    val cleanTerms = terms.entries
                        .mapNotNull { (source, target) ->
                            val s = source.trim()
                            val t = target.trim()
                            if (s.isEmpty() || t.isEmpty()) null else s to t
                        }
                        .toMap()
                    if (cleanTerms.isEmpty()) null else seriesKey to cleanTerms
                }
                .toMap()
            preferences[GLOSSARY_KEY] = glossaryJson.encodeToString(clean)
        }
    }

    suspend fun upsert(key: ReaderSeriesKey, source: String, target: String) {
        val cleanSource = source.trim()
        val cleanTarget = target.trim()
        if (cleanSource.isEmpty() || cleanTarget.isEmpty()) return
        dataStore.edit { preferences ->
            val all = preferences.decode().toMutableMap()
            val series = all[key.storageKey].orEmpty().toMutableMap()
            series[cleanSource] = cleanTarget
            all[key.storageKey] = series
            preferences[GLOSSARY_KEY] = glossaryJson.encodeToString(all)
        }
    }

    suspend fun remove(key: ReaderSeriesKey, source: String) {
        dataStore.edit { preferences ->
            val all = preferences.decode().toMutableMap()
            val series = all[key.storageKey].orEmpty().toMutableMap()
            series.remove(source)
            if (series.isEmpty()) all.remove(key.storageKey) else all[key.storageKey] = series
            preferences[GLOSSARY_KEY] = glossaryJson.encodeToString(all)
        }
    }

    private fun Preferences.decode(): Map<String, Map<String, String>> {
        val raw = this[GLOSSARY_KEY] ?: return emptyMap()
        return runCatching {
            glossaryJson.decodeFromString<Map<String, Map<String, String>>>(raw)
        }.getOrDefault(emptyMap())
    }
}
