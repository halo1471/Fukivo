package com.example.panelceviri.ml.translation

import android.annotation.SuppressLint
import android.webkit.WebView
import com.example.panelceviri.domain.translation.DeepLFreeRules
import com.example.panelceviri.domain.translation.GoogleTranslateDom
import com.example.panelceviri.domain.translation.TranslationErrorKind
import com.example.panelceviri.domain.translation.TranslationException
import com.example.panelceviri.domain.translation.TranslationWebViewRetry
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Gizli WebView'in durumu; doğrulama gerektiğinde UI görünür katman açar. */
data class TranslationWebViewState(
    val verificationRequired: Boolean = false,
    val message: String? = null,
)

/**
 * Google/DeepL ücretsiz çevirileri için gizli WebView denetleyicisi.
 *
 * WebView, uygulama kökündeki [com.example.panelceviri.ui.translation.TranslationWebViewHost]
 * tarafından oluşturulup buraya bağlanır. Normalde 360x640 dp, alpha 0.001 ve
 * arka planda durur; doğrulama gerektiğinde aynı WebView görünür tam ekran
 * katmana alınır.
 */
@Singleton
class TranslationWebViewController @Inject constructor() {

    private var webView: WebView? = null
    private val mutex = Mutex()
    private var pendingVerification: CompletableDeferred<Boolean>? = null
    private var lastPageError: String? = null
    private var lastHttpError: String? = null

    private val _state = MutableStateFlow(TranslationWebViewState())
    val state: StateFlow<TranslationWebViewState> = _state.asStateFlow()

    fun attach(view: WebView) {
        webView = view
    }

    fun detach(view: WebView) {
        if (webView === view) {
            pendingVerification?.complete(false)
            pendingVerification = null
            webView = null
        }
    }

    /** Doğrulama tamamlandı: bekleyen çeviri aynı WebView üzerinde baştan denenir. */
    fun completeVerification() {
        pendingVerification?.complete(true)
    }

    /** Doğrulama iptal edildi (buton veya sistem geri tuşu). */
    fun cancelVerification() {
        pendingVerification?.complete(false)
        _state.update { TranslationWebViewState() }
    }

    /** Geriye dönük uyumluluk için; iptal ile aynı davranır. */
    fun dismissVerification() = cancelVerification()

    fun onPageError(description: String) {
        lastPageError = description
    }

    fun onHttpError(code: Int) {
        lastHttpError = "HTTP $code"
    }

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun translate(
        site: WebViewSite,
        text: String,
        sourceLanguage: String,
        targetLanguage: String,
    ): String = withContext(Dispatchers.Main) {
        mutex.withLock {
            try {
                val view = webView ?: throw TranslationException(
                    TranslationErrorKind.BLOCKED,
                    "Çeviri WebView'i hazır değil. Uygulamayı yeniden başlatın.",
                )
                configure(view)
                _state.value = TranslationWebViewState()
                lastPageError = null
                lastHttpError = null

                var attempt = 0
                while (true) {
                    val outcome = when (site) {
                        WebViewSite.GOOGLE ->
                            attemptGoogle(view, text, sourceLanguage, targetLanguage)
                        WebViewSite.DEEPL ->
                            attemptDeepL(view, text, sourceLanguage, targetLanguage)
                    }
                    when (outcome) {
                        is AttemptOutcome.Success -> return@withLock outcome.text
                        is AttemptOutcome.Failure -> {
                            if (TranslationWebViewRetry.shouldOfferVerification(
                                    attempt,
                                    outcome.needsVerification,
                                )
                            ) {
                                _state.value = TranslationWebViewState(
                                    verificationRequired = true,
                                    message = outcome.detail,
                                )
                                val decision = CompletableDeferred<Boolean>()
                                pendingVerification = decision
                                val approved = withTimeoutOrNull(VERIFICATION_TIMEOUT_MS) {
                                    decision.await()
                                } ?: false
                                pendingVerification = null
                                _state.value = TranslationWebViewState()
                                val next = TranslationWebViewRetry.nextAttempt(attempt, approved)
                                if (next != null) {
                                    attempt = next
                                    continue
                                }
                                throw TranslationException(
                                    TranslationErrorKind.BLOCKED,
                                    "Çeviri doğrulaması iptal edildi.",
                                )
                            }
                            throw TranslationException(outcome.kind, outcome.detail)
                        }
                    }
                }
            } finally {
                pendingVerification = null
                _state.value = TranslationWebViewState()
            }
        }
        @Suppress("UNREACHABLE_CODE")
        ""
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configure(view: WebView) {
        view.settings.javaScriptEnabled = true
        view.settings.domStorageEnabled = true
        view.settings.loadsImagesAutomatically = true
        view.settings.javaScriptCanOpenWindowsAutomatically = true
        view.settings.userAgentString = DESKTOP_USER_AGENT
    }

    private suspend fun attemptGoogle(
        view: WebView,
        text: String,
        sourceLanguage: String,
        targetLanguage: String,
    ): AttemptOutcome {
        val source = if (sourceLanguage == "auto") "auto" else sourceLanguage
        val url = "https://translate.google.com/?hl=tr&sl=$source&tl=$targetLanguage&op=translate"
        view.loadUrl(url)

        val ready = pollForJson(view, GoogleTranslateDom.readyScript(), READY_TIMEOUT_MS)
        if (ready.status == "error") {
            return AttemptOutcome.Failure(
                TranslationErrorKind.BLOCKED,
                "Google WebView: ${ready.detail ?: "sayfa engeli"}.",
                needsVerification = true,
            )
        }
        if (ready.status != "ready") {
            return pageFailure("Google WebView", "kaynak metin alanı bulunamadı")
        }

        // Bayat çıktı koruması: yeni metni yazmadan önce eski girdi/çıktıyı temizle.
        eval(view, GoogleTranslateDom.clearScript())
        delay(CLEAR_SETTLE_MS)
        val stale = pollForJson(view, GoogleTranslateDom.outputScript(), 1_200L).text

        val setResult = evalJson(view, GoogleTranslateDom.setTextScript(text))
        if (setResult.status == "error") {
            return pageFailure("Google WebView", "metin yazılamadı (${setResult.detail})")
        }

        val output = pollForJson(
            view,
            GoogleTranslateDom.outputScript(),
            OUTPUT_TIMEOUT_MS,
            ignoreText = stale,
        )
        return when {
            output.status == "ready" && output.text.isNotBlank() && output.text != stale ->
                AttemptOutcome.Success(output.text.trim())

            output.status == "error" ->
                AttemptOutcome.Failure(
                    TranslationErrorKind.BLOCKED,
                    "Google WebView: ${googleFailureDetail(output.detail)}.",
                    needsVerification = true,
                )

            else -> pageFailure("Google WebView", "çeviri çıktısı ${OUTPUT_TIMEOUT_MS / 1000} sn içinde gelmedi")
        }
    }

    private suspend fun attemptDeepL(
        view: WebView,
        text: String,
        sourceLanguage: String,
        targetLanguage: String,
    ): AttemptOutcome {
        val source = if (sourceLanguage == "auto") {
            DeepLFreeRules.inferSourceLanguage(text)
        } else {
            sourceLanguage
        }
        val fragment = DeepLFreeRules.translatorFragment(source, targetLanguage)
        val url = "https://www.deepl.com/tr/translator#$fragment"
        view.loadUrl(url)

        val ready = pollForJson(view, DEEPL_READY_JS, READY_TIMEOUT_MS)
        if (ready.status == "error") {
            return AttemptOutcome.Failure(
                TranslationErrorKind.BLOCKED,
                "DeepL WebView: ${ready.detail ?: "sayfa engeli"}.",
                needsVerification = true,
            )
        }
        if (ready.status != "ready") {
            return pageFailure("DeepL WebView", "kaynak metin alanı bulunamadı")
        }

        if (!ensureDeepLTargetLanguage(view, targetLanguage)) {
            // Dil menüsü işe yaramadıysa doğru hash ile bir kez daha yükle.
            view.loadUrl(url)
            val reloaded = pollForJson(view, DEEPL_READY_JS, READY_TIMEOUT_MS)
            if (reloaded.status != "ready") {
                return pageFailure("DeepL WebView", "hedef dil $targetLanguage seçilemedi")
            }
            if (!ensureDeepLTargetLanguage(view, targetLanguage)) {
                return pageFailure(
                    "DeepL WebView",
                    "hedef dil $targetLanguage seçilemedi (dl-selected-lang uyuşmuyor)",
                )
            }
        }

        // Bayat çıktı koruması: eski kaynak/hedef metni temizle.
        eval(view, DEEPL_CLEAR_JS)
        delay(CLEAR_SETTLE_MS)
        val stale = pollForJson(view, DeepLFreeRules.outputScript(), 1_200L).text

        val setResult = evalJson(view, deeplSetTextScript(text))
        if (setResult.status == "error") {
            return pageFailure("DeepL WebView", "metin yazılamadı (${setResult.detail})")
        }

        val output = pollForJson(
            view,
            DeepLFreeRules.outputScript(),
            OUTPUT_TIMEOUT_MS,
            ignoreText = stale,
        )
        if (output.status == "error") {
            return AttemptOutcome.Failure(
                TranslationErrorKind.BLOCKED,
                "DeepL WebView: ${output.detail ?: "engel"}.",
                needsVerification = true,
            )
        }
        if (output.status != "ready" || output.text.isBlank() || output.text == stale) {
            return pageFailure("DeepL WebView", "çeviri çıktısı ${OUTPUT_TIMEOUT_MS / 1000} sn içinde gelmedi")
        }
        if (!DeepLFreeRules.isAcceptable(output.text, targetLanguage)) {
            return AttemptOutcome.Failure(
                TranslationErrorKind.BLOCKED,
                "DeepL WebView: engel metni veya hedef dil ($targetLanguage) dışı yanıt.",
                needsVerification = true,
            )
        }
        return AttemptOutcome.Success(output.text.trim())
    }

    private suspend fun ensureDeepLTargetLanguage(view: WebView, target: String): Boolean {
        val current = evalJson(view, DeepLFreeRules.targetLanguageScript(target))
        if (current.status == "ok") return true

        eval(view, DeepLFreeRules.openTargetLanguagePickerScript())
        delay(600L)
        eval(view, DeepLFreeRules.selectTargetLanguageScript(target))
        val after = pollForJson(view, DeepLFreeRules.targetLanguageScript(target), 4_000L)
        return after.status == "ok"
    }

    private fun pageFailure(engine: String, detail: String): AttemptOutcome.Failure {
        val extra = listOfNotNull(
            lastHttpError?.let { "son HTTP $it" },
            lastPageError?.let { "yükleme hatası: $it" },
        ).joinToString(", ")
        val suffix = if (extra.isBlank()) "" else " ($extra)"
        return AttemptOutcome.Failure(
            TranslationErrorKind.TRANSIENT,
            "$engine: $detail$suffix.",
            // Zaman aşımı/eksik seçici doğrulama değildir; kullanıcıya yanlış
            // "doğrulama gerekli" ekranı gösterilmez. Gerçek challenge yalnızca
            // ready/output script'lerindeki engel tespitiyle açılır.
            needsVerification = false,
        )
    }

    private fun googleFailureDetail(detail: String?): String = when (detail) {
        "unusual traffic" -> "Google olağan dışı trafik engeli"
        "captcha" -> "CAPTCHA doğrulaması"
        "consent" -> "çerez/onay ekranı"
        "translate-error" -> "Google çeviri hatası (Tekrar dene)"
        else -> detail ?: "bilinmeyen engel"
    }

    private suspend fun pollForJson(
        view: WebView,
        js: String,
        timeoutMillis: Long,
        ignoreText: String? = null,
    ): DomPoll {
        val deadline = System.currentTimeMillis() + timeoutMillis
        var last = DomPoll("pending", "", "")
        while (System.currentTimeMillis() < deadline) {
            last = evalJson(view, js)
            val changed = ignoreText.isNullOrBlank() || last.text != ignoreText
            if (last.status == "error") return last
            if (last.status == "ready" && last.text.isNotBlank() && changed) return last
            delay(POLL_INTERVAL_MS)
        }
        return last
    }

    private suspend fun evalJson(view: WebView, js: String): DomPoll {
        val raw = eval(view, js)
        if (raw.isBlank()) return DomPoll("pending", "", "")
        val json = unquote(raw)
        val obj = runCatching { Json.parseToJsonElement(json).jsonObject }.getOrNull()
            ?: return DomPoll("pending", "", "")
        return DomPoll(
            status = obj.string("status") ?: "pending",
            text = obj.string("text").orEmpty(),
            detail = obj.string("detail").orEmpty(),
        )
    }

    private suspend fun eval(view: WebView, js: String): String =
        suspendCancellableCoroutine { continuation ->
            view.evaluateJavascript(js) { value -> continuation.resume(value.orEmpty()) }
        }

    private fun unquote(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        return runCatching {
            Json.parseToJsonElement(trimmed).jsonPrimitive.content
        }.getOrDefault(trimmed)
    }

    private fun JsonObject.string(key: String): String? =
        this[key]?.jsonPrimitive?.contentOrNull

    private sealed interface AttemptOutcome {
        data class Success(val text: String) : AttemptOutcome

        data class Failure(
            val kind: TranslationErrorKind,
            val detail: String,
            val needsVerification: Boolean,
        ) : AttemptOutcome
    }

    private data class DomPoll(
        val status: String,
        val text: String,
        val detail: String,
    )

    private companion object {
        const val OUTPUT_TIMEOUT_MS = 25_000L
        const val READY_TIMEOUT_MS = 12_000L
        const val VERIFICATION_TIMEOUT_MS = 180_000L
        const val POLL_INTERVAL_MS = 500L
        const val CLEAR_SETTLE_MS = 650L
        const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"

        val DEEPL_READY_JS = """
            (function(){
                var el = document.querySelector(
                    '[data-testid="translator-source-input"] [contenteditable="true"]'
                );
                if (el) return {status:'ready'};
                var lower = document.body ? (document.body.innerText || '').toLowerCase() : '';
                if (lower.indexOf('unusual traffic') >= 0 ||
                    lower.indexOf('verify you are human') >= 0 ||
                    lower.indexOf('captcha') >= 0 ||
                    lower.indexOf('too many requests') >= 0) {
                    return {status:'error', detail:'challenge'};
                }
                return {status:'pending'};
            })();
        """.trimIndent()

        val DEEPL_CLEAR_JS = """
            (function(){
                var nodes = [
                    document.querySelector('[data-testid="translator-source-input"] [contenteditable="true"]'),
                    document.querySelector('[data-testid="translator-target-input"] [contenteditable="true"]')
                ];
                for (var i = 0; i < nodes.length; i++) {
                    var el = nodes[i];
                    if (!el) continue;
                    try { el.focus(); } catch (e) {}
                    try { document.execCommand('selectAll', false, null); } catch (e) {}
                    try { document.execCommand('delete', false, null); } catch (e) {}
                    el.textContent = '';
                    el.dispatchEvent(new Event('input', {bubbles:true}));
                    el.dispatchEvent(new Event('change', {bubbles:true}));
                }
                return {status:'ok'};
            })();
        """.trimIndent()

        fun deeplSetTextScript(text: String): String {
            val quoted = JsonPrimitive(text).toString()
            return """
                (function(){
                    var value = $quoted;
                    var el = document.querySelector(
                        '[data-testid="translator-source-input"] [contenteditable="true"]'
                    );
                    if (!el) return {status:'error', detail:'input-missing'};
                    try { el.focus(); } catch (e) {}
                    try { document.execCommand('selectAll', false, null); } catch (e) {}
                    try { document.execCommand('delete', false, null); } catch (e) {}
                    var inserted = false;
                    try { inserted = document.execCommand('insertText', false, value); } catch (e) {}
                    if (!inserted) { el.textContent = value; }
                    el.dispatchEvent(new Event('input', {bubbles:true}));
                    el.dispatchEvent(new Event('change', {bubbles:true}));
                    return {status:'ok'};
                })();
            """.trimIndent()
        }
    }
}
