package com.example.panelceviri.extension.web

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.example.panelceviri.extension.cloudflare.CloudflareCookies

/**
 * "Tarayıcıda doğrula" ekrani.
 *
 * Sayfa gorunur bir WebView'de acilir; dogrulamayi kullanici elle yapar.
 * Uygulama cerezi yalnizca izler ve durumu yazar, degerini gostermez.
 * Bekleyen bir istek yoktur: kullanici buradan cikip testi yeniden calistirir.
 */
class HostWebViewActivity : Activity() {

    private var webView: WebView? = null
    private var status: TextView? = null
    private val handler = Handler(Looper.getMainLooper())
    private var url: String = ""
    private var previousClearance: String? = null

    private val cookiePoll = object : Runnable {
        override fun run() {
            val current = CloudflareCookies.clearance(
                CookieManager.getInstance().getCookie(url),
            )

            when {
                current == null -> {
                    setStatus("cf_clearance yok. Sayfadaki doğrulamayı tamamlayın.")
                    handler.postDelayed(this, POLL_INTERVAL_MS)
                }

                current == previousClearance -> {
                    setStatus("cf_clearance değişmedi; doğrulama henüz yenilenmedi.")
                    handler.postDelayed(this, POLL_INTERVAL_MS)
                }

                else -> {
                    CookieManager.getInstance().flush()
                    setStatus("Doğrulama alındı (cf_clearance yenilendi). Çıkıp testi yeniden çalıştırın.")
                }
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        url = intent.getStringExtra(EXTRA_URL).orEmpty()
        val userAgent = intent.getStringExtra(EXTRA_USER_AGENT).orEmpty()

        if (url.isBlank()) {
            finish()
            return
        }

        CookieManager.getInstance().setAcceptCookie(true)

        // Eski deger yalnizca karsilastirma icin; ekranda gosterilmez.
        previousClearance = CloudflareCookies.clearance(CookieManager.getInstance().getCookie(url))

        val statusView = TextView(this).apply {
            text = "Sayfada doğrulamayı tamamlayın; gerekirse " +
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
            }
            webChromeClient = WebChromeClient()
        }
        view.loadUrl(url)

        val reload = Button(this).apply {
            text = "Yeniden yükle"
            setOnClickListener {
                handler.removeCallbacks(cookiePoll)
                view.reload()
            }
        }

        val close = Button(this).apply {
            text = "Kapat"
            setOnClickListener { finish() }
        }

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(16, 8, 16, 16)
        }
        listOf(reload, close).forEach { button ->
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

        handler.postDelayed(cookiePoll, PAGE_SETTLE_MS)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        finish()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        webView?.apply {
            stopLoading()
            destroy()
        }
        webView = null
        super.onDestroy()
    }

    private fun setStatus(text: String) {
        status?.text = text
    }

    companion object {
        const val EXTRA_URL = "host_webview_url"
        const val EXTRA_USER_AGENT = "host_webview_user_agent"

        private const val POLL_INTERVAL_MS = 1_500L
        private const val PAGE_SETTLE_MS = 1_200L
    }
}
