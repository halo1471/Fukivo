package com.example.panelceviri.ml.translation

import com.example.panelceviri.domain.translation.EngineProfile
import com.example.panelceviri.domain.translation.TranslationBubbleResult
import com.example.panelceviri.domain.translation.TranslationRequest
import com.example.panelceviri.domain.translation.TranslationResult
import com.example.panelceviri.domain.translation.Translator
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** LibreTranslate motoru. Uc nokta ve anahtar yapilandirilabilir. */
class LibreTranslateTranslator(
    private val profile: EngineProfile,
    private val http: OkHttpClient,
) : Translator {

    override val engineLabel: String = profile.name
    override val supportsVision: Boolean = false

    override suspend fun translate(request: TranslationRequest): TranslationResult {
        val bubbles = request.bubbles.filter { request.includeSfx || !it.isSfx }
        if (bubbles.isEmpty()) return TranslationResult(emptyList(), engineLabel)

        val body = buildJsonObject {
            put("q", buildJsonArray { bubbles.forEach { add(it.text.toJsonString()) } })
            put("source", request.sourceLanguage)
            put("target", request.targetLanguage)
            put("format", "text")
            profile.apiKey?.takeIf { it.isNotBlank() }?.let { put("api_key", it) }
        }.toString()

        val httpRequest = Request.Builder()
            .url(profile.baseUrl.trimEnd('/') + "/translate")
            .post(body.toRequestBody(JSON_MEDIA))
            .build()

        val raw = http.executeText(httpRequest)
        val root = Json.parseToJsonElement(requireBody(raw, engineLabel))
        val translated = root.let { element ->
            val obj = element as? kotlinx.serialization.json.JsonObject
            obj?.get("translatedText")
        }
        val texts: List<String> = when {
            translated == null -> emptyList()
            translated is kotlinx.serialization.json.JsonArray ->
                translated.map { it.jsonPrimitive.content }
            else -> listOf(translated.jsonPrimitive.content)
        }

        val results = bubbles.mapIndexed { index, bubble ->
            TranslationBubbleResult(
                id = bubble.id,
                text = texts.getOrNull(index) ?: texts.firstOrNull() ?: bubble.text,
            )
        }
        return TranslationResult(results, engineLabel)
    }

    private fun String.toJsonString() =
        kotlinx.serialization.json.JsonPrimitive(this)

    private companion object {
        val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    }
}
