package com.example.panelceviri.ml.translation

import android.util.Log
import com.example.panelceviri.domain.translation.EngineProfile
import com.example.panelceviri.domain.translation.GoogleFreeFallback
import com.example.panelceviri.domain.translation.GoogleHttpCooldown
import com.example.panelceviri.domain.translation.TranslationBubbleResult
import com.example.panelceviri.domain.translation.TranslationErrorKind
import com.example.panelceviri.domain.translation.TranslationException
import com.example.panelceviri.domain.translation.TranslationRequest
import com.example.panelceviri.domain.translation.TranslationResult
import com.example.panelceviri.domain.translation.Translator
import java.net.URLEncoder
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Google ücretsiz çevirisi.
 *
 * Sırayla `at` -> `gtx` -> `dict-chrome-ex` -> `tw-ob` -> `webapp` denenir; her
 * varyant iki Google ana bilgisayarında denenir. Biri başarılı olursa diğerlerine
 * geçilmez. Tüm uçlar 429/403 dönerse [GoogleHttpCooldown] devreye girer ve
 * doğrudan WebView yedeği kullanılır.
 */
class GoogleFreeTranslator(
    private val profile: EngineProfile,
    private val http: OkHttpClient,
    private val webViewFallback: WebViewTranslationEngine? = null,
    /** Testlerde sahte HTTP için; üretimde [OkHttpClient] kullanılır. */
    private val executeHttp: suspend (Request) -> String = { http.executeText(it) },
) : Translator {

    override val engineLabel: String = profile.name
    override val supportsVision: Boolean = false

    override suspend fun translate(request: TranslationRequest): TranslationResult {
        val bubbles = request.bubbles.filter { request.includeSfx || !it.isSfx }
        if (bubbles.isEmpty()) return TranslationResult(emptyList(), engineLabel)

        // Bir istekte ilk baloncuk HTTP'yi tükettiyse kalanlar boşuna beklemez.
        // Tek baloncuk hatası tüm sayfayı düşürmez; yalnız hepsi başarısızsa fırlatılır.
        var skipHttp = GoogleHttpCooldown.isActive()
        val results = mutableListOf<TranslationBubbleResult>()
        var firstError: Throwable? = null
        for (bubble in bubbles) {
            try {
                val outcome = translateOne(
                    text = bubble.text,
                    source = request.sourceLanguage,
                    target = request.targetLanguage,
                    allowHttp = !skipHttp,
                )
                if (outcome.rateLimited) skipHttp = true
                results += TranslationBubbleResult(id = bubble.id, text = outcome.text)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (throwable: Throwable) {
                if (firstError == null) firstError = throwable
                Log.w(TAG, "Baloncuk çevrilemedi, atlanıyor: ${bubble.id}", throwable)
            }
        }
        if (results.isEmpty()) {
            throw (firstError as? TranslationException)
                ?: TranslationException(
                    TranslationErrorKind.TRANSIENT,
                    firstError?.message ?: "Google bos yanit dondurdu.",
                )
        }
        return TranslationResult(results, engineLabel)
    }

    private suspend fun translateOne(
        text: String,
        source: String,
        target: String,
        allowHttp: Boolean,
    ): Outcome {
        val encoded = URLEncoder.encode(text, "UTF-8")
        val failures = linkedMapOf<String, MutableSet<String>>()
        var rateLimited = false

        if (allowHttp) {
            val success = GoogleFreeFallback.runFirstSuccess { variant ->
                tryVariant(variant, encoded, source, target, failures)
            }
            success?.let {
                GoogleHttpCooldown.clear()
                return Outcome(it.value, rateLimited = false)
            }
            rateLimited = failures.isNotEmpty() && failures.values.all { codes ->
                codes.isNotEmpty() && codes.all { it == "429" || it == "403" }
            }
            if (rateLimited) GoogleHttpCooldown.recordRateLimit()
        }

        // HTTP yok veya tümü 429/403: doğrudan sıcak WebView.
        val fallback = webViewFallback
            ?: throw TranslationException(
                TranslationErrorKind.BLOCKED,
                "Google ücretsiz çevirisi yanıt vermedi; WebView yedeği kullanılamıyor. " +
                    httpSummary(failures, allowHttp),
            )
        return try {
            val result = fallback.translate(WebViewSite.GOOGLE, text, source, target)
            if (result.isBlank()) {
                throw TranslationException(
                    TranslationErrorKind.TRANSIENT,
                    "Google boş yanıt döndürdü.",
                )
            }
            Outcome(result, rateLimited)
        } catch (error: TranslationException) {
            throw TranslationException(
                error.kind,
                "${httpSummary(failures, allowHttp)} WebView: ${error.message}",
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
                val text = parseGoogleResponse(executeHttp(request))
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

    private fun httpSummary(
        failures: Map<String, MutableSet<String>>,
        httpAttempted: Boolean,
    ): String {
        if (!httpAttempted) {
            val remaining = GoogleHttpCooldown.remainingSeconds()
            return if (remaining > 0) {
                "Google HTTP: 429 soğuması (kalan ${remaining} sn)."
            } else {
                "Google HTTP: 429 soğuması."
            }
        }
        if (failures.isEmpty()) return "Google HTTP: yanıt yok."
        val parts = failures.map { (variant, codes) ->
            "$variant=${codes.joinToString("/")}"
        }
        return "Google HTTP: ${parts.joinToString(", ")}."
    }

    private fun parseGoogleResponse(raw: String): String {
        val root = Json.parseToJsonElement(requireBody(raw, "Google")).jsonArray
        val segments = root.firstOrNull()?.jsonArray ?: return ""
        return segments.mapNotNull { segment ->
            segment.jsonArray.getOrNull(0)?.jsonPrimitive?.content
        }.joinToString("").trim()
    }

    private data class Outcome(val text: String, val rateLimited: Boolean)

    private companion object {
        const val TAG = "GoogleFreeTranslator"
        val HOSTS = listOf(
            "https://translate.googleapis.com",
            "https://translate.google.com",
        )
        const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"
    }
}
