package com.example.panelceviri.extension.cloudflare

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import eu.kanade.tachiyomi.network.CloudflareVerification

/**
 * Cloudflare challenge sayfasini gosterir ve taze `cf_clearance` cerezini bekler.
 *
 * Dogrulamayi kullanici elle yapar; uygulama Turnstile ile etkilesime girmez,
 * otomatik tiklamaz ve korumayi atlatmaya calismaz.
 */
class CloudflareActivity : Activity() {

    private lateinit var requestId: String
    private lateinit var originalUrl: String
    private var challengeUrl: String = ""
    private var previousClearance: String? = null
    private var headers: Map<String, String> = emptyMap()

    private var webView: WebView? = null
    private var status: TextView? = null
    private val handler = Handler(Looper.getMainLooper())
    private var finished = false
    private var rendererGone = false

    private val timeoutRunnable = Runnable {
        setStatus("Doğrulama süresi doldu.")
        finishVerification(CloudflareVerification.timeout())
    }

    private val cookiePoll = object : Runnable {
        override fun run() {
            if (finished) return

            val cookies = CookieManager.getInstance().getCookie(challengeUrl)
            if (CloudflareCookies.isFresh(cookies, previousClearance)) {
                CookieManager.getInstance().flush()
                setStatus("Doğrulama alındı. Sayfa yeniden denenecek...")
                handler.postDelayed(
                    { finishVerification(CloudflareVerification.completed()) },
                    COOKIE_SETTLE_MS,
                )
            } else {
                handler.postDelayed(this, POLL_INTERVAL_MS)
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        requestId = intent.getStringExtra(EXTRA_REQUEST_ID).orEmpty()
        originalUrl = intent.getStringExtra(EXTRA_URL).orEmpty()
        headers = readHeaders(intent)
        val userAgent = intent.getStringExtra(EXTRA_USER_AGENT).orEmpty()
        val method = intent.getStringExtra(EXTRA_METHOD).orEmpty().ifBlank { "GET" }

        if (originalUrl.isBlank()) {
            finishVerification(CloudflareVerification.unavailable())
            return
        }

        // WebView yalnizca GET yukleyebilir; diger isteklerde sitenin kok sayfasi
        // kullanilir. Cerez tum site icin gecerli oldugundan bu yeterlidir.
        challengeUrl = if (method.equals("GET", ignoreCase = true)) {
            originalUrl
        } else {
            siteRoot(originalUrl)
        }

        CookieManager.getInstance().setAcceptCookie(true)

        // Eski cerez degeri yalnizca karsilastirma icin okunur; gosterilmez.
        previousClearance = CloudflareCookies.clearance(
            CookieManager.getInstance().getCookie(challengeUrl),
        )

        val statusView = TextView(this).apply {
            text = "Cloudflare doğrulaması gerekiyor.\n" +
                "Aşağıdaki sayfada doğrulamayı tamamlayın; gerekirse " +
                "\"Verify you are human\" kutusuna dokunun."
            setPadding(32, 32, 32, 16)
            gravity = Gravity.CENTER_HORIZONTAL
        }

        val view = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            if (userAgent.isNotBlank()) settings.userAgentString = userAgent
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, pageUrl: String?) {
                    super.onPageFinished(view, pageUrl)
                    handler.removeCallbacks(cookiePoll)
                    handler.postDelayed(cookiePoll, PAGE_SETTLE_MS)
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?,
                ) {
                    super.onReceivedError(view, request, error)
                    if (request?.isForMainFrame == true) {
                        setStatus("Sayfa yüklenemedi: ${error?.description ?: "bilinmeyen hata"}")
                        finishVerification(CloudflareVerification.unavailable())
                    }
                }

                override fun onRenderProcessGone(
                    view: WebView?,
                    detail: RenderProcessGoneDetail?,
                ): Boolean {
                    rendererGone = true
                    setStatus("WebView işlemi kapandı.")
                    finishVerification(CloudflareVerification.unavailable())
                    return true
                }
            }
            webChromeClient = WebChromeClient()
        }

        val confirm = Button(this).apply {
            text = "Doğrulamayı tamamladım"
            setOnClickListener { confirmManually() }
        }

        val reload = Button(this).apply {
            text = "Yeniden yükle"
            setOnClickListener {
                setStatus("Sayfa yeniden yükleniyor...")
                handler.removeCallbacks(cookiePoll)
                webView?.reload()
            }
        }

        val cancel = Button(this).apply {
            text = "İptal"
            setOnClickListener { finishVerification(CloudflareVerification.cancelled()) }
        }

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(16, 8, 16, 16)
        }
        listOf(confirm, reload, cancel).forEach { button ->
            buttons.addView(
                button,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        root.addView(statusView)
        root.addView(
            view,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f,
            ),
        )
        root.addView(buttons)
        setContentView(root)

        status = statusView
        webView = view

        view.loadUrl(challengeUrl, headers)
        handler.postDelayed(timeoutRunnable, TIMEOUT_MS)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        finishVerification(CloudflareVerification.cancelled())
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        webView?.apply {
            // Renderer coktuyse yalnizca destroy cagrilabilir.
            if (!rendererGone) stopLoading()
            destroy()
        }
        webView = null
        if (!finished) {
            // Ekran baska bir sebeple kapanirsa bekleyen istek hemen bitsin.
            finishVerification(CloudflareVerification.cancelled())
        }
        super.onDestroy()
    }

    /** Kullanici dogrulamayi kendi onayladiginda cerezi hemen kontrol eder. */
    private fun confirmManually() {
        val cookies = CookieManager.getInstance().getCookie(challengeUrl)
        if (CloudflareCookies.isFresh(cookies, previousClearance)) {
            handler.removeCallbacks(cookiePoll)
            CookieManager.getInstance().flush()
            finishVerification(CloudflareVerification.completed())
        } else {
            setStatus("cf_clearance henüz alınmadı. Sayfadaki doğrulamayı tamamlayın.")
        }
    }

    private fun finishVerification(result: CloudflareVerification) {
        if (finished) return
        finished = true
        handler.removeCallbacksAndMessages(null)
        if (result.success) {
            CookieManager.getInstance().flush()
        }
        CloudflareLauncher.complete(requestId, result)
        // Manuel "Tarayıcıda doğrula" akışında sonuç, çağıran ekrana döner.
        // Interceptor akışında sonucu kimse dinlemez; zararsızdır.
        setResult(if (result.success) RESULT_OK else RESULT_CANCELED)
        finish()
    }

    private fun setStatus(text: String) {
        status?.text = text
    }

    private fun readHeaders(intent: Intent): Map<String, String> {
        val bundle = intent.getBundleExtra(EXTRA_HEADERS) ?: return emptyMap()
        return bundle.keySet()
            .mapNotNull { name -> bundle.getString(name)?.let { name to it } }
            .toMap()
    }

    private fun siteRoot(url: String): String = runCatching {
        Uri.parse(url).buildUpon()
            .path("/")
            .query(null)
            .fragment(null)
            .build()
            .toString()
    }.getOrDefault(url)

    companion object {
        const val EXTRA_REQUEST_ID = "cloudflare_request_id"
        const val EXTRA_URL = "cloudflare_url"
        const val EXTRA_METHOD = "cloudflare_method"
        const val EXTRA_USER_AGENT = "cloudflare_user_agent"
        const val EXTRA_HEADERS = "cloudflare_headers"

        private const val TIMEOUT_MS = 90_000L
        private const val POLL_INTERVAL_MS = 1_000L
        private const val PAGE_SETTLE_MS = 1_200L
        private const val COOKIE_SETTLE_MS = 700L
    }
}
