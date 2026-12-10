package com.example.panelceviri.ml.translation

import android.annotation.SuppressLint
import android.webkit.WebView
import com.example.panelceviri.domain.translation.DeepLFreeRules
import com.example.panelceviri.domain.translation.TranslationErrorKind
import com.example.panelceviri.domain.translation.TranslationException
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonPrimitive

/** Gizli WebView'in durumu; dogrulama gerektiginde UI diyalog acar. */
data class TranslationWebViewState(
    val verificationRequired: Boolean = false,
    val message: String? = null,
)

/**
 * Google/DeepL ucretsiz cevirileri icin gizli WebView denetleyicisi.
 *
 * WebView, uygulama kokundeki [com.example.panelceviri.ui.translation.TranslationWebViewHost]
 * tarafindan olusturulup buraya baglanir. 360x640 dp, alpha 0.001, zIndex -1
 * ve odaklanamaz olarak yerlestirilir.
 */
@Singleton
class TranslationWebViewController @Inject constructor() {

    private var webView: WebView? = null

    private val _state = MutableStateFlow(TranslationWebViewState())
    val state: StateFlow<TranslationWebViewState> = _state.asStateFlow()

    fun attach(view: WebView) {
        webView = view
    }

    fun detach(view: WebView) {
        if (webView === view) webView = null
    }

    fun dismissVerification() {
        _state.update { it.copy(verificationRequired = false) }
    }

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun translate(
        site: WebViewSite,
        text: String,
        sourceLanguage: String,
        targetLanguage: String,
    ): String = withContext(Dispatchers.Main) {
        val view = webView ?: throw TranslationException(
            TranslationErrorKind.BLOCKED,
            "Ceviri WebView'i hazir degil. Uygulamayi yeniden baslatin.",
        )
        _state.value = TranslationWebViewState()
        view.settings.javaScriptEnabled = true
        view.settings.domStorageEnabled = true
        view.settings.userAgentString = DESKTOP_USER_AGENT

        val encoded = URLEncoder.encode(text, "UTF-8")
        val url = when (site) {
            WebViewSite.GOOGLE ->
                "https://translate.google.com/?sl=$sourceLanguage&tl=$targetLanguage&text=$encoded&op=translate"
            WebViewSite.DEEPL ->
                "https://www.deepl.com/tr/translator#$sourceLanguage/$targetLanguage/$encoded"
        }
        runCatching { view.loadUrl(url) }

        val output = when (site) {
            WebViewSite.GOOGLE -> pollForText(view, GOOGLE_OUTPUT_JS, timeoutMillis = TIMEOUT_MS)
            WebViewSite.DEEPL -> {
                pollForText(view, DeepLFreeRules.readinessScript(), timeoutMillis = 8_000)
                eval(view, DeepLFreeRules.targetLanguageScript(targetLanguage))
                pollForText(view, DEEPL_OUTPUT_JS, timeoutMillis = TIMEOUT_MS)
            }
        }

        if (output.isBlank()) {
            _state.update {
                it.copy(
                    verificationRequired = true,
                    message = "Ceviri penceresi dogrulama bekliyor. Acilan ekranda islemi tamamlayin.",
                )
            }
            throw TranslationException(
                TranslationErrorKind.TRANSIENT,
                "WebView cevirisi zaman asimina ugradi. Dogrulama gerekli olabilir.",
            )
        }

        if (site == WebViewSite.DEEPL && !DeepLFreeRules.isAcceptable(output, targetLanguage)) {
            _state.update {
                it.copy(
                    verificationRequired = true,
                    message = "DeepL beklenen ceviriyi vermedi (engel veya hedef dil hatasi).",
                )
            }
            throw TranslationException(
                TranslationErrorKind.BLOCKED,
                "DeepL engel metni veya yanlis dil dondurdu.",
            )
        }

        output.trim()
    }

    private suspend fun pollForText(view: WebView, js: String, timeoutMillis: Long): String {
        val deadline = System.currentTimeMillis() + timeoutMillis
        var last = ""
        while (System.currentTimeMillis() < deadline) {
            last = unquote(eval(view, js))
            if (last.isNotBlank() && last != "undefined" && last != "null") return last
            delay(POLL_INTERVAL_MS)
        }
        return ""
    }

    private suspend fun eval(view: WebView, js: String): String =
        suspendCancellableCoroutine { continuation ->
            view.evaluateJavascript(js) { value -> continuation.resume(value.orEmpty()) }
        }

    private fun unquote(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        return runCatching {
            val element = Json.parseToJsonElement(trimmed)
            element.jsonPrimitive.content
        }.getOrDefault(trimmed)
    }

    private companion object {
        const val TIMEOUT_MS = 25_000L
        const val POLL_INTERVAL_MS = 600L
        const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"
        const val GOOGLE_OUTPUT_JS =
            "(function(){var el=document.querySelector('[data-testid=\"output\"], #result_box, " +
                ".result-shield-container'); return el ? (el.innerText || el.textContent || '') : '';})();"
        const val DEEPL_OUTPUT_JS =
            "(function(){var el=document.querySelector('[data-testid=\"translator-target\"], " +
                "textarea[data-testid*=\"target\"]'); if(!el) return ''; " +
                "return el.value || el.innerText || '';})();"
    }
}
