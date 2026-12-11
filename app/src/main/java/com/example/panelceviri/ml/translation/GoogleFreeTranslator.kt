package com.example.panelceviri.ml.translation

import com.example.panelceviri.domain.translation.EngineProfile
import com.example.panelceviri.domain.translation.GoogleFreeFallback
import com.example.panelceviri.domain.translation.TranslationBubbleResult
import com.example.panelceviri.domain.translation.TranslationErrorKind
import com.example.panelceviri.domain.translation.TranslationException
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
 * Google ücretsiz çevirisi.
 *
 * Sırayla `gtx` -> `dict-chrome-ex` -> `tw-ob` denenir; her varyant iki
 * Google ana bilgisayarında denenir. Hepsi başarısızsa WebView yedeği
 * kullanılır. API anahtarı gerekmez.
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
        val failures = linkedMapOf<String, MutableSet<String>>()
        val success = GoogleFreeFallback.runFirstSuccess { variant ->
            tryVariant(variant, encoded, source, target, failures)
        }
        success?.let { return it.value }

        // Tüm HTTP varyantları başarısız: WebView yedeği.
        val fallback = webViewFallback
            ?: throw TranslationException(
                TranslationErrorKind.BLOCKED,
                "Google ücretsiz çevirisi yanıt vermedi; WebView yedeği kullanılamıyor. " +
                    httpSummary(failures),
            )
        return try {
            val result = fallback.translate(WebViewSite.GOOGLE, text, source, target)
            if (result.isBlank()) {
                throw TranslationException(
                    TranslationErrorKind.TRANSIENT,
                    "Google boş yanıt döndürdü.",
                )
            }
            result
        } catch (error: TranslationException) {
            throw TranslationException(
                error.kind,
                "${httpSummary(failures)} WebView: ${error.message}",
                error,
            )
        }
    }

    private suspend fun tryVariant(
        variant: String,
        encoded: String,
        source: String,
        target: String,
        failures: MutableMap<String, MutableSet<String>>,
    ): String? {
        val codes = failures.getOrPut(variant) { linkedSetOf() }
        for (host in HOSTS) {
            val url = "$host/translate_a/single" +
                "?client=$variant&sl=$source&tl=$target&dt=t&q=$encoded"
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", BROWSER_USER_AGENT)
                    .header("Accept", "*/*")
                    .header("Accept-Language", "tr-TR,tr;q=0.9,en;q=0.8")
                    .header("Referer", "https://translate.google.com/")
                    .build()
                val text = parseGoogleResponse(http.executeText(request))
                if (text.isNotBlank()) return text
                codes += "boş"
            } catch (error: TranslationHttpException) {
                codes += error.code.toString()
            } catch (error: Exception) {
                codes += error.javaClass.simpleName
            }
        }
        return null
    }

    private fun httpSummary(failures: Map<String, MutableSet<String>>): String =
        if (failures.isEmpty()) {
            "Google HTTP: yanıt yok."
        } else {
            val parts = failures.map { (variant, codes) ->
                "$variant=${codes.joinToString("/")}"
            }
            "Google HTTP: ${parts.joinToString(", ")}."
        }

    private fun parseGoogleResponse(raw: String): String {
        val root = Json.parseToJsonElement(requireBody(raw, "Google")).jsonArray
        val segments = root.firstOrNull()?.jsonArray ?: return ""
        return segments.mapNotNull { segment ->
            segment.jsonArray.getOrNull(0)?.jsonPrimitive?.content
        }.joinToString("").trim()
    }

    private companion object {
        val HOSTS = listOf(
            "https://translate.googleapis.com",
            "https://translate.google.com",
        )
        const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"
    }
}
