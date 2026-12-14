package com.example.panelceviri.domain.translation

import java.net.URI

/** Profil duzenleme formundan gelen API anahtari degisikligi. */
sealed interface ApiKeyUpdate {
    data object Keep : ApiKeyUpdate
    data class Replace(val value: String) : ApiKeyUpdate
    data object Clear : ApiKeyUpdate
}

/**
 * Bir ceviri motoru profili.
 *
 * [apiKey] yalnizca bellekte ve sifreli profil deposunda tutulur. DataStore'a
 * duz metin olarak yazilmaz, URL'ye eklenmez ve loglanmaz.
 */
data class EngineProfile(
    val id: String,
    val name: String,
    val type: TranslationEngineType,
    val baseUrl: String = type.defaultBaseUrl(),
    val model: String = type.defaultModel(),
    val apiKey: String? = null,
    val supportsVision: Boolean = false,
    val enabled: Boolean = true,
    val localApi: LocalApiMode = LocalApiMode.OPENAI_COMPATIBLE,
    val deepLxUrl: String = "",
    /** Örnekleme sıcaklığı (0.0–1.5). Yalnızca LLM tiplerinde anlamlıdır. */
    val temperature: Float = 0.3f,
    /** Nucleus sampling eşiği (0.1–1.0). Yalnızca LLM tiplerinde anlamlıdır. */
    val topP: Float = 0.85f,
    /** Yanıt için üst sınır; null ise sunucu varsayılanı kullanılır. */
    val maxTokens: Int? = null,
    val systemPrompt: String = DEFAULT_TRANSLATION_SYSTEM_PROMPT,
    val maxConcurrentRequests: Int = 2,
    val createdAt: Long = 0L,
) {

    fun normalized(): EngineProfile {
        val cleanType = type
        val cleanBase = when {
            !cleanType.usesBaseUrl() -> ""
            baseUrl.isBlank() -> cleanType.defaultBaseUrl()
            else -> baseUrl.trim().trimEnd('/')
        }
        val cleanModel = model.trim().ifBlank { cleanType.defaultModel() }
        return copy(
            name = name.trim().ifBlank { cleanType.label },
            baseUrl = cleanBase,
            model = cleanModel,
            apiKey = apiKey?.trim()?.takeIf { it.isNotEmpty() },
            supportsVision = cleanType.supportsVisionOption && supportsVision,
            localApi = if (cleanType == TranslationEngineType.LOCAL) {
                localApi
            } else {
                LocalApiMode.OPENAI_COMPATIBLE
            },
            deepLxUrl = if (cleanType == TranslationEngineType.DEEPL_FREE) {
                deepLxUrl.trim()
            } else {
                ""
            },
            temperature = temperature.coerceIn(0f, 1.5f),
            topP = topP.coerceIn(0.1f, 1f),
            maxTokens = maxTokens?.takeIf { it > 0 },
            systemPrompt = systemPrompt.trim().ifBlank { DEFAULT_TRANSLATION_SYSTEM_PROMPT },
            maxConcurrentRequests = maxConcurrentRequests.coerceIn(1, 4),
        )
    }

    /** Genel internette OpenAI/benzeri servisler icin anahtar gerekir; ozel LAN'da opsiyoneldir. */
    fun requiresApiKey(): Boolean = when (type) {
        TranslationEngineType.OPENAI,
        TranslationEngineType.GEMINI,
        -> {
            val host = runCatching { URI(baseUrl.trim()).host }.getOrNull()
            host == null || !TranslationUrlValidator.isPrivateHost(host)
        }

        TranslationEngineType.DEEPL_API -> true
        TranslationEngineType.LOCAL,
        TranslationEngineType.GOOGLE_FREE,
        TranslationEngineType.DEEPL_FREE,
        TranslationEngineType.MLKIT_OFFLINE,
        TranslationEngineType.LIBRE_TRANSLATE,
        -> false
    }

    fun validationErrors(): List<String> {
        val errors = mutableListOf<String>()
        if (name.isBlank()) errors += "Profil adı boş olamaz."
        if (type.isLlm && model.isBlank()) errors += "Model adı gerekli."
        if (type.usesBaseUrl()) {
            if (baseUrl.isBlank()) {
                errors += "Sunucu adresi gerekli."
            } else {
                when (val result = TranslationUrlValidator.validate(baseUrl)) {
                    is TranslationUrlValidator.Result.Rejected -> errors += result.reason
                    TranslationUrlValidator.Result.Allowed -> Unit
                }
            }
        }
        if (type == TranslationEngineType.DEEPL_FREE && deepLxUrl.isNotBlank()) {
            when (val result = TranslationUrlValidator.validate(deepLxUrl)) {
                is TranslationUrlValidator.Result.Rejected -> errors += "DeepLX: ${result.reason}"
                TranslationUrlValidator.Result.Allowed -> Unit
            }
        }
        if (requiresApiKey() && apiKey.isNullOrBlank()) {
            errors += "Bu motor için API anahtarı gerekli."
        }
        return errors
    }

    fun toSummary(): EngineProfileSummary = EngineProfileSummary(
        id = id,
        name = name,
        type = type,
        baseUrl = baseUrl,
        model = model,
        supportsVision = supportsVision,
        enabled = enabled,
        localApi = localApi,
        deepLxUrl = deepLxUrl,
        temperature = temperature,
        topP = topP,
        maxTokens = maxTokens,
        systemPrompt = systemPrompt,
        maxConcurrentRequests = maxConcurrentRequests,
        hasApiKey = !apiKey.isNullOrBlank(),
        createdAt = createdAt,
    )

    override fun toString(): String =
        "EngineProfile(id=$id, name=$name, type=$type, baseUrl=$baseUrl, " +
            "model=$model, apiKey=${if (apiKey.isNullOrBlank()) "null" else "***"}, " +
            "supportsVision=$supportsVision, enabled=$enabled)"
}

/** UI'ya giden, anahtar icermeyen profil ozeti. */
data class EngineProfileSummary(
    val id: String,
    val name: String,
    val type: TranslationEngineType,
    val baseUrl: String,
    val model: String,
    val supportsVision: Boolean,
    val enabled: Boolean,
    val localApi: LocalApiMode,
    val deepLxUrl: String,
    val temperature: Float,
    val topP: Float,
    val maxTokens: Int?,
    val systemPrompt: String,
    val maxConcurrentRequests: Int,
    val hasApiKey: Boolean,
    val createdAt: Long,
)

/** Profil editorunden gelen taslak. */
data class EngineProfileDraft(
    val id: String? = null,
    val name: String,
    val type: TranslationEngineType,
    val baseUrl: String,
    val model: String,
    val supportsVision: Boolean,
    val enabled: Boolean = true,
    val localApi: LocalApiMode = LocalApiMode.OPENAI_COMPATIBLE,
    val deepLxUrl: String = "",
    val temperature: Float = 0.3f,
    val topP: Float = 0.85f,
    val maxTokens: Int? = null,
    val systemPrompt: String = DEFAULT_TRANSLATION_SYSTEM_PROMPT,
    val maxConcurrentRequests: Int = 2,
    val apiKeyUpdate: ApiKeyUpdate = ApiKeyUpdate.Keep,
)
