package com.example.panelceviri.ml.translation

import android.util.Log
import com.example.panelceviri.domain.translation.EngineProfile
import com.example.panelceviri.domain.translation.GoogleFreeFallback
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
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlinx.coroutines.CancellationException
import okhttp3.RequestBody.Companion.toRequestBody

/** WebView ile ceviri yapan yedek motorlar (Google/DeepL). */
enum class WebViewSite { GOOGLE, DEEPL }

interface WebViewTranslationEngine {
    suspend fun translate(
        site: WebViewSite,
        text: String,
        sourceLanguage: String,
        targetLanguage: String,
    ): String
}

/**
 * DeepL ucretsiz cevirisi.
 *
 * 1. DeepLX URL'si doluysa once o denenir.
 * 2. DeepLX bos ise dogrudan gizli WebView'a gidilir (kapali jsonrpc ile vakit kaybedilmez).
 * 3. DeepL engel metni ve hedef dile uymayan (Almanca) yanit asla kabul edilmez.
 */
class DeepLFreeTranslator(
    private val profile: EngineProfile,
    private val http: OkHttpClient,
    private val webViewFallback: WebViewTranslationEngine? = null,
) : Translator {

    override val engineLabel: String = profile.name
    override val supportsVision: Boolean = false

    override suspend fun translate(request: TranslationRequest): TranslationResult {
        val bubbles = request.bubbles.filter { request.includeSfx || !it.isSfx }
        if (bubbles.isEmpty()) return TranslationResult(emptyList(), engineLabel)

        // Tek baloncuk hatası tüm sayfayı düşürmez: başarısız baloncuk
        // loglanıp atlanır; yalnız hepsi başarısızsa hata fırlatılır.
        val results = mutableListOf<TranslationBubbleResult>()
        var firstError: Throwable? = null
        for (bubble in bubbles) {
            try {
            val target = request.targetLanguage
            val translated = if (profile.deepLxUrl.isNotBlank()) {
                translateViaDeepLx(bubble.text, request.sourceLanguage, target)
                    ?.takeIf {
                        com.example.panelceviri.domain.translation.DeepLFreeRules
                            .isAcceptable(it, target)
                    }
            } else {
                null
            }

            val text = translated ?: translateViaWebView(
                bubble.text,
                request.sourceLanguage,
                target,
            )
            if (text.isBlank()) {
                throw TranslationException(
                    TranslationErrorKind.TRANSIENT,
                    "DeepL boş yanıt döndürdü.",
                )
            }
            results += TranslationBubbleResult(id = bubble.id, text = text)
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
                    firstError?.message ?: "DeepL bos yanit dondurdu.",
                )
        }
        return TranslationResult(results, engineLabel)
    }

    private suspend fun translateViaDeepLx(
        text: String,
        source: String,
        target: String,
    ): String? {
        val body = kotlinx.serialization.json.buildJsonObject {
            put("text", text)
            put("source_lang", source.uppercase().let { if (it == "AUTO") "auto" else it })
            put("target_lang", target.uppercase())
        }.toString()
        return runCatching {
            val request = Request.Builder()
                .url(profile.deepLxUrl.trimEnd('/'))
                .post(body.toRequestBody(JSON_MEDIA))
                .build()
            val raw = http.executeText(request)
            val root = Json.parseToJsonElement(raw).jsonObject
            val data = root["data"]?.jsonPrimitive?.content
            if (data.isNullOrBlank()) {
                root["translations"]?.jsonArray?.firstOrNull()
                    ?.jsonObject?.get("text")?.jsonPrimitive?.content
            } else {
                data
            }
        }.getOrNull()
    }

    private suspend fun translateViaWebView(
        text: String,
        source: String,
        target: String,
    ): String {
        val fallback = webViewFallback
            ?: throw TranslationException(
                TranslationErrorKind.BLOCKED,
                "DeepL için WebView kullanılamıyor. DeepLX adresi girin veya Ayarlar'dan izin verin.",
            )
        // Kaynak dili istek seviyesinde bırak ("auto" → "auto"); baloncuk başına
        // dil tahmini sıcak oturum anahtarını değiştirip gereksiz reload yapmasın.
        return fallback.translate(WebViewSite.DEEPL, text, source, target)
    }

    private companion object {
        const val TAG = "DeepLFreeTranslator"
        val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    }
}
