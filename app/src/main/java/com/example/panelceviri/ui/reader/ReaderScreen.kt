package com.example.panelceviri.ui.reader

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.example.panelceviri.R
import java.io.File
import kotlinx.coroutines.flow.distinctUntilChanged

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

    LaunchedEffect(chapterId) {
        viewModel.load(chapterId)
    }

    BackHandler(onBack = onBack)

    val listState = rememberLazyListState()
    LaunchedEffect(state.pages, state.restoredPosition) {
        if (state.pages.isNotEmpty()) {
            listState.scrollToItem(state.restorePosition)
        }
    }
    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { viewModel.onPageVisible(it) }
    }

    // Tam ekran sistem çubukları
    val view = LocalView.current
    DisposableEffect(state.fullscreen) {
        val window = (view.context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        if (state.fullscreen) {
            controller?.hide(WindowInsetsCompat.Type.systemBars())
            controller?.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }
    Scaffold(
        modifier = modifier.fillMaxSize(),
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
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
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
                    detectTapGestures(onTap = {
                        viewModel.toggleToolbar()
                        viewModel.toggleFullscreen()
                    })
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

@Composable
private fun ZoomablePage(
    page: ReaderPage,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current

    BoxWithConstraints(modifier = modifier) {
        val widthPx = with(density) { maxWidth.toPx().toInt().coerceAtLeast(1) }

        var scale by remember(page.path) { mutableFloatStateOf(1f) }
        var retryKey by remember(page.path) { mutableIntStateOf(0) }

        val request = remember(page.path, retryKey, widthPx) {
            ImageRequest.Builder(context)
                .data(File(page.path))
                // Downsampling: genişliğe göre boyutlandır; OOM olmasın.
                .size(widthPx, Int.MAX_VALUE)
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
                    detectTransformGestures { _, _, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 5f)
                    }
                }
                .pointerInput(page.path) {
                    detectTapGestures(onDoubleTap = {
                        scale = if (scale > 1f) 1f else 2f
                    })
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


