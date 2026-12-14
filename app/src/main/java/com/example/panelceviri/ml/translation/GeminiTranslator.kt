package com.example.panelceviri.ml.translation

import com.example.panelceviri.domain.translation.EngineProfile
import com.example.panelceviri.domain.translation.TranslationRequest
import com.example.panelceviri.domain.translation.TranslationResult
import com.example.panelceviri.domain.translation.Translator
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Google Gemini motoru.
 *
 * API anahtari **yalnizca** `x-goog-api-key` basliginda gonderilir; URL'ye asla
 * eklenmez.
 */
class GeminiTranslator(
    private val profile: EngineProfile,
    private val http: OkHttpClient,
) : Translator, LlmChatClient {

    override val engineLabel: String = profile.name
    override val supportsVision: Boolean = profile.supportsVision

    private val executor = LlmBatchExecutor(this)

    override suspend fun translate(request: TranslationRequest): TranslationResult =
        executor.translate(
            request,
            profile.systemPrompt,
            profile.temperature,
            profile.topP,
            profile.maxTokens,
        )

    override suspend fun complete(
        systemPrompt: String,
        userPrompt: String,
        temperature: Float,
        jsonMode: Boolean,
        topP: Float,
        maxTokens: Int?,
    ): String {
        val body = buildGeminiBody(
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            temperature = temperature,
            topP = topP,
            maxTokens = maxTokens,
            jsonMode = jsonMode,
        ).toString()

        val url = profile.baseUrl.trimEnd('/') +
            "/models/" + profile.model + ":generateContent"
        val builder = Request.Builder().url(url).post(body.toRequestBody(JSON_MEDIA))
        profile.apiKey?.takeIf { it.isNotBlank() }?.let { key ->
            builder.header("x-goog-api-key", key)
        }

        val response = http.executeText(builder.build())
        val root = kotlinx.serialization.json.Json.parseToJsonElement(requireBody(response, engineLabel))
        val text = root.jsonObject["candidates"]?.jsonArray?.firstOrNull()
            ?.jsonObject?.get("content")?.jsonObject?.get("parts")?.jsonArray
            ?.mapNotNull { it.jsonObject["text"]?.jsonPrimitive?.content }
            ?.joinToString("")
            .orEmpty()
        if (text.isBlank()) throw TranslationHttpException(502, "Gemini bos yanit dondurdu.")
        return text
    }

    private companion object {
        val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    }
}

/** Gemini istek gövdesi; [maxTokens] null ise alan yazılmaz. */
internal fun buildGeminiBody(
    systemPrompt: String,
    userPrompt: String,
    temperature: Float,
    topP: Float,
    maxTokens: Int?,
    jsonMode: Boolean,
): kotlinx.serialization.json.JsonObject = buildJsonObject {
    put("systemInstruction", buildJsonObject {
        put("parts", buildJsonArray { add(buildJsonObject { put("text", systemPrompt) }) })
    })
    put("contents", buildJsonArray {
        add(buildJsonObject {
            put("role", "user")
            put("parts", buildJsonArray { add(buildJsonObject { put("text", userPrompt) }) })
        })
    })
    put("generationConfig", buildJsonObject {
        put("temperature", temperature)
        put("topP", topP)
        if (maxTokens != null) put("maxOutputTokens", maxTokens)
        if (jsonMode) put("responseMimeType", "application/json")
    })
}
