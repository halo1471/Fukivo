package com.example.panelceviri.extension.cloudflare

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Cloudflare challenge sayfasini gosterir ve `cf_clearance` cerezini bekler.
 */
class CloudflareActivity : Activity() {

    private lateinit var url: String
    private var webView: WebView? = null
    private val handler = Handler(Looper.getMainLooper())
    private var finished = false

    private val timeoutRunnable = Runnable { finishVerification(false) }

    private val cookiePoll = object : Runnable {
        override fun run() {
            if (finished) return

            val cookies = CookieManager.getInstance().getCookie(url)
            if (cookies?.contains("cf_clearance=", ignoreCase = true) == true) {
                CookieManager.getInstance().flush()
                handler.postDelayed({ finishVerification(true) }, COOKIE_SETTLE_MS)
            } else {
                handler.postDelayed(this, POLL_INTERVAL_MS)
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        url = intent.getStringExtra(EXTRA_URL).orEmpty()
        val userAgent = intent.getStringExtra(EXTRA_USER_AGENT).orEmpty()

        if (url.isBlank()) {
            finishVerification(false)
            return
        }

        CookieManager.getInstance().setAcceptCookie(true)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val info = TextView(this).apply {
            text = "Cloudflare dogrulamasi gerekiyor. Lutfen bekleyin."
            setPadding(32, 32, 32, 16)
        }

        val view = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            if (userAgent.isNotBlank()) settings.userAgentString = userAgent ?: ""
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

        val cancel = Button(this).apply {
            text = "Iptal"
            setOnClickListener { finishVerification(false) }
        }

        root.addView(info)
        root.addView(
            view,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f,
            ),
        )
        root.addView(cancel)
        setContentView(root)

        webView = view
        handler.postDelayed(timeoutRunnable, TIMEOUT_MS)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        finishVerification(false)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        webView?.apply {
            stopLoading()
            destroy()
        }
        webView = null
        if (!finished) {
            CloudflareLauncher.complete(false)
        }
        super.onDestroy()
    }

    private fun finishVerification(success: Boolean) {
        if (finished) return
        finished = true
        handler.removeCallbacksAndMessages(null)
        if (success) {
            CookieManager.getInstance().flush()
        }
        CloudflareLauncher.complete(success)
        finish()
    }

    companion object {
        const val EXTRA_URL = "cloudflare_url"
        const val EXTRA_USER_AGENT = "cloudflare_user_agent"

        private const val TIMEOUT_MS = 60_000L
        private const val POLL_INTERVAL_MS = 1_000L
        private const val PAGE_SETTLE_MS = 1_200L
        private const val COOKIE_SETTLE_MS = 700L
    }
}
