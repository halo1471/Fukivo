package com.example.panelceviri.ui.translation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.annotation.SuppressLint
import android.view.View
import android.webkit.WebView
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class TranslationWebHostViewModel @Inject constructor(
    val controller: com.example.panelceviri.ml.translation.TranslationWebViewController,
) : ViewModel()

/**
 * Uygulama kokunde yasayan gizli WebView.
 *
 * 360x640 dp, alpha 0.001, zIndex -1 ve odaklanamaz. Google/DeepL ucretsiz
 * cevirileri bu WebView uzerinden calisir. Dogrulama gerektiginde gorunur
 * diyalog acilir.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun TranslationWebViewHost(
    viewModel: TranslationWebHostViewModel = hiltViewModel(),
) {
    val state by viewModel.controller.state.collectAsStateWithLifecycle()
    val controller = viewModel.controller

    Box(
        modifier = Modifier
            .size(width = 360.dp, height = 640.dp)
            .alpha(0.001f)
            .zIndex(-1f),
    ) {
        AndroidView(
            factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.loadsImagesAutomatically = true
                    isFocusable = false
                    isFocusableInTouchMode = false
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    controller.attach(this)
                }
            },
            onRelease = { view -> controller.detach(view) },
        )
    }

    if (state.verificationRequired) {
        AlertDialog(
            onDismissRequest = controller::dismissVerification,
            title = { Text("Ceviri dogrulamasi gerekli") },
            text = {
                Text(
                    state.message ?: "Ceviri penceresi dogrulama bekliyor. Uygulamayi on planda tutup tekrar deneyin.",
                )
            },
            confirmButton = {
                TextButton(onClick = controller::dismissVerification) { Text("Tamam") }
            },
        )
    }
}
