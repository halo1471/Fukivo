package com.example.panelceviri.ui.capture

import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Message
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.panelceviri.R
import com.example.panelceviri.domain.capture.CaptureImageType
import com.example.panelceviri.domain.capture.CaptureUrls
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject

@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
fun CaptureScreen(
    modifier: Modifier = Modifier,
    onOpenLibrary: () -> Unit = {},
    viewModel: CaptureViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val snackbarHostState = remember { SnackbarHostState() }

    var captureScript by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(context) {
        captureScript = withContext(Dispatchers.IO) {
            runCatching {
                context.assets.open("capture.js").bufferedReader().use { it.readText() }
            }.getOrNull()
        }
    }
    val bridge = remember(viewModel) { CaptureBridge(viewModel::onScanResult) }
    val blobBridge = remember { BlobBridge() }
    var blobResolver by remember { mutableStateOf<BlobResolver?>(null) }
    val webView = remember(context, bridge, blobBridge) {
        createWebView(
            context = context,
            bridge = bridge,
            blobBridge = blobBridge,
            onPageStarted = viewModel::onPageStarted,
            onPageFinished = { url ->
                viewModel.onPageFinished(url)
            },
            onProgress = viewModel::onProgressChanged,
            onTitle = viewModel::onTitleReceived,
            onNavigation = viewModel::onNavigationStateChanged,
        )
    }
    val originalUserAgent = remember(webView) { webView.settings.userAgentString }
    var menuOpen by remember { mutableStateOf(false) }

    val noImagesMessage = stringResource(R.string.capture_no_images)
    val scanFailedMessage = stringResource(R.string.capture_scan_failed)
    val saveInvalidMessage = stringResource(R.string.capture_save_invalid)
    val targetFolderMessage = stringResource(R.string.capture_target_folder_required)
    val storageMessage = stringResource(R.string.capture_storage_low)
    val blobFailedMessage = stringResource(R.string.capture_blob_failed)
    val pagedModeMessage = stringResource(R.string.capture_paged_mode_warning)

    LaunchedEffect(state.notice) {
        val message = when (state.notice) {
            CaptureNotice.NO_IMAGES -> noImagesMessage
            CaptureNotice.SCAN_FAILED -> scanFailedMessage
            CaptureNotice.SAVE_INVALID -> saveInvalidMessage
            CaptureNotice.TARGET_FOLDER_REQUIRED -> targetFolderMessage
            CaptureNotice.INSUFFICIENT_STORAGE -> storageMessage
            CaptureNotice.BLOB_FAILED -> blobFailedMessage
            CaptureNotice.PAGED_MODE -> pagedModeMessage
            null -> return@LaunchedEffect
        }
        snackbarHostState.showSnackbar(message)
        viewModel.consumeNotice()
    }

    LaunchedEffect(state.desktopMode) {
        val desired = if (state.desktopMode) DESKTOP_USER_AGENT else originalUserAgent
        if (webView.settings.userAgentString != desired) {
            webView.settings.userAgentString = desired
            if (!webView.url.isNullOrBlank() && webView.url != "about:blank") {
                webView.reload()
            }
        }
    }

    LaunchedEffect(state.isScanning) {
        if (!state.isScanning) return@LaunchedEffect
        val deadline = System.currentTimeMillis() + SCAN_TIMEOUT_MS
        var progressHundredAt = 0L
        while (System.currentTimeMillis() < deadline) {
            webView.evaluateJavascript("window.__panelCeviriCaptureProgress") { value ->
                val progress = value?.trim()?.toIntOrNull()
                if (progress != null && progress >= 0) {
                    viewModel.updateScanProgress(progress)
                    progressHundredAt = if (progress >= 100) {
                        if (progressHundredAt == 0L) System.currentTimeMillis() else progressHundredAt
                    } else {
                        0L
                    }
                }
            }
            val now = System.currentTimeMillis()
            // %100'e ulaşıp sonuç gelmezse köprü sessizce düşmüş olabilir;
            // kullanıcıyı sonsuza kadar bekleme ekranında bırakma.
            if (progressHundredAt != 0L && now - progressHundredAt > STUCK_RESULT_TIMEOUT_MS) {
                webView.evaluateJavascript(
                    "window.__panelCeviriCancelCapture && window.__panelCeviriCancelCapture();",
                    null,
                )
                viewModel.onScanFailed()
                return@LaunchedEffect
            }
            delay(250)
        }
        if (viewModel.uiState.value.isScanning) {
            webView.evaluateJavascript(
                "window.__panelCeviriCancelCapture && window.__panelCeviriCancelCapture();",
                null,
            )
            viewModel.onScanFailed()
        }
    }

    DisposableEffect(webView) {
        onDispose {
            viewModel.cancelScan()
            viewModel.setPreparingSave(false)
            blobResolver?.abandon()
            blobResolver = null
            webView.removeJavascriptInterface(BRIDGE_NAME)
            webView.removeJavascriptInterface(BLOB_BRIDGE_NAME)
            webView.stopLoading()
            webView.destroy()
        }
    }

    fun loadUrl(raw: String) {
        val normalized = CaptureUrls.normalizeInput(raw)
        if (normalized.isBlank()) return
        viewModel.onUrlChanged(normalized)
        focusManager.clearFocus()
        webView.loadUrl(normalized)
    }

    fun pasteFromClipboard() {
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val clip = manager?.primaryClip
        if (clip == null || clip.itemCount == 0) return
        val text = clip.getItemAt(0).coerceToText(context).toString().trim()
        if (text.isNotEmpty()) viewModel.onUrlChanged(text)
    }

    fun startScan() {
        val script = captureScript
        val currentUrl = webView.url
        if (script.isNullOrBlank() || currentUrl.isNullOrBlank() || currentUrl == "about:blank") {
            viewModel.onScanFailed()
            return
        }

        val selector = state.selector
        focusManager.clearFocus()
        viewModel.beginScan()

        fun invokeStart() {
            val quotedSelector = JSONObject.quote(selector)
            webView.evaluateJavascript(
                "window.__panelCeviriStartCapture($quotedSelector, '$BRIDGE_NAME.onCaptureResult');",
                null,
            )
        }

        // Betiği her taramada yeniden enjekte etmek, sürmekte olan bir taramanın
        // global durumunu sıfırlar. Bu yüzden yalnızca sayfa değiştiyse enjekte et.
        // `isScanning` doğrudan StateFlow'dan okunur; Compose snapshot'ı geriden
        // gelebilir ve taramayı sessizce başlatmadan bırakabilir.
        webView.evaluateJavascript("typeof window.__panelCeviriStartCapture === 'function'") exists@{
            if (!viewModel.uiState.value.isScanning) return@exists
            if (it == "true") {
                invokeStart()
                return@exists
            }

            webView.evaluateJavascript(script) injected@{
                if (!viewModel.uiState.value.isScanning) return@injected
                webView.evaluateJavascript(
                    "typeof window.__panelCeviriStartCapture === 'function'",
                ) check@{
                    if (!viewModel.uiState.value.isScanning) return@check
                    if (it == "true") invokeStart() else viewModel.onScanFailed()
                }
            }
        }
    }

    fun cancelScan() {
        viewModel.cancelScan()
        webView.evaluateJavascript(
            "window.__panelCeviriCancelCapture && window.__panelCeviriCancelCapture();",
            null,
        )
    }

    BackHandler(
        enabled = state.showResults || state.isScanning || state.canGoBack,
    ) {
        when {
            state.showResults -> viewModel.backToWeb()
            state.isScanning -> cancelScan()
            state.canGoBack -> webView.goBack()
        }
    }

    val previewUserAgent = if (state.desktopMode) DESKTOP_USER_AGENT else originalUserAgent
    val showStartPrompt = state.pageUrl.isBlank() && !state.isScanning && !state.showResults

    fun startSave() {
        val current = viewModel.uiState.value
        if (current.isPreparingSave || current.download.isActive) return
        val selected = current.images.filter { it.url in current.selectedUrls }
        val blobUrls = selected
            .filter { it.type == CaptureImageType.BLOB }
            .map { it.url }
        if (blobUrls.isEmpty()) {
            viewModel.requestSave(previewUserAgent, selected)
            return
        }
        if (selected.isEmpty() || current.chapterName.isBlank() || current.targetFolderId == null) {
            viewModel.requestSave(previewUserAgent, selected)
            return
        }

        viewModel.setPreparingSave(true)
        val resolver = BlobResolver(webView, blobBridge) { resolved ->
            webView.post {
                blobResolver = null
                viewModel.setPreparingSave(false)
                val converted = selected.map { image ->
                    if (image.type == CaptureImageType.BLOB) {
                        val data = resolved[image.url]
                        if (data == null) image else image.copy(
                            url = data,
                            type = CaptureImageType.DATA,
                        )
                    } else {
                        image
                    }
                }
                if (converted.any { it.type == CaptureImageType.BLOB }) {
                    viewModel.onBlobResolutionFailed()
                } else {
                    viewModel.requestSave(previewUserAgent, converted)
                }
            }
        }
        blobResolver = resolver
        resolver.start(blobUrls)
    }

    fun cancelPreparation() {
        blobResolver?.abandon()
        blobResolver = null
        viewModel.setPreparingSave(false)
    }

    Box(modifier = modifier.fillMaxSize()) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                UrlToolbar(
                    state = state,
                    menuOpen = menuOpen,
                    onMenuOpenChange = { menuOpen = it },
                    onUrlChanged = viewModel::onUrlChanged,
                    onGo = { loadUrl(state.urlText) },
                    onPaste = ::pasteFromClipboard,
                    onBack = { if (state.canGoBack) webView.goBack() },
                    onForward = { if (state.canGoForward) webView.goForward() },
                    onRefresh = { if (state.pageUrl.isNotBlank()) webView.reload() },
                    onToggleDesktopMode = viewModel::toggleDesktopMode,
                )
            },
            bottomBar = {
                CaptureBottomBar(
                    selector = state.selector,
                    onSelectorChanged = viewModel::onSelectorChanged,
                    onFindPages = ::startScan,
                    enabled = !state.isScanning,
                )
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                AndroidView(
                    factory = { webView },
                    modifier = Modifier.fillMaxSize(),
                )

                if (showStartPrompt) {
                    CaptureStartPrompt(
                        urlText = state.urlText,
                        onUrlChanged = viewModel::onUrlChanged,
                        onGo = { loadUrl(state.urlText) },
                        onPaste = ::pasteFromClipboard,
                    )
                }

                if (state.isScanning) {
                    ScanningOverlay(
                        progress = state.scanProgress,
                        onCancel = ::cancelScan,
                    )
                }
            }
        }

        if (state.showResults) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background,
            ) {
                CaptureResultsContent(
                    state = state,
                    userAgent = previewUserAgent,
                    onBack = viewModel::backToWeb,
                    onToggleImage = viewModel::toggleImage,
                    onToggleAll = viewModel::toggleSelectAll,
                    onMoveImage = viewModel::moveImage,
                    onChapterNameChanged = viewModel::onChapterNameChanged,
                    onFolderSelected = viewModel::selectTargetFolder,
                    onCreateFolder = viewModel::createFolder,
                    onSave = ::startSave,
                    onCancelDownload = viewModel::cancelDownload,
                    onRetryFailed = viewModel::retryFailedPages,
                    onSaveWithoutFailures = viewModel::saveWithoutFailedPages,
                    onDismissDownload = viewModel::dismissDownloadResult,
                    onConfirmDuplicate = viewModel::confirmDuplicateSave,
                    onDismissDuplicate = viewModel::dismissDuplicateWarning,
                    onCancelPreparation = ::cancelPreparation,
                    onOpenLibrary = {
                        viewModel.dismissDownloadResult()
                        onOpenLibrary()
                    },
                )
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(16.dp),
        )
    }
}

@Composable
private fun UrlToolbar(
    state: CaptureUiState,
    menuOpen: Boolean,
    onMenuOpenChange: (Boolean) -> Unit,
    onUrlChanged: (String) -> Unit,
    onGo: () -> Unit,
    onPaste: () -> Unit,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onRefresh: () -> Unit,
    onToggleDesktopMode: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 8.dp, top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = state.urlText,
                    onValueChange = onUrlChanged,
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    textStyle = MaterialTheme.typography.bodySmall,
                    placeholder = {
                        Text(
                            text = stringResource(R.string.capture_url_hint),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Go,
                    ),
                    keyboardActions = KeyboardActions(onGo = { onGo() }),
                    trailingIcon = {
                        TextButton(
                            onClick = onPaste,
                            contentPadding = PaddingValues(horizontal = 8.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.capture_paste),
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    },
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = onGo,
                    contentPadding = PaddingValues(horizontal = 16.dp),
                ) {
                    Text(stringResource(R.string.capture_go))
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack, enabled = state.canGoBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.capture_back),
                    )
                }
                IconButton(onClick = onForward, enabled = state.canGoForward) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = stringResource(R.string.capture_forward),
                    )
                }
                IconButton(
                    onClick = onRefresh,
                    enabled = state.pageUrl.isNotBlank(),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = stringResource(R.string.capture_refresh),
                    )
                }

                Spacer(Modifier.weight(1f))

                Box {
                    IconButton(onClick = { onMenuOpenChange(true) }) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = stringResource(R.string.capture_menu),
                        )
                    }
                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { onMenuOpenChange(false) },
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.capture_mobile_mode)) },
                            trailingIcon = {
                                if (!state.desktopMode) {
                                    Icon(Icons.Filled.Check, contentDescription = null)
                                }
                            },
                            onClick = {
                                onMenuOpenChange(false)
                                if (state.desktopMode) onToggleDesktopMode()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.capture_desktop_mode)) },
                            trailingIcon = {
                                if (state.desktopMode) {
                                    Icon(Icons.Filled.Check, contentDescription = null)
                                }
                            },
                            onClick = {
                                onMenuOpenChange(false)
                                if (!state.desktopMode) onToggleDesktopMode()
                            },
                        )
                    }
                }
            }

            if (state.isLoading) {
                LinearProgressIndicator(
                    progress = { state.loadingProgress.coerceIn(0, 100) / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp),
                )
            } else {
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun CaptureBottomBar(
    selector: String,
    onSelectorChanged: (String) -> Unit,
    onFindPages: () -> Unit,
    enabled: Boolean,
) {
    Surface(tonalElevation = 2.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = selector,
                onValueChange = onSelectorChanged,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(stringResource(R.string.capture_selector_label)) },
                placeholder = { Text(stringResource(R.string.capture_selector_hint)) },
                textStyle = MaterialTheme.typography.bodySmall,
            )
            Button(
                onClick = onFindPages,
                enabled = enabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                Text(stringResource(R.string.capture_find_pages))
            }
        }
    }
}

@Composable
private fun CaptureStartPrompt(
    urlText: String,
    onUrlChanged: (String) -> Unit,
    onGo: () -> Unit,
    onPaste: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.96f))
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            tonalElevation = 3.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.capture_url_label),
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    text = stringResource(R.string.capture_start_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                OutlinedTextField(
                    value = urlText,
                    onValueChange = onUrlChanged,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.capture_url_hint)) },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Go,
                    ),
                    keyboardActions = KeyboardActions(onGo = { onGo() }),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onPaste,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.capture_paste))
                    }
                    Button(
                        onClick = onGo,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.capture_go))
                    }
                }
            }
        }
    }
}

@Composable
private fun ScanningOverlay(
    progress: Int,
    onCancel: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f)),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator(
                    progress = { progress.coerceIn(0, 100) / 100f },
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = stringResource(
                        R.string.capture_scanning,
                        progress.coerceIn(0, 100),
                    ),
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onCancel) {
                    Text(stringResource(R.string.capture_cancel))
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createWebView(
    context: Context,
    bridge: CaptureBridge,
    blobBridge: BlobBridge,
    onPageStarted: (String) -> Unit,
    onPageFinished: (String) -> Unit,
    onProgress: (Int) -> Unit,
    onTitle: (String) -> Unit,
    onNavigation: (Boolean, Boolean) -> Unit,
): WebView = WebView(context).apply {
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
    settings.useWideViewPort = true
    settings.loadWithOverviewMode = true
    settings.builtInZoomControls = true
    settings.displayZoomControls = false
    settings.setSupportMultipleWindows(false)
    settings.javaScriptCanOpenWindowsAutomatically = false
    setBackgroundColor(android.graphics.Color.WHITE)

    CookieManager.getInstance().setAcceptCookie(true)
    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
    addJavascriptInterface(bridge, BRIDGE_NAME)
    addJavascriptInterface(blobBridge, BLOB_BRIDGE_NAME)

    webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
            return shouldBlockExternalNavigation(request?.url?.toString(), view?.url)
        }

        @Suppress("DEPRECATION")
        override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
            return shouldBlockExternalNavigation(url, view?.url)
        }

        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
            super.onPageStarted(view, url, favicon)
            if (!url.isNullOrBlank()) onPageStarted(url)
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            if (!url.isNullOrBlank()) onPageFinished(url)
            // Reklam katmanlarının tıklamayı başka siteye çevirmesini engelle.
            view?.evaluateJavascript(CLICK_GUARD_SCRIPT, null)
            onNavigation(view?.canGoBack() == true, view?.canGoForward() == true)
        }

        override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
            super.doUpdateVisitedHistory(view, url, isReload)
            onNavigation(view?.canGoBack() == true, view?.canGoForward() == true)
        }
    }

    webChromeClient = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView?, newProgress: Int) {
            super.onProgressChanged(view, newProgress)
            onProgress(newProgress)
        }

        override fun onReceivedTitle(view: WebView?, title: String?) {
            super.onReceivedTitle(view, title)
            if (!title.isNullOrBlank()) onTitle(title)
        }

        override fun onCreateWindow(
            view: WebView?,
            isDialog: Boolean,
            isUserGesture: Boolean,
            resultMsg: Message?,
        ): Boolean = false
    }
}

/**
 * WebView'a yalnızca bu ekran boyunca eklenen köprü. Kotlin tarafına erişim
 * yalnızca [JavascriptInterface] işaretli tek metot üzerinden mümkündür.
 */
class CaptureBridge(private val onResult: (String) -> Unit) {

    @JavascriptInterface
    fun onCaptureResult(json: String) {
        onResult(json)
    }
}

private const val BRIDGE_NAME = "PanelCeviri"
private const val DESKTOP_USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

/** Tarama bu süre içinde bitmezse kullanıcıya hata gösterilir. */
private const val SCAN_TIMEOUT_MS = 180_000L

/** İlerleme %100 olduktan sonra sonuç bu süre içinde gelmezse hata gösterilir. */
private const val STUCK_RESULT_TIMEOUT_MS = 8_000L

/**
 * Reklam katmanları tıklamayı farklı bir alan adına veya yeni pencereye
 * çevirdiğinde gezinmeyi engeller. Aynı site içindeki bölüm geçişleri serbesttir.
 */
private fun shouldBlockExternalNavigation(target: String?, current: String?): Boolean {
    if (target.isNullOrBlank()) return false
    val targetUri = runCatching { Uri.parse(target) }.getOrNull() ?: return true
    val scheme = targetUri.scheme?.lowercase()
    if (scheme != "http" && scheme != "https") return true
    val targetHost = targetUri.host ?: return false
    val currentHost = runCatching { Uri.parse(current.orEmpty()) }.getOrNull()?.host
    if (currentHost.isNullOrBlank()) return false
    return !sameSite(targetHost, currentHost)
}

private fun sameSite(first: String, second: String): Boolean {
    val a = first.lowercase().removePrefix("www.")
    val b = second.lowercase().removePrefix("www.")
    if (a == b) return true
    return a.endsWith(".$b") || b.endsWith(".$a")
}

private const val CLICK_GUARD_SCRIPT = """
(function () {
  if (window.__panelCeviriClickGuard) return;
  window.__panelCeviriClickGuard = true;
  document.addEventListener('click', function (event) {
    var anchor = event.target && event.target.closest
      ? event.target.closest('a[href]')
      : null;
    if (!anchor) return;
    var href = anchor.getAttribute('href') || '';
    if (!href) return;
    var url;
    try { url = new URL(href, location.href); } catch (error) { return; }
    if (url.protocol !== 'http:' && url.protocol !== 'https:') {
      event.preventDefault();
      event.stopPropagation();
      return;
    }
    var host = location.hostname.replace(/^www\./, '').toLowerCase();
    var target = url.hostname.replace(/^www\./, '').toLowerCase();
    var same = target === host || target.endsWith('.' + host) || host.endsWith('.' + target);
    if (!same || anchor.target === '_blank') {
      event.preventDefault();
      event.stopPropagation();
    }
  }, true);
})();
"""
