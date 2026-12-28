package com.fukivo.app.ml.translation

import android.annotation.SuppressLint
import android.webkit.WebView
import com.fukivo.app.domain.translation.DeepLFreeRules
import com.fukivo.app.domain.translation.GoogleTranslateDom
import com.fukivo.app.domain.translation.TranslationErrorKind
import com.fukivo.app.domain.translation.TranslationException
import com.fukivo.app.domain.translation.TranslationWebViewSession
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonPrimitive

/**
 * WebView timer'larının arka planda durdurulup durdurulamayacağını izler.
 * Aktif çeviri varken `pauseTimers()` çağrılmaz; iş bitince uygulama arka
 * plandaysa timer'lar durdurulur.
 */
internal class TranslationWebViewTimerGate {
    private var inForeground = true
    private var activeTranslations = 0

    /** Arka plana geçişte timer'lar durdurulmalı mı? */
    fun onBackgrounded(): Boolean {
        inForeground = false
        return activeTranslations == 0
    }

    fun onForegrounded() {
        inForeground = true
    }

    fun beginTranslation() {
        activeTranslations++
    }

    /** Çeviri bitişinde timer'lar durdurulmalı mı? */
    fun endTranslation(): Boolean {
        if (activeTranslations > 0) activeTranslations--
        return activeTranslations == 0 && !inForeground
    }

    fun canReleaseIdle(): Boolean = activeTranslations == 0
}

/** Gizli WebView'in durumu; doğrulama gerektiğinde UI görünür katman açar. */
data class TranslationWebViewState(
    val verificationRequired: Boolean = false,
    val message: String? = null,
    /** Kullanıcı yalnızca sayfayı incelemek için açtı; bekleyen çeviri yok. */
    val manualInspection: Boolean = false,
)

/**
 * Google/DeepL ücretsiz çevirileri için gizli WebView denetleyicisi.
 *
 * WebView, uygulama kökündeki [com.fukivo.app.ui.translation.TranslationWebViewHost]
 * tarafından oluşturulup buraya bağlanır. Normalde 360x640 dp, alpha 0.001 ve
 * arka planda durur; doğrulama gerektiğinde aynı WebView görünür tam ekran
 * katmana alınır.
 *
 * Aynı motor + dil çiftinde site yeniden yüklenmez; [TranslationWebViewFlow]
 * sıcak oturumda yalnızca DOM temizle/yaz/oku yapar. WebView yalnızca uzun
 * süre boşta kalınca `about:blank` ile boşaltılır.
 */
@Singleton
class TranslationWebViewController @Inject constructor() {

    private var webView: WebView? = null
    private val mutex = Mutex()
    private var pendingVerification: CompletableDeferred<Boolean>? = null
    private var pendingPageLoad: CompletableDeferred<Unit>? = null
    private var lastPageError: String? = null
    private var lastHttpError: String? = null

    private val session = TranslationWebViewSession()
    private val flow = TranslationWebViewFlow(session)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val timerGate = TranslationWebViewTimerGate()
    private var idleJob: Job? = null

    @Volatile
    private var lastDiagnostics: String? = null

    private val _state = MutableStateFlow(TranslationWebViewState())
    val state: StateFlow<TranslationWebViewState> = _state.asStateFlow()

    fun attach(view: WebView) {
        webView = view
        startIdleWatcher()
    }

    fun detach(view: WebView) {
        if (webView === view) {
            idleJob?.cancel()
            idleJob = null
            pendingVerification?.complete(false)
            pendingVerification = null
            session.onPageLost()
            webView = null
        }
    }

    /**
     * Uygulama tamamen arka plana geçtiğinde (ON_STOP) çağrılır.
     * `pauseTimers()` süreç genelini etkilediği için yalnızca aktif çeviri
     * yokken kullanılır; arka planda süren çeviri timer'ları açık tutar.
     */
    fun onAppBackgrounded() {
        val shouldPause = timerGate.onBackgrounded()
        runCatching {
            if (shouldPause) webView?.pauseTimers() else webView?.resumeTimers()
        }
    }

    /** Uygulama ön plana döndüğünde (ON_START) çağrılır. */
    fun onAppForegrounded() {
        timerGate.onForegrounded()
        runCatching { webView?.resumeTimers() }
    }

    /** Doğrulama tamamlandı: çerezler korunarak bekleyen çeviri yeniden denenir. */
    fun completeVerification() {
        val pending = pendingVerification
        session.onPageLost()
        if (pending != null) {
            pending.complete(true)
        } else {
            // Manuel inceleme: bekleyen çeviri yok, katmanı kapat.
            _state.value = TranslationWebViewState()
        }
    }

    /** Son başarısız denemeden kalan kısa DOM teşhisi (gizli metin içermez). */
    fun diagnosticsSnapshot(): String? = lastDiagnostics

    /** Yeni bir test başlamadan önce önceki teşhisi temizler. */
    fun clearDiagnostics() {
        lastDiagnostics = null
    }

    /**
     * Sıcak WebView oturumunu geçersizleştirir: sonraki çeviri sayfayı soğuk
     * yükler. Deneme Çevirisi sonrası çağrılır ki test çıktısı gerçek
     * sayfaların çevirisi sanılmasın.
     */
    fun resetSession() {
        session.onPageLost()
    }

    /** WebView'i kullanıcıya görünür açar; sayfa son yüklenen adreste kalır. */
    fun showForInspection(message: String? = null) {
        session.onPageLost()
        _state.value = TranslationWebViewState(
            verificationRequired = true,
            manualInspection = true,
            message = message ?: "Açılan sayfada çeviri akışını kontrol edin, sonra kapatın.",
        )
    }

    /** Doğrulama iptal edildi (buton veya sistem geri tuşu). */
    fun cancelVerification() {
        pendingVerification?.complete(false)
        session.onPageLost()
        _state.update { TranslationWebViewState() }
    }

    /** Geriye dönük uyumluluk için; iptal ile aynı davranır. */
    fun dismissVerification() = cancelVerification()

    fun onPageError(description: String) {
        lastPageError = description
    }

    fun onPageFinished(url: String?) {
        pendingPageLoad?.complete(Unit)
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
        timerGate.beginTranslation()
        try {
            mutex.withLock {
                val view = webView ?: throw TranslationException(
                    TranslationErrorKind.BLOCKED,
                    "Çeviri WebView'i hazır değil. Uygulamayı yeniden başlatın.",
                )
                configure(view)
                // Boşta onPause edilmiş örnek ve arka planda durdurulmuş timer'ları sürdür.
                runCatching {
                    view.resumeTimers()
                    view.onResume()
                }
                lastDiagnostics = null
                try {
                    _state.value = TranslationWebViewState()
                    lastPageError = null
                    lastHttpError = null

                    TranslationWebViewRunner.run(
                        attempt = {
                            attempt(view, site, text, sourceLanguage, targetLanguage)
                        },
                        requestVerification = { detail ->
                            _state.value = TranslationWebViewState(
                                verificationRequired = true,
                                message = detail,
                            )
                            val decision = CompletableDeferred<Boolean>()
                            pendingVerification = decision
                            val approved = withTimeoutOrNull(VERIFICATION_TIMEOUT_MS) {
                                decision.await()
                            } ?: false
                            pendingVerification = null
                            _state.value = TranslationWebViewState()
                            approved
                        },
                    )
                } catch (error: TranslationException) {
                    lastDiagnostics = runCatching { collectDiagnostics(view, site) }.getOrNull()
                    throw error
                } finally {
                    pendingVerification = null
                    _state.value = TranslationWebViewState()
                }
            }
        } finally {
            if (timerGate.endTranslation()) {
                runCatching { webView?.pauseTimers() }
            }
        }
    }

    private suspend fun attempt(
        view: WebView,
        site: WebViewSite,
        text: String,
        sourceLanguage: String,
        targetLanguage: String,
    ): WebViewAttempt {
        val ops = when (site) {
            WebViewSite.GOOGLE -> GoogleWebViewSiteOps
            WebViewSite.DEEPL -> DeepLWebViewSiteOps
        }
        val label = if (site == WebViewSite.GOOGLE) "Google WebView" else "DeepL WebView"
        val job = WebViewJob(
            text = text,
            sourceLanguage = sourceLanguage,
            targetLanguage = targetLanguage,
        )
        return when (val result = flow.translate(WebViewDriver(view), ops, job)) {
            is WebViewFlowResult.Success -> {
                if (site == WebViewSite.DEEPL &&
                    !DeepLFreeRules.isAcceptable(result.text, targetLanguage)
                ) {
                    WebViewAttempt.Failure(
                        TranslationErrorKind.BLOCKED,
                        "$label: engel metni veya hedef dil ($targetLanguage) dışı yanıt.",
                        needsVerification = true,
                    )
                } else {
                    WebViewAttempt.Success(result.text)
                }
            }

            is WebViewFlowResult.Failure -> {
                if (result.blocked) {
                    WebViewAttempt.Failure(
                        TranslationErrorKind.BLOCKED,
                        "$label: ${googleFailureDetail(result.detail)}.",
                        needsVerification = true,
                    )
                } else {
                    pageFailure(label, result.detail)
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configure(view: WebView) {
        view.settings.javaScriptEnabled = true
        view.settings.domStorageEnabled = true
        view.settings.loadsImagesAutomatically = true
        view.settings.javaScriptCanOpenWindowsAutomatically = true
        view.settings.userAgentString = DESKTOP_USER_AGENT
    }

    private fun startIdleWatcher() {
        idleJob?.cancel()
        idleJob = scope.launch {
            while (isActive) {
                delay(IDLE_CHECK_MS)
                if (timerGate.canReleaseIdle() && session.shouldRelease()) {
                    // Boşta bırakma: yalnızca örnek bazlı onPause; pauseTimers
                    // süreç genelini (Yakala/Cloudflare dahil) dondurduğu için kullanılmaz.
                    runCatching { webView?.onPause() }
                    webView?.loadUrl("about:blank")
                    session.onPageLost()
                }
            }
        }
    }

    private fun pageFailure(engine: String, detail: String): WebViewAttempt.Failure {
        val extra = listOfNotNull(
            lastHttpError?.let { "son HTTP $it" },
            lastPageError?.let { "yükleme hatası: $it" },
        ).joinToString(", ")
        val suffix = if (extra.isBlank()) "" else " ($extra)"
        return WebViewAttempt.Failure(
            TranslationErrorKind.TRANSIENT,
            "$engine: $detail$suffix.",
            // Zaman aşımı/eksik seçici doğrulama değildir; kullanıcıya yanlış
            // "doğrulama gerekli" ekranı gösterilmez. Gerçek challenge yalnızca
            // ready/output script'lerindeki engel tespitiyle açılır.
            needsVerification = false,
        )
    }

    private fun googleFailureDetail(detail: String?): String = when (detail?.trim()) {
        "unusual traffic" -> "Google olağan dışı trafik engeli"
        "captcha" -> "CAPTCHA doğrulaması"
        "consent" -> "çerez/onay ekranı"
        "translate-error" -> "Google çeviri hatası (Tekrar dene)"
        "challenge" -> "CAPTCHA/doğrulama ekranı"
        null, "" -> "bilinmeyen engel"
        else -> detail
    }

    /**
     * Hata/zaman aşımı anında kısa, gizli veri içermeyen sayfa teşhisi.
     * Yalnızca host, yol, başlık, alan varlığı, çıktı uzunluğu ve engel
     * işaretleri raporlanır; sayfa metni toplanmaz.
     */
    private suspend fun collectDiagnostics(view: WebView, site: WebViewSite): String {
        val inputSelector = when (site) {
            WebViewSite.GOOGLE -> GoogleTranslateDom.INPUT_SELECTOR
            WebViewSite.DEEPL -> DEEPL_INPUT_SELECTOR
        }
        val outputSelector = when (site) {
            WebViewSite.GOOGLE -> GoogleTranslateDom.RESULT_FALLBACK_SELECTOR
            WebViewSite.DEEPL -> DEEPL_TARGET_SELECTOR
        }
        val js = """
            (function(){
                var input = document.querySelector(${JsonPrimitive(inputSelector)});
                var out = document.querySelector(${JsonPrimitive(outputSelector)});
                var body = document.body ? (document.body.innerText || '') : '';
                var lower = body.toLowerCase();
                var flags = [];
                if (lower.indexOf('captcha') >= 0) flags.push('captcha');
                if (lower.indexOf('unusual traffic') >= 0) flags.push('unusual-traffic');
                if (lower.indexOf('before you continue') >= 0) flags.push('consent');
                if (lower.indexOf('çeviri hatası') >= 0 || lower.indexOf('tekrar dene') >= 0) {
                    flags.push('translate-error');
                }
                var outLen = out ? ((out.innerText || out.textContent || '') + '').length : 0;
                var title = (document.title || '').substring(0, 80);
                return {status:'ok', text: 'host=' + location.host + ' path=' + location.pathname +
                    ' title=' + title + ' input=' + (input ? '1' : '0') +
                    ' outputLength=' + outLen + ' flags=' + (flags.join('|') || '-')};
            })();
        """.trimIndent()
        return runCatching { parseWebViewDom(eval(view, js)).text }.getOrDefault("")
    }

    private suspend fun eval(view: WebView, js: String): String =
        suspendCancellableCoroutine { continuation ->
            view.evaluateJavascript(js) { value -> continuation.resume(value.orEmpty()) }
        }

    /** WebView'i [TranslationWebViewFlow]'a bağlayan ince sürücü. */
    private inner class WebViewDriver(private val view: WebView) : TranslationWebViewDriver {
        override suspend fun loadUrl(url: String) {
            val gate = CompletableDeferred<Unit>()
            pendingPageLoad = gate
            view.loadUrl(url)
            withTimeoutOrNull(PAGE_LOAD_TIMEOUT_MS) { gate.await() }
            if (pendingPageLoad === gate) pendingPageLoad = null
        }

        override suspend fun evaluate(script: String): String = eval(view, script)
    }

    private companion object {
        const val VERIFICATION_TIMEOUT_MS = 180_000L
        const val IDLE_CHECK_MS = 30_000L
        const val PAGE_LOAD_TIMEOUT_MS = 15_000L
        const val DEEPL_INPUT_SELECTOR =
            "[data-testid=\"translator-source-input\"] [contenteditable=\"true\"]"
        const val DEEPL_TARGET_SELECTOR =
            "[data-testid=\"translator-target-input\"] [contenteditable=\"true\"]"
        const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"
    }
}
