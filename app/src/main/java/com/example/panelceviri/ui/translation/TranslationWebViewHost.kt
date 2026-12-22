package com.example.panelceviri.ui.translation

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.panelceviri.BuildConfig
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class TranslationWebHostViewModel @Inject constructor(
    val controller: com.example.panelceviri.ml.translation.TranslationWebViewController,
) : ViewModel()

/**
 * Uygulama kökünde yaşayan gizli WebView.
 *
 * Normalde 360x640 dp, alpha 0.001 ve arka planda durur. Google/DeepL
 * doğrulama istediğinde aynı WebView görünür tam ekran katmana alınır;
 * kullanıcı işlemi tamamlayınca bekleyen çeviri aynı WebView üzerinde
 * baştan denenir.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun TranslationWebViewHost(
    viewModel: TranslationWebHostViewModel = hiltViewModel(),
) {
    val state by viewModel.controller.state.collectAsStateWithLifecycle()
    val controller = viewModel.controller
    val verifying = state.verificationRequired

    // pauseTimers() süreç genelini etkilediğinden yalnızca tam arka planda (ON_STOP)
    // çağrılır; ön plana dönüşte (ON_START) sürdürülür.
    val lifecycleOwner = LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner, controller) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> controller.onAppBackgrounded()
                Lifecycle.Event.ON_START -> controller.onAppForegrounded()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    BackHandler(enabled = verifying) {
        controller.cancelVerification()
    }

    Box(
        modifier = if (verifying) {
            Modifier
                .fillMaxSize()
                .zIndex(10f)
        } else {
            Modifier
                .size(width = 360.dp, height = 640.dp)
                .alpha(0.001f)
                .zIndex(-1f)
        },
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                if (BuildConfig.DEBUG) {
                    WebView.setWebContentsDebuggingEnabled(true)
                }
                CookieManager.getInstance().setAcceptCookie(true)
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.loadsImagesAutomatically = true
                    settings.javaScriptCanOpenWindowsAutomatically = true
                    // Consent/onay bağlantıları yeni pencere açmasın; aynı görünür
                    // WebView içinde açılsın ki kullanıcı tamamlayabilsin.
                    settings.setSupportMultipleWindows(false)
                    isFocusable = false
                    isFocusableInTouchMode = false
                    isEnabled = false
                    importantForAccessibility = WebView.IMPORTANT_FOR_ACCESSIBILITY_NO
                    webChromeClient = WebChromeClient()
                    webViewClient = object : WebViewClient() {
                        override fun onReceivedError(
                            view: WebView,
                            request: WebResourceRequest,
                            error: WebResourceError,
                        ) {
                            if (request.isForMainFrame) {
                                controller.onPageError(error.description.toString())
                            }
                        }

                        override fun onReceivedHttpError(
                            view: WebView,
                            request: WebResourceRequest,
                            errorResponse: WebResourceResponse,
                        ) {
                            if (request.isForMainFrame) {
                                controller.onHttpError(errorResponse.statusCode)
                            }
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            controller.onPageFinished(url)
                        }
                    }
                    controller.attach(this)
                }
            },
            update = { view ->
                view.isFocusable = verifying
                view.isFocusableInTouchMode = verifying
                view.isEnabled = verifying
                if (verifying) {
                    view.requestFocus()
                    CookieManager.getInstance().acceptThirdPartyCookies(view)
                }
            },
            onRelease = { view -> controller.detach(view) },
        )

        if (verifying) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .zIndex(1f),
                tonalElevation = 6.dp,
                shadowElevation = 8.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = if (state.manualInspection) {
                            "WebView doğrulama"
                        } else {
                            "Çeviri doğrulaması gerekli"
                        },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = state.message
                            ?: "Açılan pencerede işlemi tamamlayıp tekrar deneyin.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(onClick = controller::cancelVerification) {
                            Text("İptal")
                        }
                        Button(onClick = controller::completeVerification) {
                            Text(
                                if (state.manualInspection) {
                                    "Kapat"
                                } else {
                                    "Doğrulamayı tamamladım"
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
