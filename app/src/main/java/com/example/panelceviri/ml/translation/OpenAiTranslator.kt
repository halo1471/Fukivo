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

/** OpenAI uyumlu `/chat/completions` motoru. */
class OpenAiTranslator(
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
        val body = buildOpenAiChatBody(
            model = profile.model,
            systemPrompt = systemPrompt,
            userPrompt = userPrompt,
            temperature = temperature,
            topP = topP,
            maxTokens = maxTokens,
            jsonMode = jsonMode,
        ).toString()

        val builder = Request.Builder()
            .url(profile.baseUrl.trimEnd('/') + "/chat/completions")
            .post(body.toRequestBody(JSON_MEDIA))
        profile.apiKey?.takeIf { it.isNotBlank() }?.let { key ->
            builder.header("Authorization", "Bearer $key")
        }

        val response = http.executeText(builder.build())
        val root = kotlinx.serialization.json.Json.parseToJsonElement(requireBody(response, engineLabel))
        val content = root.jsonObject["choices"]?.jsonArray?.firstOrNull()
            ?.jsonObject?.get("message")?.jsonObject?.get("content")?.jsonPrimitive?.content
            ?: throw TranslationHttpException(502, "OpenAI yaniti beklenen bicimde degil.")
        return content
    }

    private companion object {
        val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    }
}

/** OpenAI uyumlu istek gövdesi; [maxTokens] null ise alan yazılmaz. */
internal fun buildOpenAiChatBody(
    model: String,
    systemPrompt: String,
    userPrompt: String,
    temperature: Float,
    topP: Float,
    maxTokens: Int?,
    jsonMode: Boolean,
): kotlinx.serialization.json.JsonObject = buildJsonObject {
    put("model", model)
    put("temperature", temperature)
    put("top_p", topP)
    if (maxTokens != null) put("max_tokens", maxTokens)
    put(
        "messages",
        buildJsonArray {
            add(
                buildJsonObject {
                    put("role", "system")
                    put("content", systemPrompt)
                },
            )
            add(
                buildJsonObject {
                    put("role", "user")
                    put("content", userPrompt)
                },
            )
        },
    )
    if (jsonMode) {
        put(
            "response_format",
            buildJsonObject { put("type", "json_object") },
        )
    }
}
