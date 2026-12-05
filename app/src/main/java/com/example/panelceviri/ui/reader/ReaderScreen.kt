package com.example.panelceviri.ui.reader

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.example.panelceviri.R
import com.example.panelceviri.ui.theme.PanelCeviriTheme
import java.io.File
import kotlinx.coroutines.flow.distinctUntilChanged

/** Yakınlaştırma üst sınırı. */
private const val MAX_SCALE = 5f

/** Tek bir sayfa için çözülecek en büyük yükseklik (piksel). */
private const val MAX_DECODE_HEIGHT_PX = 4096

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    chapterId: Long,
    onBack: () -> Unit,
    onOpenChapter: (Long) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ReaderViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    val systemDark = isSystemInDarkTheme()
    val readerDark = state.themeMode.isDark(systemDark)
    val readerBackground = if (readerDark) Color.Black else Color.White

    LaunchedEffect(chapterId) {
        viewModel.load(chapterId)
    }

    BackHandler(onBack = onBack)

    val listState = rememberLazyListState()
    // Kaydedilen konuma kaydırma bitmeden ilerlemeyi yazma; aksi hâlde
    // ilk karedeki 0. index kayıtlı ilerlemenin üzerine yazılabilir.
    var restoreCompleted by remember(state.chapterId) { mutableStateOf(false) }
    LaunchedEffect(state.pages, state.restoredPosition) {
        if (state.pages.isNotEmpty()) {
            listState.scrollToItem(state.restorePosition)
            restoreCompleted = true
        }
    }
    LaunchedEffect(listState, restoreCompleted) {
        if (!restoreCompleted) return@LaunchedEffect
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { viewModel.onPageVisible(it) }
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
    PanelCeviriTheme(darkTheme = readerDark, dynamicColor = false) {
        Scaffold(
            modifier = modifier.fillMaxSize(),
            containerColor = readerBackground,
            topBar = {
                if (state.toolbarVisible && !state.fullscreen) {
                    TopAppBar(
                        title = {
                            Column {
                                Text(
                                    text = state.chapterTitle,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                )
                                Text(
                                    text = state.progressLabel,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        },
                        navigationIcon = {
                            IconButton(onClick = onBack) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = null,
                                )
                            }
                        },
                        actions = {
                            IconButton(
                                onClick = { viewModel.toggleTheme(currentlyDark = readerDark) },
                            ) {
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
                            containerColor = readerBackground,
                        ),
                    )
                }
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(if (state.fullscreen) PaddingValues(0.dp) else innerPadding)
                    .pointerInput(Unit) {
                        detectTapGestures(onTap = { viewModel.toggleChrome() })
                    },
            ) {
                when {
                    state.isLoading -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) { CircularProgressIndicator() }
                    }

                    state.error != null -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) { Text(state.error ?: "", color = MaterialTheme.colorScheme.error) }
                    }

                    else -> {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(0.dp),
                            verticalArrangement = Arrangement.spacedBy(0.dp),
                        ) {
                            items(
                                items = state.pages,
                                key = { it.id },
                            ) { page ->
                                ZoomablePage(
                                    page = page,
                                    onSingleTap = { viewModel.toggleChrome() },
                                    modifier = Modifier.fillMaxWidth(),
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
    }
}

@Composable
private fun ZoomablePage(
    page: ReaderPage,
    onSingleTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val currentOnSingleTap by rememberUpdatedState(onSingleTap)

    BoxWithConstraints(modifier = modifier) {
        val widthPx = with(density) { maxWidth.toPx().toInt().coerceAtLeast(1) }

        var scale by remember(page.path) { mutableFloatStateOf(1f) }
        var retryKey by remember(page.path) { mutableIntStateOf(0) }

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
                .fillMaxWidth()
                .graphicsLayer(scaleX = scale, scaleY = scale)
                .pointerInput(page.path) {
                    detectTapGestures(
                        onTap = { currentOnSingleTap() },
                        onDoubleTap = {
                            scale = if (scale > 1f) 1f else 2f
                        },
                    )
                }
                .pointerInput(page.path) {
                    // Yalnızca iki parmaklı yakınlaştırmayı tüket; tek parmak
                    // dikey kaydırma LazyColumn'a kalsın.
                    awaitEachGesture {
                        var event = awaitPointerEvent()
                        while (event.changes.any { it.pressed }) {
                            if (event.changes.count { it.pressed } >= 2) {
                                val zoomChange = event.calculateZoom()
                                if (zoomChange != 1f) {
                                    scale = (scale * zoomChange).coerceIn(1f, MAX_SCALE)
                                }
                                event.changes.forEach { it.consume() }
                            }
                            event = awaitPointerEvent()
                        }
                    }
                },
        ) {
            SubcomposeAsyncImage(
                model = request,
                contentDescription = null,
                modifier = Modifier.fillMaxWidth(),
                contentScale = ContentScale.FillWidth,
                loading = {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp),
                        contentAlignment = Alignment.Center,
                    ) { CircularProgressIndicator(modifier = Modifier.size(24.dp)) }
                },
                error = {
                    BrokenPagePlaceholder(
                        onRetry = { retryKey += 1 },
                        modifier = Modifier.fillMaxWidth().height(200.dp),
                    )
                },
            )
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
private fun BrokenPagePlaceholder(
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onRetry),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = androidx.compose.ui.res.stringResource(R.string.reader_page_failed),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
            .padding(16.dp),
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


