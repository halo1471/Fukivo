package com.example.panelceviri.ml.translation

import com.example.panelceviri.domain.translation.EngineProfile
import com.example.panelceviri.domain.translation.TranslationBubbleResult
import com.example.panelceviri.domain.translation.TranslationException
import com.example.panelceviri.domain.translation.TranslationErrorKind
import com.example.panelceviri.domain.translation.TranslationRequest
import com.example.panelceviri.domain.translation.TranslationResult
import com.example.panelceviri.domain.translation.Translator
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * DeepL resmi API'si. Free (`:fx`) ve Pro uclari desteklenir; `:fx` anahtari
 * `api-free.deepl.com` adresine, digerleri `api.deepl.com` adresine gider.
 * Anahtar yalnizca `Authorization` basliginda tasinir.
 */
class DeepLApiTranslator(
    private val profile: EngineProfile,
    private val http: OkHttpClient,
) : Translator {

    override val engineLabel: String = profile.name
    override val supportsVision: Boolean = false

    private val key: String get() = profile.apiKey.orEmpty()

    private val endpoint: String
        get() {
            val configured = profile.baseUrl.trim().trimEnd('/')
            if (configured.isNotBlank() && configured != "https://api-free.deepl.com") {
                return configured
            }
            return if (key.endsWith(":fx")) {
                "https://api-free.deepl.com"
            } else {
                "https://api.deepl.com"
            }
        }

    override suspend fun translate(request: TranslationRequest): TranslationResult {
        if (key.isBlank()) {
            throw TranslationException(TranslationErrorKind.PERMANENT, "DeepL API anahtari gerekli.")
        }
        val bubbles = request.bubbles.filter { request.includeSfx || !it.isSfx }
        if (bubbles.isEmpty()) return TranslationResult(emptyList(), engineLabel)

        val form = FormBody.Builder()
            .add("target_lang", request.targetLanguage.uppercase())
            .add("split_sentences", "1")
        if (request.sourceLanguage != "auto") {
            form.add("source_lang", request.sourceLanguage.uppercase())
        }
        bubbles.forEach { form.add("text", it.text) }

        val httpRequest = Request.Builder()
            .url("$endpoint/v2/translate")
            .header("Authorization", "DeepL-Auth-Key $key")
            .post(form.build())
            .build()

        val raw = http.executeText(httpRequest)
        val root = Json.parseToJsonElement(requireBody(raw, engineLabel)).jsonObject
        val translations = root["translations"]?.jsonArray ?: throw TranslationHttpException(
            502,
            "DeepL yaniti beklenen bicimde degil.",
        )
        val results = translations.mapIndexed { index, element ->
            val text = element.jsonObject["text"]?.jsonPrimitive?.content.orEmpty()
            TranslationBubbleResult(
                id = bubbles.getOrNull(index)?.id ?: index,
                text = text,
            )
        }
        return TranslationResult(results, engineLabel)
    }
}
