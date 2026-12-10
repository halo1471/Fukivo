package com.example.panelceviri.data.translation

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import android.content.Context
import com.example.panelceviri.domain.translation.ApiKeyUpdate
import com.example.panelceviri.domain.translation.EngineProfile
import com.example.panelceviri.domain.translation.EngineProfileDraft
import com.example.panelceviri.domain.translation.EngineProfileSummary
import com.example.panelceviri.domain.translation.LocalApiMode
import com.example.panelceviri.domain.translation.TranslationEngineType
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val PROFILES_STORE_NAME = "translation_profiles"
private val PROFILES_BLOB_KEY = stringPreferencesKey("profiles_blob")

val Context.translationProfilesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = PROFILES_STORE_NAME,
)

private val profileJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

/**
 * Motor profillerini DataStore'da **sifrelenmis tek blob** olarak saklar.
 * API anahtarli profiller duz metin olarak yazilmaz; cihaz disi yedeklere
 * girmemesi icin ilgili DataStore dosyasi yedek kurallarindan cikarilir.
 */
class TranslationProfileStore(
    private val dataStore: DataStore<Preferences>,
    private val cipher: SecretCipher,
) {

    val profiles: Flow<List<EngineProfile>> = dataStore.data
        .catch { emit(emptyPreferences()) }
        .map { preferences -> preferences.decodeProfiles() }

    val summaries: Flow<List<EngineProfileSummary>> = profiles.map { list ->
        list.map { it.toSummary() }
    }

    suspend fun getProfile(id: String): EngineProfile? =
        dataStore.data.catch { emit(emptyPreferences()) }
            .map { it.decodeProfiles() }
            .first()
            .firstOrNull { it.id == id }

    /**
     * Taslaktan profil olusturur/gunceller. Var olan profil varsa ve
     * [EngineProfileDraft.apiKeyUpdate] `Keep` ise kayitli anahtar korunur.
     */
    suspend fun upsert(draft: EngineProfileDraft): EngineProfile {
        val current = dataStore.data.catch { emit(emptyPreferences()) }
            .map { it.decodeProfiles() }
            .first()
            .toMutableList()

        val id = draft.id ?: UUID.randomUUID().toString()
        val existing = current.firstOrNull { it.id == id }
        val apiKey = when (val update = draft.apiKeyUpdate) {
            is ApiKeyUpdate.Keep -> existing?.apiKey
            is ApiKeyUpdate.Replace -> update.value.trim().takeIf { it.isNotEmpty() }
            ApiKeyUpdate.Clear -> null
        }

        val profile = EngineProfile(
            id = id,
            name = draft.name,
            type = draft.type,
            baseUrl = draft.baseUrl,
            model = draft.model,
            apiKey = apiKey,
            supportsVision = draft.supportsVision,
            enabled = draft.enabled,
            localApi = draft.localApi,
            deepLxUrl = draft.deepLxUrl,
            temperature = draft.temperature,
            systemPrompt = draft.systemPrompt,
            maxConcurrentRequests = draft.maxConcurrentRequests,
            createdAt = existing?.createdAt ?: System.currentTimeMillis(),
        ).normalized()

        val index = current.indexOfFirst { it.id == id }
        if (index >= 0) current[index] = profile else current += profile
        persist(current)
        return profile
    }

    suspend fun delete(id: String) {
        val current = dataStore.data.catch { emit(emptyPreferences()) }
            .map { it.decodeProfiles() }
            .first()
        persist(current.filterNot { it.id == id })
    }

    suspend fun setEnabled(id: String, enabled: Boolean) {
        val current = dataStore.data.catch { emit(emptyPreferences()) }
            .map { it.decodeProfiles() }
            .first()
            .map { if (it.id == id) it.copy(enabled = enabled) else it }
        persist(current)
    }

    private suspend fun persist(profiles: List<EngineProfile>) {
        val dtos = profiles.map { it.toDto() }
        val blob = profileJson.encodeToString(dtos)
        val encrypted = cipher.encrypt(blob)
        dataStore.edit { preferences -> preferences[PROFILES_BLOB_KEY] = encrypted }
    }

    private fun Preferences.decodeProfiles(): List<EngineProfile> {
        val raw = this[PROFILES_BLOB_KEY] ?: return emptyList()
        return runCatching {
            val plain = cipher.decrypt(raw)
            profileJson.decodeFromString<List<EngineProfileDto>>(plain).map { it.toDomain() }
        }.getOrDefault(emptyList())
    }
}

@Serializable
private data class EngineProfileDto(
    val id: String,
    val name: String,
    val type: String,
    val baseUrl: String,
    val model: String,
    val apiKey: String? = null,
    val supportsVision: Boolean = false,
    val enabled: Boolean = true,
    val localApi: String = "OPENAI_COMPATIBLE",
    val deepLxUrl: String = "",
    val temperature: Float = 0.3f,
    val systemPrompt: String = "",
    val maxConcurrentRequests: Int = 2,
    val createdAt: Long = 0L,
)

private fun EngineProfile.toDto(): EngineProfileDto = EngineProfileDto(
    id = id,
    name = name,
    type = type.name,
    baseUrl = baseUrl,
    model = model,
    apiKey = apiKey,
    supportsVision = supportsVision,
    enabled = enabled,
    localApi = localApi.name,
    deepLxUrl = deepLxUrl,
    temperature = temperature,
    systemPrompt = systemPrompt,
    maxConcurrentRequests = maxConcurrentRequests,
    createdAt = createdAt,
)

private fun EngineProfileDto.toDomain(): EngineProfile = EngineProfile(
    id = id,
    name = name,
    type = runCatching { TranslationEngineType.valueOf(type) }
        .getOrDefault(TranslationEngineType.OPENAI),
    baseUrl = baseUrl,
    model = model,
    apiKey = apiKey,
    supportsVision = supportsVision,
    enabled = enabled,
    localApi = runCatching { LocalApiMode.valueOf(localApi) }
        .getOrDefault(LocalApiMode.OPENAI_COMPATIBLE),
    deepLxUrl = deepLxUrl,
    temperature = temperature,
    systemPrompt = systemPrompt,
    maxConcurrentRequests = maxConcurrentRequests,
    createdAt = createdAt,
)
