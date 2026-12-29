package com.fukivo.app.ui.reader

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.fukivo.app.R
import com.fukivo.app.data.download.ChapterDownloadService
import com.fukivo.app.data.download.ForegroundTracker
import com.fukivo.app.domain.analysis.DetectedBubble
import com.fukivo.app.domain.reader.ReaderBackgroundMode
import com.fukivo.app.domain.reader.ReaderReadingMode
import com.fukivo.app.domain.reader.ReaderSettings
import com.fukivo.app.domain.reader.ReaderTapAction
import com.fukivo.app.domain.reader.ReaderTransitionAnimation
import com.fukivo.app.domain.reader.hasNeutralColorFilter
import com.fukivo.app.domain.reader.readerColorMatrixValues
import com.fukivo.app.domain.reader.readerVolumeDirection
import com.fukivo.app.domain.reader.resolveReaderTapAction
import com.fukivo.app.domain.reader.resolveReaderVolumeAction
import com.fukivo.app.domain.translation.EngineProfileSummary
import com.fukivo.app.extension.HostEnvironment
import com.fukivo.app.extension.cloudflare.CloudflareActivity
import com.fukivo.app.ui.library.FolderPickerDialog
import com.fukivo.app.ui.library.KoharuBridgeSheet
import com.fukivo.app.ui.library.KoharuPageScope
import com.fukivo.app.ui.library.koharuProgressFraction
import com.fukivo.app.ui.theme.FukivoTheme
import java.io.File
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Yakınlaştırma sınırları [ReaderZoomPan] içinde tanımlıdır (1x–4x). */

/** Tek bir sayfa için çözülecek en büyük yükseklik (piksel). */
private const val MAX_DECODE_HEIGHT_PX = 4096
private val PENDING_PAGE_HEIGHT = 400.dp
private val ReaderChromeEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)

/** Aktif çeviri motorunun görünen adı (seçili ve etkin profil; yoksa ilk etkin). */
internal fun activeTranslationEngineName(
    profiles: List<EngineProfileSummary>,
    activeProfileId: String?,
): String? {
    val active = profiles.firstOrNull { it.id == activeProfileId && it.enabled }
        ?: profiles.firstOrNull { it.enabled }
    return active?.name?.takeIf { it.isNotBlank() }
}

/** Çeviri onay diyaloğunda gösterilen motor etiketi; her zaman telefon içi motordur. */
internal fun translateConfirmEngineLabel(
    baseLabel: String,
    activeProfileName: String?,
    withProfileFormat: String,
): String =
    if (activeProfileName.isNullOrBlank()) {
        baseLabel
    } else {
        withProfileFormat.format(activeProfileName)
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    chapterId: Long,
    onBack: () -> Unit,
    onOpenChapter: (Long) -> Unit,
    modifier: Modifier = Modifier,
    cleanRead: Boolean = true,
    onOpenBubbleEditor: (Long, Int, String) -> Unit = { _, _, _ -> },
    onOpenPageBoundary: (Long, Int, String) -> Unit = { _, _, _ -> },
    onOpenTranslationEngines: () -> Unit = {},
    viewModel: ReaderViewModel = hiltViewModel(),
) {
    ReaderScreen(
        target = ReaderTarget.Local(chapterId),
        onBack = onBack,
        onOpenChapter = onOpenChapter,
        modifier = modifier,
        cleanRead = cleanRead,
        onOpenBubbleEditor = onOpenBubbleEditor,
        onOpenPageBoundary = onOpenPageBoundary,
        onOpenTranslationEngines = onOpenTranslationEngines,
        viewModel = viewModel,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    target: ReaderTarget,
    onBack: () -> Unit,
    onOpenChapter: (Long) -> Unit,
    modifier: Modifier = Modifier,
    cleanRead: Boolean = true,
    onOpenBubbleEditor: (Long, Int, String) -> Unit = { _, _, _ -> },
    onOpenPageBoundary: (Long, Int, String) -> Unit = { _, _, _ -> },
    onOpenTranslationEngines: () -> Unit = {},
    viewModel: ReaderViewModel = hiltViewModel(),
) {
    if (target == ReaderTarget.SessionExpired) {
        SessionExpiredScreen(onBack = onBack, modifier = modifier)
        return
    }

    val state by viewModel.state.collectAsStateWithLifecycle()
    val performanceMode by viewModel.performanceMode.collectAsStateWithLifecycle()
    val koharuBridgeEnabled by viewModel.koharuBridgeEnabled.collectAsStateWithLifecycle()
    val activeKoharu by viewModel.koharuProgress.collectAsStateWithLifecycle()

    val systemDark = isSystemInDarkTheme()
    val settings = state.settings
    val themeDark = state.themeMode.isDark(systemDark)
    val readerDark = when (settings.backgroundMode) {
        ReaderBackgroundMode.AUTO -> themeDark
        ReaderBackgroundMode.BLACK,
        ReaderBackgroundMode.GRAY -> true

        ReaderBackgroundMode.WHITE -> false
    }
    val readerBackground = when (settings.backgroundMode) {
        ReaderBackgroundMode.AUTO ->
            if (themeDark) Color.Black else Color.White

        ReaderBackgroundMode.BLACK -> Color.Black
        ReaderBackgroundMode.WHITE -> Color.White
        ReaderBackgroundMode.GRAY -> Color(0xFF757575)
    }
    val effectiveMode = settings.readingMode
    val isPagedHorizontal =
        effectiveMode == ReaderReadingMode.PAGED_LTR || effectiveMode == ReaderReadingMode.PAGED_RTL
    val isPagedVertical = effectiveMode == ReaderReadingMode.PAGED_VERTICAL
    val isPaged = isPagedHorizontal || isPagedVertical
    val colorFilter = remember(settings) {
        if (settings.hasNeutralColorFilter()) {
            null
        } else {
            ColorFilter.colorMatrix(ColorMatrix(readerColorMatrixValues(settings)))
        }
    }

    LaunchedEffect(target) {
        when (target) {
            ReaderTarget.SessionExpired -> Unit
            is ReaderTarget.Local -> viewModel.loadLocal(target.chapterId)
            is ReaderTarget.Stream -> viewModel.loadStream(target.request)
        }
    }
    DisposableEffect(target) {
        onDispose {
            viewModel.flushReadingProgressNow()
            viewModel.cancelPrefetch()
            viewModel.setShowOriginalWhilePressed(false)
        }
    }

    BackHandler(onBack = onBack)

    val readerContext = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val cloudflareUnavailableMessage = stringResource(R.string.reader_browser_verification_cannot_be_opened_for_this_s)
    val cloudflareFailedMessage = stringResource(R.string.reader_could_not_open_browser_verification)
    val enginesActionLabel = stringResource(R.string.reader_engines)
    val selectFolderFirstMessage = stringResource(R.string.reader_select_a_folder_first)
    val downloadQueuedMessage = stringResource(R.string.reader_download_added_to_queue)
    val downloadFailedMessage = stringResource(R.string.reader_could_not_start_download)
    var cloudflareRetryPosition by remember(target) { mutableStateOf<Int?>(null) }
    var cloudflareRetryReload by remember(target) { mutableStateOf(false) }
    var showFolderPicker by remember(target) { mutableStateOf(false) }
    var showSettingsSheet by remember(target) { mutableStateOf(false) }
    var showKoharuSheet by remember(target) { mutableStateOf(false) }
    var showTranslateConfirm by remember(target) { mutableStateOf(false) }
    var settingsScope by remember(target) { mutableStateOf(ReaderSettingsScope.SERIES) }
    var pendingChapterAction by remember(target) { mutableStateOf<ReaderTapAction?>(null) }
    var selectedBubble by remember(target) { mutableStateOf<DetectedBubble?>(null) }

    LaunchedEffect(cleanRead) { viewModel.setCleanRead(cleanRead) }

    val cloudflareLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val retryPosition = cloudflareRetryPosition
        val retryReload = cloudflareRetryReload
        cloudflareRetryPosition = null
        cloudflareRetryReload = false
        if (result.resultCode == Activity.RESULT_OK) {
            if (retryReload) {
                when (val currentTarget = target) {
                    is ReaderTarget.Local -> viewModel.loadLocal(currentTarget.chapterId)
                    is ReaderTarget.Stream -> viewModel.loadStream(currentTarget.request)
                    ReaderTarget.SessionExpired -> Unit
                }
            } else if (retryPosition != null) {
                viewModel.retryPage(retryPosition)
            }
        }
    }

    fun verifyCloudflare(position: Int, retryReload: Boolean = false) {
        val url = viewModel.cloudflareUrl()
        if (url == null) {
            scope.launch { snackbarHostState.showSnackbar(cloudflareUnavailableMessage) }
            return
        }
        cloudflareRetryPosition = position
        cloudflareRetryReload = retryReload
        val intent = Intent(readerContext, CloudflareActivity::class.java).apply {
            putExtra(CloudflareActivity.EXTRA_REQUEST_ID, UUID.randomUUID().toString())
            putExtra(CloudflareActivity.EXTRA_URL, url)
            putExtra(CloudflareActivity.EXTRA_METHOD, "GET")
            putExtra(CloudflareActivity.EXTRA_USER_AGENT, HostEnvironment.webViewUserAgent)
        }
        val launched = runCatching { cloudflareLauncher.launch(intent); true }.getOrDefault(false)
        if (!launched) {
            cloudflareRetryPosition = null
            cloudflareRetryReload = false
            scope.launch { snackbarHostState.showSnackbar(cloudflareFailedMessage) }
        }
    }

    val listState = rememberLazyListState()
    val currentPageCount by rememberUpdatedState(state.pageCount)
    val horizontalPagerState = rememberPagerState(initialPage = 0) {
        currentPageCount.coerceAtLeast(1)
    }
    val verticalPagerState = rememberPagerState(initialPage = 0) {
        currentPageCount.coerceAtLeast(1)
    }
    var activePagerScale by remember(target, effectiveMode) { mutableFloatStateOf(1f) }

    /**
     * Aktif sayfa konumu. Webtoon/şerit modunda firstVisibleItemIndex yerine
     * ekranda en çok yer kaplayan sayfa (resolveMostVisiblePageIndex) kullanılır.
     */
    fun resolveActivePagePosition(): Int {
        if (isPagedHorizontal) return horizontalPagerState.currentPage
        if (isPagedVertical) return verticalPagerState.currentPage
        val info = listState.layoutInfo
        val spans = info.visibleItemsInfo
            .filter { it.index < state.pageCount }
            .map { VisiblePageSpan(position = it.index, offset = it.offset, size = it.size) }
        return ReaderPageVisibility.resolveMostVisiblePageIndex(
            spans = spans,
            viewportHeight = info.viewportSize.height,
            fallbackPosition = state.currentIndex,
        )
    }

    LaunchedEffect(state.cleanRead, state.currentIndex, state.pageCount) {
        if (!state.cleanRead && state.pageCount > 0) {
            viewModel.loadAnalysisBubblesForPage(resolveActivePagePosition())
        }
    }
    // Render katmanı cleanRead'den bağımsız: sayfa/mode değişince öğeleri tazele.
    LaunchedEffect(state.currentIndex, state.renderLayerMode, state.pageCount) {
        if (state.renderLayerMode != com.fukivo.app.domain.render.RenderLayerMode.ORIGINAL &&
            state.pageCount > 0
        ) {
            viewModel.loadAnalysisBubblesForPage(resolveActivePagePosition())
            viewModel.ensureRenderItemsForCurrentPage()
        }
    }
    LaunchedEffect(listState, effectiveMode, state.cleanRead, state.pageCount) {
        if (isPaged || state.cleanRead || state.pageCount == 0) return@LaunchedEffect
        snapshotFlow { resolveActivePagePosition() }
            .distinctUntilChanged()
            .collect { position -> viewModel.loadAnalysisBubblesForPage(position) }
    }
    // Kaydedilen konuma kaydırma bitmeden ilerlemeyi yazma; aksi hâlde
    // ilk karedeki 0. index kayıtlı ilerlemenin üzerine yazılabilir.
    // Mod değişiminde de aynı koruma geçerlidir; pager da restore edilir.
    val readerKey = state.readerKey.ifBlank { "local-${state.chapterId}" }
    var restoreCompleted by remember(readerKey, effectiveMode) { mutableStateOf(false) }
    LaunchedEffect(effectiveMode, readerKey, state.pages.isNotEmpty(), restoreCompleted) {
        if (restoreCompleted || state.pages.isEmpty() || state.isLoading) return@LaunchedEffect
        viewModel.setRestoringProgress(true)
        val targetIndex = state.currentIndex.coerceIn(0, state.pages.lastIndex)
        when (effectiveMode) {
            ReaderReadingMode.PAGED_LTR, ReaderReadingMode.PAGED_RTL ->
                horizontalPagerState.scrollToPage(targetIndex)

            ReaderReadingMode.PAGED_VERTICAL ->
                verticalPagerState.scrollToPage(targetIndex)

            else -> listState.scrollToItem(targetIndex)
        }
        restoreCompleted = true
        viewModel.setRestoringProgress(false)
    }
    LaunchedEffect(listState, effectiveMode, restoreCompleted) {
        if (!restoreCompleted || isPaged) return@LaunchedEffect
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { viewModel.onPageVisible(it) }
    }
    LaunchedEffect(horizontalPagerState, effectiveMode, restoreCompleted) {
        if (!restoreCompleted || !isPagedHorizontal) return@LaunchedEffect
        snapshotFlow { horizontalPagerState.currentPage }
            .distinctUntilChanged()
            .collect { viewModel.onPageVisible(it) }
    }
    LaunchedEffect(verticalPagerState, effectiveMode, restoreCompleted) {
        if (!restoreCompleted || !isPagedVertical) return@LaunchedEffect
        snapshotFlow { verticalPagerState.currentPage }
            .distinctUntilChanged()
            .collect { viewModel.onPageVisible(it) }
    }

    // Çeviri bilgisi/uyarısı: Snackbar. Bildirim tüketilir, tekrar gösterilmez.
    // Motor yoksa tek dokunuşla "Çeviri Motorları" kısayolu sunulur.
    LaunchedEffect(state.translationNotice) {
        val notice = state.translationNotice ?: return@LaunchedEffect
        viewModel.clearTranslationNotice()
        val action = if (notice.contains("motor", ignoreCase = true)) enginesActionLabel else null
        val result = snackbarHostState.showSnackbar(message = notice, actionLabel = action)
        if (result == androidx.compose.material3.SnackbarResult.ActionPerformed) {
            onOpenTranslationEngines()
        }
    }

    fun jumpToPage(targetIndexRaw: Int) {
        val current = state
        if (current.pageCount <= 0) return
        val targetIndex = targetIndexRaw.coerceIn(0, current.pageCount - 1)
        if (targetIndex == current.currentIndex) return
        val animate = settings.transitionAnimation != ReaderTransitionAnimation.NONE
        scope.launch {
            when (effectiveMode) {
                ReaderReadingMode.PAGED_LTR, ReaderReadingMode.PAGED_RTL ->
                    if (animate) {
                        horizontalPagerState.animateScrollToPage(targetIndex)
                    } else {
                        horizontalPagerState.scrollToPage(targetIndex)
                    }

                ReaderReadingMode.PAGED_VERTICAL ->
                    if (animate) {
                        verticalPagerState.animateScrollToPage(targetIndex)
                    } else {
                        verticalPagerState.scrollToPage(targetIndex)
                    }

                else -> if (animate) {
                    listState.animateScrollToItem(targetIndex)
                } else {
                    listState.scrollToItem(targetIndex)
                }
            }
        }
    }

    fun navigateRelativePage(delta: Int) {
        val current = state
        if (current.pageCount <= 0) return
        jumpToPage(current.currentIndex + delta)
    }

    fun handleReaderAction(action: ReaderTapAction) {
        when (action) {
            ReaderTapAction.TOGGLE_CHROME -> viewModel.toggleChrome()
            ReaderTapAction.PREVIOUS -> navigateRelativePage(-1)
            ReaderTapAction.NEXT -> navigateRelativePage(1)
            ReaderTapAction.PREVIOUS_CHAPTER ->
                state.previousChapterId?.let(onOpenChapter)

            ReaderTapAction.NEXT_CHAPTER ->
                state.nextChapterId?.let(onOpenChapter)

            ReaderTapAction.CONFIRM_PREVIOUS_CHAPTER,
            ReaderTapAction.CONFIRM_NEXT_CHAPTER -> pendingChapterAction = action

            ReaderTapAction.NONE -> Unit
        }
    }

    fun handleTapFraction(normalizedX: Float, normalizedY: Float) {
        handleReaderAction(
            resolveReaderTapAction(
                zone = settings.tapZone,
                invertTapZones = settings.invertTapZones,
                isRtl = effectiveMode == ReaderReadingMode.PAGED_RTL,
                normalizedX = normalizedX,
                normalizedY = normalizedY,
                isFirstPage = state.currentIndex <= 0,
                isLastPage = state.currentIndex >= state.pageCount - 1,
                hasPreviousChapter = state.previousChapterId != null,
                hasNextChapter = state.nextChapterId != null,
                warnOnChapterTransition = settings.warnOnChapterTransition,
            ),
        )
    }

    fun handleVolumeKey(isVolumeUp: Boolean) {
        handleReaderAction(
            resolveReaderVolumeAction(
                direction = readerVolumeDirection(isVolumeUp),
                isFirstPage = state.currentIndex <= 0,
                isLastPage = state.currentIndex >= state.pageCount - 1,
                hasPreviousChapter = state.previousChapterId != null,
                hasNextChapter = state.nextChapterId != null,
                warnOnChapterTransition = settings.warnOnChapterTransition,
            ),
        )
    }

    val latestHandleVolume by rememberUpdatedState { isVolumeUp: Boolean ->
        handleVolumeKey(isVolumeUp)
    }
    val latestSettings by rememberUpdatedState(settings)
    val latestShowSettingsSheet by rememberUpdatedState(showSettingsSheet)
    val latestShowFolderPicker by rememberUpdatedState(showFolderPicker)
    DisposableEffect(Unit) {
        val volumeHandler: (Boolean, Boolean, Int) -> Boolean = handler@{ isVolumeUp, actionDown, repeatCount ->
            if (!latestSettings.volumeKeysNavigate ||
                latestShowSettingsSheet ||
                latestShowFolderPicker
            ) {
                return@handler false
            }
            if (actionDown && repeatCount == 0) {
                latestHandleVolume(isVolumeUp)
            }
            // ACTION_DOWN (tekrarlar dahil) ve ACTION_UP birlikte tüketilir;
            // böylece tuş bırakıldığında sistem ses çubuğu çıkmaz.
            true
        }
        ReaderVolumeKeyBridge.register(volumeHandler)
        onDispose { ReaderVolumeKeyBridge.unregister(volumeHandler) }
    }

    // Tam ekran sistem çubukları ve okuyucu temasına uygun çubuk ikonları
    val view = LocalView.current
    val insetsController = remember(view) {
        view.context.findActivity()?.window?.let { window ->
            WindowCompat.getInsetsController(window, view)
        }
    }
    SideEffect {
        insetsController?.isAppearanceLightStatusBars = !readerDark
        insetsController?.isAppearanceLightNavigationBars = !readerDark
    }
    DisposableEffect(state.fullscreen, insetsController) {
        if (state.fullscreen) {
            insetsController?.hide(WindowInsetsCompat.Type.systemBars())
            insetsController?.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            insetsController?.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            insetsController?.show(WindowInsetsCompat.Type.systemBars())
            insetsController?.isAppearanceLightStatusBars = !systemDark
            insetsController?.isAppearanceLightNavigationBars = !systemDark
        }
    }
    val activity = remember(view.context) { view.context.findActivity() }
    val previousOrientation = remember(activity) {
        activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
    DisposableEffect(settings.screenOrientation, activity) {
        activity?.requestedOrientation = settings.screenOrientation.toActivityInfo()
        onDispose {
            activity?.requestedOrientation = previousOrientation
        }
    }
    DisposableEffect(settings.keepScreenOn, view) {
        view.keepScreenOn = settings.keepScreenOn
        onDispose { view.keepScreenOn = false }
    }
    FukivoTheme(
        preferences = com.fukivo.app.domain.theme.ThemePreferences(
            mode = if (readerDark) {
                com.fukivo.app.domain.theme.ThemeMode.DARK
            } else {
                com.fukivo.app.domain.theme.ThemeMode.LIGHT
            },
            palette = com.fukivo.app.domain.theme.AppPalette.INK_PAPER,
        ),
    ) {
        Scaffold(
            modifier = modifier.fillMaxSize(),
            containerColor = readerBackground,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                AnimatedVisibility(
                    visible = state.toolbarVisible && !state.fullscreen,
                    enter = fadeIn(tween(220, easing = ReaderChromeEasing)) +
                        slideInVertically(tween(220, easing = ReaderChromeEasing)) { -it },
                    exit = fadeOut(tween(160, easing = ReaderChromeEasing)) +
                        slideOutVertically(tween(160, easing = ReaderChromeEasing)) { -it },
                ) {
                    TopAppBar(
                        title = {
                            Column {
                                Text(
                                    text = state.chapterTitle,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (settings.showPageNumber) {
                                    Text(
                                        text = state.progressLabel,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        },
                        navigationIcon = {
                            IconButton(onClick = onBack) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.reader_back),
                                )
                            }
                        },
                        actions = {
                            FilledTonalButton(
                                onClick = { showTranslateConfirm = true },
                                shape = RoundedCornerShape(50),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                modifier = Modifier.heightIn(min = 48.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                ),
                            ) {
                                Text(
                                    text = stringResource(R.string.reader_translate),
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                )
                            }
                            if (koharuBridgeEnabled) {
                                Spacer(Modifier.width(8.dp))
                                FilledTonalButton(
                                    onClick = {
                                        viewModel.openKoharuBridgeSheet()
                                        showKoharuSheet = true
                                    },
                                    shape = RoundedCornerShape(50),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.reader_koharu),
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                    )
                                }
                            }
                            Spacer(Modifier.width(4.dp))
                            if (state.sourceKind == ReaderSourceKind.STREAM) {
                                IconButton(onClick = { showFolderPicker = true }) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_download),
                                        contentDescription = stringResource(R.string.reader_download_this_chapter),
                                    )
                                }
                            }
                            IconButton(onClick = { showSettingsSheet = true }) {
                                Icon(
                                    imageVector = Icons.Filled.Settings,
                                    contentDescription = stringResource(R.string.reader_reader_settings),
                                )
                            }
                            IconButton(onClick = { viewModel.toggleTheme(currentlyDark = themeDark) }) {
                                Icon(
                                    painter = painterResource(
                                        if (readerDark) {
                                            R.drawable.ic_reader_light_mode
                                        } else {
                                            R.drawable.ic_reader_dark_mode
                                        },
                                    ),
                                    contentDescription = stringResource(
                                        if (readerDark) {
                                            R.string.reader_switch_to_light
                                        } else {
                                            R.string.reader_switch_to_dark
                                        },
                                    ),
                                )
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f),
                            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f),
                        ),
                    )
                }
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(if (state.fullscreen) PaddingValues(0.dp) else innerPadding),
            ) {
                activeKoharu?.let { koharu ->
                    KoharuReaderProgressBar(
                        progress = koharu,
                        onPause = { viewModel.pauseKoharuPipeline(koharu.chapterId) },
                        onResume = { viewModel.resumeKoharuPipeline(koharu.chapterId) },
                        onCancel = { viewModel.cancelKoharuPipeline(koharu.chapterId) },
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
                }
                when {
                    state.isLoading -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(Unit) {
                                    detectTapGestures(onTap = { viewModel.toggleChrome() })
                                },
                            contentAlignment = Alignment.Center,
                        ) { CircularProgressIndicator() }
                    }

                    state.error != null -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(Unit) {
                                    detectTapGestures(onTap = { viewModel.toggleChrome() })
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(state.error ?: "", color = MaterialTheme.colorScheme.error)
                                Button(onClick = {
                                    when (val currentTarget = target) {
                                        is ReaderTarget.Local -> viewModel.loadLocal(currentTarget.chapterId)
                                        is ReaderTarget.Stream -> viewModel.loadStream(currentTarget.request)
                                        ReaderTarget.SessionExpired -> Unit
                                    }
                                }) { Text(stringResource(R.string.reader_retry)) }
                                if (state.cloudflare) {
                                    Button(onClick = { verifyCloudflare(state.currentIndex, retryReload = true) }) {
                                        Text(stringResource(R.string.reader_verify_in_browser))
                                    }
                                }
                            }
                        }
                    }

                    else -> {
                        when (effectiveMode) {
                            ReaderReadingMode.PAGED_LTR, ReaderReadingMode.PAGED_RTL -> {
                                HorizontalPager(
                                    state = horizontalPagerState,
                                    modifier = Modifier.fillMaxSize(),
                                    reverseLayout = effectiveMode == ReaderReadingMode.PAGED_RTL,
                                    userScrollEnabled = settings.disableZoom || ReaderZoomPan.isScrollEnabled(activePagerScale),
                                    beyondViewportPageCount = 1,
                                    key = { pageIndex -> state.pages[pageIndex].id },
                                ) { pageIndex ->
                                    if (pageIndex in state.pages.indices) {
                                        val readerPage = state.pages[pageIndex]
                                        ZoomablePage(
                                            page = readerPage,
                                            settings = settings,
                                            colorFilter = colorFilter,
                                            onTapFraction = { normalizedX, normalizedY -> handleTapFraction(normalizedX, normalizedY) },
                                            onRetry = { viewModel.retryPage(readerPage.position) },
                                            onVerify = { verifyCloudflare(readerPage.position) },
                                            modifier = Modifier.fillMaxSize(),
                                            pagerFit = true,
                                            bubbles = state.analysisBubbles.filter { it.pagePath == readerPage.path },
                                            showBubbles = !state.cleanRead && state.analysisPagePath == readerPage.path,
                                            onBubbleClick = { selectedBubble = it },
                                            renderItems = state.renderItemsByPage[readerPage.path].orEmpty(),
                                            renderLayerMode = state.renderLayerMode,
                                            showOriginalWhilePressed = state.showOriginalWhilePressed,
                                            onPressChange = { shown -> viewModel.setShowOriginalWhilePressed(shown) },
                                            overlayFont = state.translationSettings.overlayFont,
                                            customFontPath = state.translationSettings.customFontPath,
                                            onScaleChanged = { scale ->
                                                if (pageIndex == state.currentIndex) {
                                                    activePagerScale = scale
                                                }
                                            },
                                        )
                                    }
                                }
                            }

                            ReaderReadingMode.PAGED_VERTICAL -> {
                                VerticalPager(
                                    state = verticalPagerState,
                                    modifier = Modifier.fillMaxSize(),
                                    userScrollEnabled = settings.disableZoom || ReaderZoomPan.isScrollEnabled(activePagerScale),
                                    beyondViewportPageCount = 1,
                                    key = { pageIndex -> state.pages[pageIndex].id },
                                ) { pageIndex ->
                                    if (pageIndex in state.pages.indices) {
                                        val readerPage = state.pages[pageIndex]
                                        ZoomablePage(
                                            page = readerPage,
                                            settings = settings,
                                            colorFilter = colorFilter,
                                            onTapFraction = { normalizedX, normalizedY -> handleTapFraction(normalizedX, normalizedY) },
                                            onRetry = { viewModel.retryPage(readerPage.position) },
                                            onVerify = { verifyCloudflare(readerPage.position) },
                                            modifier = Modifier.fillMaxSize(),
                                            pagerFit = true,
                                            bubbles = state.analysisBubbles.filter { it.pagePath == readerPage.path },
                                            showBubbles = !state.cleanRead && state.analysisPagePath == readerPage.path,
                                            onBubbleClick = { selectedBubble = it },
                                            renderItems = state.renderItemsByPage[readerPage.path].orEmpty(),
                                            renderLayerMode = state.renderLayerMode,
                                            showOriginalWhilePressed = state.showOriginalWhilePressed,
                                            onPressChange = { shown -> viewModel.setShowOriginalWhilePressed(shown) },
                                            overlayFont = state.translationSettings.overlayFont,
                                            customFontPath = state.translationSettings.customFontPath,
                                            onScaleChanged = { scale ->
                                                if (pageIndex == state.currentIndex) {
                                                    activePagerScale = scale
                                                }
                                            },
                                        )
                                    }
                                }
                            }

                            else -> {
                                val stripSpacing =
                                    if (effectiveMode == ReaderReadingMode.SPACED_LONG_STRIP) 16.dp else 0.dp
                                LazyColumn(
                                    state = listState,
                                    modifier = Modifier.fillMaxSize(),
                                    contentPadding = PaddingValues(0.dp),
                                    verticalArrangement = Arrangement.spacedBy(stripSpacing),
                                    userScrollEnabled = settings.disableZoom || ReaderZoomPan.isScrollEnabled(activePagerScale),
                                ) {
                                    items(
                                        items = state.pages,
                                        key = { it.id },
                                    ) { page ->
                                        ZoomablePage(
                                            page = page,
                                            settings = settings,
                                            colorFilter = colorFilter,
                                            onTapFraction = { normalizedX, normalizedY -> handleTapFraction(normalizedX, normalizedY) },
                                            onRetry = { viewModel.retryPage(page.position) },
                                            onVerify = { verifyCloudflare(page.position) },
                                            modifier = Modifier.fillMaxWidth(),
                                            pagerFit = false,
                                            bubbles = state.analysisBubbles.filter { it.pagePath == page.path },
                                            showBubbles = !state.cleanRead && state.analysisPagePath == page.path,
                                            onBubbleClick = { selectedBubble = it },
                                            renderItems = state.renderItemsByPage[page.path].orEmpty(),
                                            renderLayerMode = state.renderLayerMode,
                                            showOriginalWhilePressed = state.showOriginalWhilePressed,
                                            onPressChange = { shown -> viewModel.setShowOriginalWhilePressed(shown) },
                                            overlayFont = state.translationSettings.overlayFont,
                                            customFontPath = state.translationSettings.customFontPath,
                                            onScaleChanged = { scale ->
                                                if (page.position == state.currentIndex) {
                                                    activePagerScale = scale
                                                }
                                            },
                                        )
                                    }

                                    item(key = "chapter-end") {
                                        ChapterEndActions(
                                            hasNext = state.hasNext,
                                            hasPrevious = state.hasPrevious,
                                            onNext = { state.nextChapterId?.let(onOpenChapter) },
                                            onPrevious = { state.previousChapterId?.let(onOpenChapter) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                state.translatingPagePath?.takeIf { activeKoharu == null }?.let {
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 12.dp)
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f))
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = stringResource(R.string.reader_translating_page),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        TextButton(
                            onClick = { viewModel.cancelPageTranslation() },
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.reader_cancel),
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.reader_cancel))
                        }
                    }
                }

                // Basılı tutma geri bildirimi: üstte küçük orijinal göstergesi.
                // Dokunma yakalamaz; sayfa jestleri aynen sürer.
                if (state.showOriginalWhilePressed) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 56.dp)
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f))
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.reader_original),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }

                // Hızlı kaydırma çubuğu (#45): yalnızca araç çubuğu açıkken ve
                // birden çok sayfa varken çizilir; gizliyken dokunma almaz.
                if (state.toolbarVisible && state.pageCount > 1) {
                    ReaderFastScrubber(
                        currentIndex = state.currentIndex,
                        pageCount = state.pageCount,
                        onPageSelected = { pageIndex -> jumpToPage(pageIndex) },
                        modifier = Modifier.align(Alignment.CenterStart),
                    )
                }

                AnimatedVisibility(
                    visible = settings.showPageNumber && !state.isLoading && state.error == null &&
                        (state.fullscreen || !state.toolbarVisible) && state.pageCount > 0,
                    enter = fadeIn(tween(220, easing = ReaderChromeEasing)) +
                        slideInVertically(tween(220, easing = ReaderChromeEasing)) { it },
                    exit = fadeOut(tween(160, easing = ReaderChromeEasing)) +
                        slideOutVertically(tween(160, easing = ReaderChromeEasing)) { it },
                    modifier = Modifier.align(Alignment.BottomCenter),
                ) {
                    Box(
                        modifier = Modifier
                            .navigationBarsPadding()
                            .padding(bottom = 16.dp)
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f))
                            .clickable { viewModel.toggleChrome() }
                            .padding(horizontal = 14.dp, vertical = 0.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = state.progressLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }

        if (showFolderPicker) {
            val folders by viewModel.folders.collectAsStateWithLifecycle()
            val downloadMangaTitle = viewModel.downloadTitle()
            val suggestedFolderId = remember(folders, downloadMangaTitle) {
                folders.firstOrNull { folder ->
                    folder.parentId == null &&
                        folder.name.equals(downloadMangaTitle.trim(), ignoreCase = true)
                }?.id
            }
            FolderPickerDialog(
                allFolders = folders,
                excludedIds = emptySet(),
                initialTargetId = suggestedFolderId,
                title = stringResource(R.string.reader_download_folder),
                targetLabel = stringResource(R.string.reader_target_folder),
                confirmLabel = stringResource(R.string.reader_download),
                newFolderDefaultName = downloadMangaTitle,
                onCreateFolder = { name, onCreated -> viewModel.createFolder(name, onCreated) },
                onDismiss = { showFolderPicker = false },
                onConfirm = { folderId ->
                    showFolderPicker = false
                    if (folderId == null) {
                        scope.launch { snackbarHostState.showSnackbar(selectFolderFirstMessage) }
                    } else {
                        scope.launch {
                            try {
                                if (!ForegroundTracker.isInForeground) {
                                    snackbarHostState.showSnackbar(viewModel.foregroundGateMessage())
                                    return@launch
                                }
                                viewModel.downloadToFolder(
                                    folderId = folderId,
                                    userAgent = HostEnvironment.webViewUserAgent,
                                )
                                ChapterDownloadService.start(readerContext)
                                snackbarHostState.showSnackbar(downloadQueuedMessage)
                            } catch (cancellation: CancellationException) {
                                throw cancellation
                            } catch (error: Throwable) {
                                snackbarHostState.showSnackbar(error.message ?: downloadFailedMessage)
                            }
                        }
                    }
                },
            )
        }

        val glossaryAddedFormat = stringResource(R.string.reader_glossary_added)
        selectedBubble?.let { bubble ->
            BubbleTranslationEditSheet(
                bubble = bubble,
                busy = state.translatingPagePath == bubble.pagePath,
                onDismiss = { selectedBubble = null },
                onSaveText = { text ->
                    viewModel.saveBubbleTranslation(bubble, text)
                    selectedBubble = null
                },
                onRetranslate = { shorten ->
                    viewModel.retranslateBubble(bubble, shorten)
                    selectedBubble = null
                },
                onSavePipeline = { fontSize, cleanMethod, type, override ->
                    viewModel.updateBubblePipelineSettings(
                        bubble = bubble,
                        manualFontSizeSp = fontSize,
                        manualCleanMethod = cleanMethod,
                        manualType = type,
                        translateOverride = override,
                    )
                    selectedBubble = null
                },
                onClearTranslation = {
                    viewModel.clearBubbleTranslation(bubble)
                    selectedBubble = null
                },
                onAddGlossary = { source, target ->
                    viewModel.addGlossaryTerm(source, target)
                },
                onAddGlossaryAndRetranslate = { source, target ->
                    val cleanSource = source.trim()
                    val cleanTarget = target.trim()
                    viewModel.addGlossaryTerm(cleanSource, cleanTarget)
                    viewModel.retranslateBubble(
                        bubble = bubble,
                        shorten = false,
                        successNotice = glossaryAddedFormat.format(cleanSource, cleanTarget),
                    )
                    selectedBubble = null
                },
            )
        }

        pendingChapterAction?.let { action ->
            val isNext = action == ReaderTapAction.CONFIRM_NEXT_CHAPTER
            AlertDialog(
                onDismissRequest = { pendingChapterAction = null },
                title = { Text(if (isNext) stringResource(R.string.reader_go_to_next_chapter) else stringResource(R.string.reader_go_to_previous_chapter)) },
                text = {
                    Text(
                        if (isNext) {
                            stringResource(R.string.reader_you_reached_the_end_of_the_chapter_you_are_about)
                        } else {
                            stringResource(R.string.reader_you_reached_the_beginning_of_the_chapter_you_are)
                        },
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            pendingChapterAction = null
                            handleReaderAction(
                                if (isNext) ReaderTapAction.NEXT_CHAPTER else ReaderTapAction.PREVIOUS_CHAPTER,
                            )
                        },
                    ) { Text(stringResource(R.string.reader_skip)) }
                },
                dismissButton = {
                    TextButton(onClick = { pendingChapterAction = null }) { Text(stringResource(R.string.reader_cancel)) }
                },
            )
        }

        if (showTranslateConfirm) {
            val engineLabel = translateConfirmEngineLabel(
                baseLabel = stringResource(R.string.reader_on_device_translation),
                activeProfileName = activeTranslationEngineName(
                    profiles = state.translationProfiles,
                    activeProfileId = state.translationSettings.activeProfileId,
                ),
                withProfileFormat = stringResource(R.string.reader_on_device_translation_with_profile),
            )
            AlertDialog(
                onDismissRequest = { showTranslateConfirm = false },
                title = { Text(stringResource(R.string.reader_start_translation)) },
                text = {
                    Text(
                        stringResource(
                            R.string.reader_translate_confirm_message,
                            engineLabel,
                        ),
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showTranslateConfirm = false
                            viewModel.translatePageAt(resolveActivePagePosition())
                        },
                    ) { Text(stringResource(R.string.reader_translate)) }
                },
                dismissButton = {
                    TextButton(onClick = { showTranslateConfirm = false }) { Text(stringResource(R.string.reader_cancel)) }
                },
            )
        }

        if (showKoharuSheet) {
            val koharuHealth by viewModel.koharuHealth.collectAsStateWithLifecycle()
            val koharuRunning by viewModel.koharuRunning.collectAsStateWithLifecycle()
            val koharuMessage by viewModel.koharuMessage.collectAsStateWithLifecycle()
            val koharuMessageIsError by viewModel.koharuMessageIsError.collectAsStateWithLifecycle()
            val koharuProgress by viewModel.koharuProgress.collectAsStateWithLifecycle()
            val koharuCompletion by viewModel.koharuCompletion.collectAsStateWithLifecycle()
            LaunchedEffect(koharuBridgeEnabled) { viewModel.refreshKoharuHealth() }
            KoharuBridgeSheet(
                chapterTitle = state.chapterTitle,
                pageCount = state.pageCount,
                bridgeEnabled = koharuBridgeEnabled,
                health = koharuHealth,
                running = koharuRunning || koharuProgress != null,
                message = koharuMessage,
                messageIsError = koharuMessageIsError,
                initialScope = KoharuPageScope.SINGLE,
                initialPageNumber = (state.currentIndex + 1).coerceAtLeast(1),
                singleScopeLabel = stringResource(R.string.reader_this_page),
                progress = koharuProgress,
                completedPages = koharuCompletion?.first ?: 0,
                onCancel = { viewModel.cancelKoharu() },
                onPause = { viewModel.pauseKoharuPipeline(state.chapterId) },
                onResume = { viewModel.resumeKoharuPipeline(state.chapterId) },
                onDismiss = { showKoharuSheet = false },
                onRefreshHealth = { viewModel.refreshKoharuHealth() },
                onRunPipeline = { pageIndex, stages, skipCompleted ->
                    viewModel.runKoharuPipeline(pageIndex, stages, skipCompleted)
                },
                onClearDetection = { pageIndex ->
                    viewModel.clearKoharuDetection(pageIndex)
                },
                onClearTranslations = { pageIndex ->
                    viewModel.clearKoharuTranslations(pageIndex)
                },
            )
        }

        if (showSettingsSheet) {
            val effectiveScope =
                if (state.seriesKey == null) ReaderSettingsScope.GLOBAL else settingsScope
            ReaderSettingsSheet(
                values = if (effectiveScope == ReaderSettingsScope.SERIES) {
                    state.settings
                } else {
                    state.globalSettings
                },
                scope = effectiveScope,
                onScopeChange = { settingsScope = it },
                showScopeToggle = true,
                seriesAvailable = state.seriesKey != null,
                onPatch = { patched -> viewModel.updateReaderSettings(effectiveScope, patched) },
                onResetSeries = { viewModel.resetSeriesSettings() },
                onResetGlobal = { viewModel.resetGlobalSettings() },
                onDismiss = { showSettingsSheet = false },
                performanceMode = performanceMode,
                onPerformanceModeChange = viewModel::setPerformanceMode,
                translationContent = {
                    ReaderTranslationTabContent(
                        settings = state.translationSettings,
                        profiles = state.translationProfiles,
                        glossary = state.translationGlossary,
                        seriesAvailable = state.seriesKey != null,
                        onUpdateSettings = { updated -> viewModel.updateTranslationSettings { updated } },
                        onActivateProfile = viewModel::setActiveTranslationProfile,
                        onAddGlossary = viewModel::addGlossaryTerm,
                        onRemoveGlossary = viewModel::removeGlossaryTerm,
                        onAnalyzeCurrentPage = {
                            viewModel.analyzePageAt(resolveActivePagePosition())
                        },
                        onOpenBubbleEditor = {
                            val position = resolveActivePagePosition()
                            val activePage = state.pages.getOrNull(position)
                            if (activePage != null) {
                                onOpenBubbleEditor(
                                    state.chapterId,
                                    activePage.index,
                                    activePage.path,
                                )
                            }
                        },
                        onOpenPageBoundary = {
                            val position = resolveActivePagePosition()
                            val activePage = state.pages.getOrNull(position)
                            if (activePage != null) {
                                onOpenPageBoundary(
                                    state.chapterId,
                                    activePage.index,
                                    activePage.path,
                                )
                            }
                        },
                        analysisInProgress = state.analysisInProgress && activeKoharu == null,
                        onCancelAnalysis = viewModel::cancelAnalysis,
                        analysisDetectorName = state.analysisDetectorName,
                        analysisDiagnostic = state.analysisDiagnostic,
                        analysisDurationMs = state.analysisDurationMs,
                        analysisBubbleCount = state.analysisBubbles.size,
                        analysisError = state.analysisError,
                        renderLayerMode = state.renderLayerMode,
                        onRenderLayerModeChange = viewModel::setRenderLayerMode,
                        onLiveAutoTranslateChange = viewModel::setLiveAutoTranslate,
                    )
                },
            )
        }
    }
}

@Composable
private fun ZoomablePage(
    page: ReaderPage,
    settings: ReaderSettings,
    colorFilter: ColorFilter?,
    onTapFraction: (Float, Float) -> Unit,
    onRetry: () -> Unit,
    onVerify: () -> Unit,
    modifier: Modifier = Modifier,
    pagerFit: Boolean = false,
    onScaleChanged: (Float) -> Unit = {},
    bubbles: List<DetectedBubble> = emptyList(),
    showBubbles: Boolean = false,
    onBubbleClick: (DetectedBubble) -> Unit = {},
    renderItems: List<TranslationRenderItem> = emptyList(),
    renderLayerMode: com.fukivo.app.domain.render.RenderLayerMode =
        com.fukivo.app.domain.render.RenderLayerMode.ORIGINAL,
    showOriginalWhilePressed: Boolean = false,
    onPressChange: (Boolean) -> Unit = {},
    overlayFont: com.fukivo.app.domain.translation.TranslationFont =
        com.fukivo.app.domain.translation.TranslationFont.PATRICK_HAND,
    customFontPath: String? = null,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val currentOnTapFraction by rememberUpdatedState(onTapFraction)
    val currentOnPressChange by rememberUpdatedState(onPressChange)
    val widthFraction = settings.minWidthPercent.coerceIn(50, 100) / 100f

    when (page.pageState) {
        ReaderPageState.PENDING -> {
            Box(
                modifier = (if (pagerFit) modifier else Modifier.fillMaxWidth(widthFraction).height(PENDING_PAGE_HEIGHT))
                    .pointerInput(page.path, pagerFit) {
                        detectTapGestures(onTap = { offset ->
                            currentOnTapFraction(
                                if (size.width > 0) offset.x / size.width else 0.5f,
                                if (size.height > 0) offset.y / size.height else 0.5f,
                            )
                        })
                    },
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator(modifier = Modifier.size(24.dp)) }
            return
        }

        ReaderPageState.FAILED -> {
            BrokenPagePlaceholder(
                onRetry = onRetry,
                onVerify = onVerify,
                cloudflare = page.cloudflare,
                message = page.message,
                modifier = (if (pagerFit) modifier else Modifier.fillMaxWidth(widthFraction).height(PENDING_PAGE_HEIGHT))
                    .pointerInput(page.path, pagerFit) {
                        detectTapGestures(onTap = { offset ->
                            currentOnTapFraction(
                                if (size.width > 0) offset.x / size.width else 0.5f,
                                if (size.height > 0) offset.y / size.height else 0.5f,
                            )
                        })
                    },
            )
            return
        }

        ReaderPageState.READY -> Unit
    }

    BoxWithConstraints(
        modifier = modifier.then(if (settings.cropBorders) Modifier.clipToBounds() else Modifier),
    ) {
        val containerWidthPx = with(density) { maxWidth.toPx().toInt().coerceAtLeast(1) }
        val widthPx = (containerWidthPx * widthFraction).toInt().coerceAtLeast(1)

        var scale by remember(page.path) { mutableFloatStateOf(1f) }
        var panOffset by remember(page.path) { mutableStateOf(Offset.Zero) }
        // Pinch/pan aktifken basılı tutma gösterimi anında iptal edilir (#44).
        val transformActive = remember(page.path) { mutableStateOf(false) }
        var retryKey by remember(page.path) { mutableIntStateOf(0) }
        // Sayfa genişliği/yüksekliği henüz bilinmiyorsa (0 ise) yüklenen
        // painter'ın gerçek boyutu yedek olarak kullanılır (#40).
        var loadedIntrinsic by remember(page.path) { mutableStateOf<Pair<Int, Int>?>(null) }
        // Basılı tutma gösterildiyse o jestin bırakılışında onTap bastırılır
        // (yanlışlıkla araç çubuğu/sayfa dönüşü tetiklenmez). pointerInput
        // anahtarına dahil edilmez; yalnız durum nesnesi paylaşılır.
        val suppressTapAfterHold = remember(page.path) { mutableStateOf(false) }
        LaunchedEffect(renderLayerMode, page.path) {
            if (renderLayerMode == com.fukivo.app.domain.render.RenderLayerMode.ORIGINAL) {
                suppressTapAfterHold.value = false
            }
        }
        val overlayPageWidth = page.width.takeIf { it > 0 } ?: loadedIntrinsic?.first ?: 0
        val overlayPageHeight = page.height.takeIf { it > 0 } ?: loadedIntrinsic?.second ?: 0
        LaunchedEffect(settings.disableZoom) {
            if (settings.disableZoom) {
                scale = 1f
                panOffset = Offset.Zero
            }
        }
        LaunchedEffect(scale, page.path) {
            onScaleChanged(scale)
        }
        val cropFactor = if (settings.cropBorders) 1.05f else 1f

        // Downsampling: genişliğe göre boyutlandır. Çok uzun sayfalarda
        // yüksekliği de sınırlayarak bellekte tek bir dev bitmap oluşmasını engelle.
        val targetHeight = remember(widthPx, page.width, page.height) {
            if (page.width > 0 && page.height > 0) {
                val aspectHeight = widthPx.toLong() * page.height / page.width
                aspectHeight.coerceIn(1L, MAX_DECODE_HEIGHT_PX.toLong()).toInt()
            } else {
                MAX_DECODE_HEIGHT_PX
            }
        }

        val request = remember(page.path, retryKey, widthPx, targetHeight) {
            ImageRequest.Builder(context)
                .data(File(page.path))
                .size(widthPx, targetHeight)
                .memoryCacheKey("${page.path}:$retryKey")
                .diskCacheKey("${page.path}:$retryKey")
                .crossfade(true)
                .build()
        }

        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth(widthFraction)
                .then(if (pagerFit) Modifier.fillMaxHeight() else Modifier)
                .graphicsLayer(
                    scaleX = scale * cropFactor,
                    scaleY = scale * cropFactor,
                    translationX = panOffset.x,
                    translationY = panOffset.y,
                )
                .pointerInput(page.path, settings.disableZoom, settings.disableDoubleTapZoom) {
                    detectTapGestures(
                        onTap = { offset ->
                            if (suppressTapAfterHold.value) {
                                // Basılı tutma gösterildi: bu bırakılış dokunma sayılmaz.
                                suppressTapAfterHold.value = false
                            } else {
                                currentOnTapFraction(
                                    if (size.width > 0) offset.x / size.width else 0.5f,
                                    if (size.height > 0) offset.y / size.height else 0.5f,
                                )
                            }
                        },
                        onDoubleTap = if (!settings.disableZoom && !settings.disableDoubleTapZoom) {
                            { tap ->
                                if (scale > ReaderZoomPan.SCROLL_ENABLED_MAX_SCALE) {
                                    scale = ReaderZoomPan.MIN_SCALE
                                    panOffset = Offset.Zero
                                } else {
                                    val target = ReaderZoomPan.DOUBLE_TAP_SCALE
                                    val center = Offset(size.width / 2f, size.height / 2f)
                                    val moved = ReaderZoomPan.translationForZoom(
                                        panOffset, scale, target, tap, center,
                                    )
                                    panOffset = ReaderZoomPan.clampPan(
                                        moved,
                                        Size(size.width.toFloat(), size.height.toFloat()),
                                        target,
                                    )
                                    scale = target
                                }
                            }
                        } else {
                            null
                        },
                    )
                }
                .then(
                    if (!settings.disableZoom) {
                        Modifier.pointerInput(page.path, settings.disableZoom) {
                            // Serbest yakınlaştırma (#44): centroid pivotlu pinch-zoom
                            // (1x–4x) + yakınken tek parmak pan. Ölçek 1x'te tek parmak
                            // dikey kaydırma LazyColumn'a kalır.
                            awaitEachGesture {
                                var event = awaitPointerEvent()
                                while (event.changes.any { it.pressed }) {
                                    val pressedCount = event.changes.count { it.pressed }
                                    val layoutSize = Size(size.width.toFloat(), size.height.toFloat())
                                    val center = Offset(size.width / 2f, size.height / 2f)
                                    when {
                                        pressedCount >= 2 -> {
                                            transformActive.value = true
                                            val centroid = event.calculateCentroid()
                                            val zoomChange = event.calculateZoom()
                                            val panChange = event.calculatePan()
                                            val newScale = ReaderZoomPan.clampScale(scale * zoomChange)
                                            val zoomed = ReaderZoomPan.translationForZoom(
                                                panOffset, scale, newScale, centroid, center,
                                            )
                                            panOffset = ReaderZoomPan.clampPan(
                                                zoomed + panChange, layoutSize, newScale,
                                            )
                                            scale = newScale
                                            event.changes.forEach { it.consume() }
                                        }
                                        pressedCount == 1 &&
                                            scale > ReaderZoomPan.SCROLL_ENABLED_MAX_SCALE -> {
                                            transformActive.value = true
                                            panOffset = ReaderZoomPan.clampPan(
                                                panOffset + event.calculatePan(), layoutSize, scale,
                                            )
                                            event.changes.forEach { it.consume() }
                                        }
                                        else -> Unit
                                    }
                                    event = awaitPointerEvent()
                                    if (event.changes.none { it.pressed }) {
                                        transformActive.value = false
                                        break
                                    }
                                }
                                transformActive.value = false
                            }
                        }
                    } else {
                        Modifier
                    },
                )
                .then(
                    // Basılı tutunca anlık orijinal: zamanlayıcılı pasif gözlemci.
                    // Initial pass'te dinler; normalde olay tüketmez (tap/zoom/kaydırma
                    // aynen çalışır). Gösterim açıldıysa bırakılış tap'e dönüşmesin
                    // diye Up tüketilir; Up/Cancel/dispose her çıkışında finally ile
                    // gizleme garanti edilir.
                    if (renderLayerMode != com.fukivo.app.domain.render.RenderLayerMode.ORIGINAL) {
                        Modifier.pointerInput(page.path) {
                            awaitEachGesture {
                                val down = awaitFirstDown(
                                    requireUnconsumed = false,
                                    pass = PointerEventPass.Initial,
                                )
                                // Yeni jest: önceki tutuştan kalan bastırma bayrağını temizle.
                                suppressTapAfterHold.value = false
                                val tracker = HoldToOriginalTracker()
                                tracker.down(
                                    down.uptimeMillis,
                                    down.position.x,
                                    down.position.y,
                                    slopPx = viewConfiguration.touchSlop,
                                )
                                try {
                                    var shownByTimer = false
                                    while (true) {
                                        val event = if (shownByTimer) {
                                            awaitPointerEvent(PointerEventPass.Initial)
                                        } else {
                                            try {
                                                withTimeout(HoldToOriginalTracker.HOLD_MS) {
                                                    awaitPointerEvent(PointerEventPass.Initial)
                                                }
                                            } catch (timeout: PointerEventTimeoutCancellationException) {
                                                // Pan/zoom başladıysa basılı tutma gösterimini açma.
                                                if (transformActive.value) break
                                                if (tracker.timerFired()) {
                                                    shownByTimer = true
                                                    suppressTapAfterHold.value = true
                                                    currentOnPressChange(true)
                                                }
                                                continue
                                            }
                                        }
                                        // Pan/zoom sırasında basılı tutma iptal (finally gizler).
                                        if (transformActive.value) break
                                        val change = event.changes.firstOrNull { it.id == down.id }
                                            ?: break
                                        if (!change.pressed) {
                                            // Gösterim açıksa bırakılış tap'e dönüşmesin.
                                            if (tracker.shown) change.consume()
                                            break
                                        }
                                        when (
                                            tracker.onEvent(
                                                change.uptimeMillis,
                                                change.position.x,
                                                change.position.y,
                                                event.changes.count { it.pressed },
                                            )
                                        ) {
                                            HoldToOriginalTracker.Action.SHOW -> {
                                                shownByTimer = true
                                                suppressTapAfterHold.value = true
                                                currentOnPressChange(true)
                                            }
                                            HoldToOriginalTracker.Action.HIDE ->
                                                currentOnPressChange(false)
                                            HoldToOriginalTracker.Action.NONE -> Unit
                                        }
                                        if (tracker.moved) break
                                    }
                                } finally {
                                    if (tracker.reset()) currentOnPressChange(false)
                                }
                            }
                        }
                    } else {
                        Modifier
                    },
                ),
        ) {
            SubcomposeAsyncImage(
                model = request,
                contentDescription = null,
                modifier = if (pagerFit) Modifier.fillMaxSize() else Modifier.fillMaxWidth(),
                contentScale = if (pagerFit) ContentScale.Fit else ContentScale.FillWidth,
                colorFilter = colorFilter,
                onSuccess = { success ->
                    val size = success.painter.intrinsicSize
                    val width = size.width.toInt()
                    val height = size.height.toInt()
                    if (width > 0 && height > 0 && loadedIntrinsic != (width to height)) {
                        loadedIntrinsic = width to height
                    }
                },
                loading = {
                    Box(
                        modifier = if (pagerFit) {
                            Modifier.fillMaxSize()
                        } else {
                            Modifier.fillMaxWidth().height(PENDING_PAGE_HEIGHT)
                        },
                        contentAlignment = Alignment.Center,
                    ) { CircularProgressIndicator(modifier = Modifier.size(24.dp)) }
                },
                error = {
                    BrokenPagePlaceholder(
                        onRetry = { retryKey += 1; onRetry() },
                        onVerify = onVerify,
                        cloudflare = page.cloudflare,
                        modifier = Modifier.fillMaxWidth().height(PENDING_PAGE_HEIGHT),
                    )
                },
            )
            if (showBubbles && bubbles.isNotEmpty()) {
                BubbleOverlay(
                    bubbles = bubbles,
                    pageWidth = page.width,
                    pageHeight = page.height,
                    pagerFit = pagerFit,
                    onBubbleClick = onBubbleClick,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            // Render katmanı cleanRead'den bağımsızdır (#41): yalnızca debug
            // kutuları kapanır; basılı tutunca anlık orijinal gösterilir.
            if (renderLayerMode != com.fukivo.app.domain.render.RenderLayerMode.ORIGINAL &&
                !showOriginalWhilePressed && renderItems.isNotEmpty()
            ) {
                TranslationRenderOverlay(
                    items = renderItems,
                    pageWidth = overlayPageWidth,
                    pageHeight = overlayPageHeight,
                    pagerFit = pagerFit,
                    showText = renderLayerMode == com.fukivo.app.domain.render.RenderLayerMode.RENDERED,
                    showOverflowIndicator = false,
                    font = overlayFont,
                    customFontPath = customFontPath,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}
/** Context sarmalayıcılarını aşarak Activity'yi bulur. */
private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun SessionExpiredScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(modifier = modifier.fillMaxSize()) { innerPadding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(innerPadding).padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.reader_session_expired), style = MaterialTheme.typography.bodyLarge)
                Spacer(Modifier.height(16.dp))
                Button(onClick = onBack) { Text(stringResource(R.string.reader_back)) }
            }
        }
    }
}

@Composable
private fun BrokenPagePlaceholder(
    onRetry: () -> Unit,
    onVerify: () -> Unit = {},
    cloudflare: Boolean = false,
    message: String? = null,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(16.dp),
        ) {
            Text(
                text = stringResource(R.string.reader_page_failed),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            message?.takeIf { it.isNotBlank() }?.let { detail ->
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onRetry) { Text(stringResource(R.string.reader_retry)) }
                if (cloudflare) {
                    Button(onClick = onVerify) { Text(stringResource(R.string.reader_verify_in_browser)) }
                }
            }
        }
    }
}

@Composable
private fun ChapterEndActions(
    hasNext: Boolean,
    hasPrevious: Boolean,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (hasPrevious) {
            Button(onClick = onPrevious) {
                Text(androidx.compose.ui.res.stringResource(R.string.reader_previous_chapter))
            }
        } else {
            Spacer(Modifier.size(1.dp))
        }
        if (hasNext) {
            Button(onClick = onNext) {
                Text(androidx.compose.ui.res.stringResource(R.string.reader_next_chapter))
            }
        } else {
            Spacer(Modifier.size(1.dp))
        }
    }
}



/** Okuyucuda Koharu çalışırken/duraklatılmışken kompakt ilerleme çubuğu. */
@Composable
private fun KoharuReaderProgressBar(
    progress: com.fukivo.app.data.analysis.KoharuProgress,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f),
        tonalElevation = 2.dp,
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (progress.isPaused) {
                            stringResource(R.string.reader_koharu_paused)
                        } else {
                            stringResource(R.string.reader_koharu_is_running)
                        },
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Text(
                        text = stringResource(
                            R.string.reader_koharu_progress_line,
                            progress.completedCount,
                            progress.totalCount,
                            "%${com.fukivo.app.data.analysis.koharuPercent(progress.completedCount, progress.totalCount)}",
                            progress.stageLabel,
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (progress.isPaused) {
                    FilledTonalButton(
                        onClick = onResume,
                        enabled = !progress.isCancelling,
                        shape = RoundedCornerShape(50),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier.height(32.dp),
                    ) {
                        Text(stringResource(R.string.reader_resume), maxLines = 1)
                    }
                } else {
                    TextButton(
                        onClick = onPause,
                        enabled = !progress.isCancelling,
                        shape = RoundedCornerShape(50),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(stringResource(R.string.reader_pause), maxLines = 1)
                    }
                }
                TextButton(
                    onClick = onCancel,
                    enabled = !progress.isCancelling,
                    shape = RoundedCornerShape(50),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = if (progress.isCancelling) stringResource(R.string.reader_cancelling) else stringResource(R.string.reader_cancel_2),
                        maxLines = 1,
                    )
                }
            }
            LinearProgressIndicator(
                progress = { koharuProgressFraction(progress) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
            )
        }
    }
}