package com.example.panelceviri.data.analysis

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val CHAPTER_FINGERPRINTS = stringPreferencesKey("chapter_fingerprints")

val Context.detectionFingerprintDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "detection_fingerprints",
)

/**
 * Bölümün hangi algılama modu + model sürümüyle tarandığını tutan küçük
 * DataStore haritası (Room v10 şeması değişmez).
 *
 * Harita en fazla [MAX_ENTRIES] bölüm saklar; en eski kayıtlar düşer. Çeviri
 * sırasında uyuşmazlık uyarısı bu kayıttan üretilecek (13.2).
 */
@Singleton
class ChapterDetectionFingerprintStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    private data class Entry(val fingerprint: String, val updatedAt: Long)

    @Serializable
    private data class Payload(val entries: Map<String, Entry> = emptyMap())

    suspend fun put(chapterId: Long, fingerprint: String) {
        if (chapterId <= 0L || fingerprint.isBlank()) return
        context.detectionFingerprintDataStore.edit { preferences ->
            val current = decode(preferences[CHAPTER_FINGERPRINTS])
            val merged = current.entries.toMutableMap()
            merged[chapterId.toString()] = Entry(fingerprint, System.currentTimeMillis())
            val trimmed = merged.entries
                .sortedByDescending { it.value.updatedAt }
                .take(MAX_ENTRIES)
                .associate { it.key to it.value }
            preferences[CHAPTER_FINGERPRINTS] = json.encodeToString(Payload(trimmed))
        }
    }

    suspend fun get(chapterId: Long): String? {
        if (chapterId <= 0L) return null
        return all()[chapterId]
    }

    suspend fun all(): Map<Long, String> {
        val preferences = context.detectionFingerprintDataStore.data
            .catch { emit(emptyPreferences()) }
            .first()
        val payload = decode(preferences[CHAPTER_FINGERPRINTS])
        return payload.entries.mapNotNull { (key, value) ->
            val id = key.toLongOrNull() ?: return@mapNotNull null
            id to value.fingerprint
        }.toMap()
    }

    suspend fun clear() {
        context.detectionFingerprintDataStore.edit { preferences ->
            preferences.remove(CHAPTER_FINGERPRINTS)
        }
    }

    private fun decode(raw: String?): Payload {
        if (raw.isNullOrBlank()) return Payload()
        return runCatching { json.decodeFromString<Payload>(raw) }.getOrDefault(Payload())
    }

    companion object {
        const val MAX_ENTRIES = 200
    }
}
