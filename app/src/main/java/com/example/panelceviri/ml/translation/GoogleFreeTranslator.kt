package com.example.panelceviri.ml.translation

import com.example.panelceviri.domain.translation.EngineProfile
import com.example.panelceviri.domain.translation.GoogleFreeFallback
import com.example.panelceviri.domain.translation.TranslationBubbleResult
import com.example.panelceviri.domain.translation.TranslationException
import com.example.panelceviri.domain.translation.TranslationErrorKind
import com.example.panelceviri.domain.translation.TranslationRequest
import com.example.panelceviri.domain.translation.TranslationResult
import com.example.panelceviri.domain.translation.Translator
import java.net.URLEncoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Google ucretsiz cevirisi.
 *
 * Sirayla `gtx` -> `dict-chrome-ex` -> `tw-ob` denenir; hepsi basarisizsa
 * WebView yedegi kullanilir. API anahtari gerekmez.
 */
class GoogleFreeTranslator(
    private val profile: EngineProfile,
    private val http: OkHttpClient,
    private val webViewFallback: WebViewTranslationEngine? = null,
) : Translator {

    override val engineLabel: String = profile.name
    override val supportsVision: Boolean = false

    override suspend fun translate(request: TranslationRequest): TranslationResult {
        val bubbles = request.bubbles.filter { request.includeSfx || !it.isSfx }
        if (bubbles.isEmpty()) return TranslationResult(emptyList(), engineLabel)

        val results = bubbles.map { bubble ->
            val text = translateOne(
                text = bubble.text,
                source = request.sourceLanguage,
                target = request.targetLanguage,
            )
            TranslationBubbleResult(id = bubble.id, text = text)
        }
        return TranslationResult(results, engineLabel)
    }

    private suspend fun translateOne(text: String, source: String, target: String): String {
        val encoded = URLEncoder.encode(text, "UTF-8")
        val success = GoogleFreeFallback.runFirstSuccess { variant ->
            val url = "https://translate.googleapis.com/translate_a/single" +
                "?client=$variant&sl=$source&tl=$target&dt=t&q=$encoded"
            runCatching { parseGoogleResponse(http.executeText(Request.Builder().url(url).build())) }
                .getOrNull()?.takeIf { it.isNotBlank() }
        }
        success?.let { return it.value }

        // Tum HTTP varyantlari basarisiz: WebView yedegi.
        val fallback = webViewFallback
            ?: throw TranslationException(
                TranslationErrorKind.BLOCKED,
                "Google ucretsiz cevirisi yanit vermedi; WebView yedegi kullanilamiyor.",
            )
        return fallback.translate(WebViewSite.GOOGLE, text, source, target)
    }

    private fun parseGoogleResponse(raw: String): String {
        val root = Json.parseToJsonElement(requireBody(raw, engineLabel)).jsonArray
        val segments = root.firstOrNull()?.jsonArray ?: return ""
        return segments.mapNotNull { segment ->
            segment.jsonArray.getOrNull(0)?.jsonPrimitive?.content
        }.joinToString("").trim()
    }
}
