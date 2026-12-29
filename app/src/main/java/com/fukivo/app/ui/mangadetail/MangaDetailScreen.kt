@file:OptIn(ExperimentalLayoutApi::class)

package com.fukivo.app.ui.mangadetail

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.fukivo.app.domain.download.DownloadPhase
import com.fukivo.app.domain.download.DownloadState
import com.fukivo.app.extension.HostEnvironment
import com.fukivo.app.extension.cloudflare.CloudflareActivity
import com.fukivo.app.ui.library.CategoryPickerDialog
import com.fukivo.app.ui.library.FolderPickerDialog
import com.fukivo.app.ui.reader.StreamChapterRequest
import com.fukivo.app.ui.sourcebrowse.SourceBrowseError
import kotlinx.coroutines.launch
import okhttp3.Headers
import androidx.compose.ui.res.stringResource
import com.fukivo.app.R

/**
 * Seri detay ekrani: kapak/bilgi karti, bolum listesi, siralama/secim,
 * reaktif "Indirildi" rozetleri ve secili bolumleri mevcut indirme hattina
 * ekleme.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun MangaDetailScreen(
    onBack: () -> Unit,
    onOpenReader: (Long) -> Unit,
    onOpenStream: (StreamChapterRequest) -> Unit = {},
    modifier: Modifier = Modifier,
    viewModel: MangaDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val imageLoader by viewModel.imageLoader.collectAsStateWithLifecycle()
    val coverHeaders by viewModel.coverHeaders.collectAsStateWithLifecycle()
    val folders by viewModel.folders.collectAsStateWithLifecycle()
    val libraryCategories by viewModel.libraryCategories.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var showFolderPicker by remember { mutableStateOf(false) }
    var showCategoryPicker by remember { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { message -> snackbarHostState.showSnackbar(message) }
    }

    val manualVerifyLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) viewModel.retry()
    }

    val cloudflareUnavailableMessage = stringResource(R.string.mangadetail_browser_verification_cannot_be_opened_for_this_s)
    val launchManualVerification: () -> Unit = {
        val url = viewModel.manualVerificationUrl()
        if (url == null) {
            scope.launch {
                snackbarHostState.showSnackbar(cloudflareUnavailableMessage)
            }
        } else {
            manualVerifyLauncher.launch(
                Intent(context, CloudflareActivity::class.java).apply {
                    putExtra(CloudflareActivity.EXTRA_URL, url)
                    putExtra(CloudflareActivity.EXTRA_USER_AGENT, HostEnvironment.webViewUserAgent)
                },
            )
        }
    }

    val suggestedFolderId = remember(folders, state.title) {
        folders.firstOrNull { folder ->
            folder.parentId == null &&
                folder.name.equals(state.title.trim(), ignoreCase = true)
        }?.id
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = state.title.ifBlank { stringResource(R.string.mangadetail_series) },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.mangadetail_back),
                        )
                    }
                },
            )
        },
        bottomBar = {
            if (state.status == MangaDetailStatus.READY) {
                DownloadBar(
                    selectedCount = state.selectedUrls.size,
                    canDownload = state.canDownload,
                    enabled = state.canDownload && state.selectedUrls.isNotEmpty(),
                    onDownload = { showFolderPicker = true },
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        when (state.status) {
            MangaDetailStatus.LOADING -> DetailLoading(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )

            MangaDetailStatus.NOT_FOUND -> DetailMessage(
                message = stringResource(R.string.mangadetail_series_not_found),
                onBack = onBack,
                onRetry = viewModel::retry,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )

            MangaDetailStatus.ERROR -> DetailError(
                error = state.error,
                onBack = onBack,
                onRetry = viewModel::retry,
                onVerify = launchManualVerification,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            )

            MangaDetailStatus.READY -> DetailContent(
                state = state,
                imageLoader = imageLoader,
                coverHeaders = coverHeaders,
                isTracked = state.isTracked,
                onAddToLibrary = { showCategoryPicker = true },
                onRemoveFromLibrary = viewModel::removeFromLibrary,
                onMarkRead = { viewModel.markSelectedRead(true) },
                onMarkUnread = { viewModel.markSelectedRead(false) },
                onMarkAboveRead = viewModel::markAboveSelectionRead,
                onMarkAllRead = viewModel::markAllRead,
                onMarkChapterRead = viewModel::markChapterRead,
                onToggleSort = viewModel::toggleSort,
                onToggleScanlator = viewModel::toggleScanlator,
                onClearScanlatorFilter = viewModel::clearScanlatorFilter,
                onSelectAll = viewModel::selectAll,
                onSelectUndownloaded = viewModel::selectUndownloaded,
                onClearSelection = viewModel::clearSelection,
                onToggleSelection = viewModel::toggleSelection,
                onOpenStream = { absoluteUrl ->
                    viewModel.openStream(absoluteUrl)?.let(onOpenStream)
                },
                onOpenReader = onOpenReader,
                onCancelDownload = viewModel::cancelDownload,
                onRetryFailed = viewModel::retryFailed,
                onSaveWithoutFailures = viewModel::saveWithoutFailures,
                onDismissDownload = viewModel::dismissDownload,
                modifier = Modifier.padding(innerPadding),
            )
        }
    }

    if (showCategoryPicker) {
        CategoryPickerDialog(
            categories = libraryCategories,
            initialSelection = emptySet(),
            onDismiss = { showCategoryPicker = false },
            onConfirm = { ids ->
                showCategoryPicker = false
                viewModel.addToLibrary(ids)
            },
        )
    }

    if (showFolderPicker) {
        FolderPickerDialog(
            allFolders = folders,
            excludedIds = emptySet(),
            initialTargetId = suggestedFolderId,
            onDismiss = { showFolderPicker = false },
            onConfirm = { folderId ->
                showFolderPicker = false
                viewModel.download(folderId)
            },
            title = stringResource(R.string.mangadetail_download_folder),
            targetLabel = stringResource(R.string.mangadetail_target_folder),
            confirmLabel = stringResource(R.string.mangadetail_download),
            onCreateFolder = { name, onCreated -> viewModel.createFolder(name, onCreated) },
            newFolderDefaultName = state.title,
        )
    }
}

@Composable
private fun DetailLoading(modifier: Modifier = Modifier) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.mangadetail_loading_series), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun DetailMessage(
    message: String,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(24.dp),
        ) {
            Text(message, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onBack) { Text(stringResource(R.string.mangadetail_back)) }
                Button(onClick = onRetry) { Text(stringResource(R.string.mangadetail_retry)) }
            }
        }
    }
}

@Composable
private fun DetailError(
    error: SourceBrowseError?,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onVerify: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = error?.message ?: stringResource(R.string.mangadetail_could_not_load_series),
                style = MaterialTheme.typography.titleMedium,
            )
            if (error?.isCloudflare == true) {
                Text(
                    text = stringResource(R.string.mangadetail_the_site_requires_verification_verify_in_the_bro),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onBack) { Text(stringResource(R.string.mangadetail_back)) }
                Button(onClick = onRetry) { Text(stringResource(R.string.mangadetail_retry)) }
                if (error?.isCloudflare == true) {
                    OutlinedButton(onClick = onVerify) { Text(stringResource(R.string.mangadetail_verify_in_browser)) }
                }
            }
        }
    }
}

@Composable
private fun DetailContent(
    state: MangaDetailState,
    imageLoader: ImageLoader?,
    coverHeaders: Headers,
    isTracked: Boolean,
    onAddToLibrary: () -> Unit,
    onRemoveFromLibrary: () -> Unit,
    onMarkRead: () -> Unit,
    onMarkUnread: () -> Unit,
    onMarkAboveRead: () -> Unit,
    onMarkAllRead: (Boolean) -> Unit,
    onMarkChapterRead: (String) -> Unit,
    onToggleSort: () -> Unit,
    onToggleScanlator: (String) -> Unit,
    onClearScanlatorFilter: () -> Unit,
    onSelectAll: () -> Unit,
    onSelectUndownloaded: () -> Unit,
    onClearSelection: () -> Unit,
    onToggleSelection: (String) -> Unit,
    onOpenStream: (String) -> Unit,
    onOpenReader: (Long) -> Unit,
    onCancelDownload: () -> Unit,
    onRetryFailed: () -> Unit,
    onSaveWithoutFailures: () -> Unit,
    onDismissDownload: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val visible = visibleChapters(state)
    val scanlatorFilterOptions = scanlatorOptions(state.chapters)

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 12.dp),
    ) {
        item(key = "detail-header") {
            HeaderCard(
                info = state.info,
                fallbackTitle = state.title,
                imageLoader = imageLoader,
                headers = coverHeaders,
                isTracked = isTracked,
                onAddToLibrary = onAddToLibrary,
                onRemoveFromLibrary = onRemoveFromLibrary,
            )
        }

        state.download?.let { download ->
            item(key = "detail-download") {
                DownloadCard(
                    download = download,
                    onCancel = onCancelDownload,
                    onRetryFailed = onRetryFailed,
                    onSaveWithoutFailures = onSaveWithoutFailures,
                    onDismiss = onDismissDownload,
                )
            }
        }

        item(key = "detail-toolbar") {
            ChapterToolbar(
                selectedCount = state.selectedUrls.size,
                totalCount = state.chapters.size,
                visibleCount = visible.size,
                sortDescending = state.sortDescending,
                isTracked = isTracked,
                scanlatorFilterOptions = scanlatorFilterOptions,
                selectedScanlators = state.selectedScanlators,
                onToggleSort = onToggleSort,
                onToggleScanlator = onToggleScanlator,
                onClearScanlatorFilter = onClearScanlatorFilter,
                onSelectAll = onSelectAll,
                onSelectUndownloaded = onSelectUndownloaded,
                onClearSelection = onClearSelection,
                onMarkRead = onMarkRead,
                onMarkUnread = onMarkUnread,
                onMarkAboveRead = onMarkAboveRead,
                onMarkAllRead = onMarkAllRead,
            )
        }

        when {
            state.chapters.isEmpty() -> {
                item(key = "detail-empty") {
                    Text(
                        text = stringResource(R.string.mangadetail_no_chapters_found),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(24.dp),
                    )
                }
            }

            visible.isEmpty() -> {
                item(key = "detail-filter-empty") {
                    Text(
                        text = stringResource(R.string.mangadetail_no_chapters_match_this_filter),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(24.dp),
                    )
                }
            }

            else -> {
                itemsIndexed(
                    items = visible,
                    key = { index, chapter -> "$index-${chapter.absoluteUrl}" },
                ) { _, chapter ->
                    val downloadedId = chapter.downloadedChapterId
                    val sourceInstalled = state.sourceId.isNotBlank() && state.sourceId in state.installedPackageNames
                    val canOpenStream = downloadedId == null &&
                        state.sourceScanReady &&
                        sourceInstalled &&
                        state.canDownload
                    ChapterRow(
                        chapter = chapter,
                        selected = chapter.absoluteUrl in state.selectedUrls,
                        progress = state.streamProgress[
                            DownloadedKey(sourceId = state.sourceId, chapterUrl = chapter.absoluteUrl),
                        ],
                        onClick = {
                            if (downloadedId != null) {
                                // Indirilen bölüm kaynak kurulu olmasa da local Reader acilir.
                                onMarkChapterRead(chapter.absoluteUrl)
                                onOpenReader(downloadedId)
                            } else if (canOpenStream) {
                                onOpenStream(chapter.absoluteUrl)
                            }
                        },
                        onToggle = { onToggleSelection(chapter.absoluteUrl) },
                    )
                }
            }
        }
    }
}

@Composable
private fun HeaderCard(
    info: MangaInfoUi,
    fallbackTitle: String,
    imageLoader: ImageLoader?,
    headers: Headers,
    isTracked: Boolean,
    onAddToLibrary: () -> Unit,
    onRemoveFromLibrary: () -> Unit,
) {
    val context = LocalContext.current
    var descriptionExpanded by rememberSaveable { mutableStateOf(false) }
    var genresExpanded by rememberSaveable { mutableStateOf(false) }
    val description = info.description

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(12.dp),
    ) {
        Row(modifier = Modifier.padding(12.dp)) {
            Box(
                modifier = Modifier
                    .width(110.dp)
                    .height(156.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                val thumbnail = info.thumbnailUrl
                if (thumbnail != null) {
                    val request = remember(thumbnail, headers) {
                        ImageRequest.Builder(context)
                            .data(thumbnail)
                            .headers(headers)
                            .crossfade(true)
                            .build()
                    }
                    if (imageLoader != null) {
                        AsyncImage(
                            model = request,
                            contentDescription = info.title.ifBlank { fallbackTitle },
                            imageLoader = imageLoader,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        AsyncImage(
                            model = request,
                            contentDescription = info.title.ifBlank { fallbackTitle },
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                } else {
                    Text(
                        text = (info.title.ifBlank { fallbackTitle }).take(1).uppercase(),
                        style = MaterialTheme.typography.headlineMedium,
                    )
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = info.title.ifBlank { fallbackTitle },
                    style = MaterialTheme.typography.titleLarge,
                )
                info.author?.let { author ->
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.mangadetail_author, author),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                info.artist?.let { artist ->
                    Text(
                        text = stringResource(R.string.mangadetail_artist, artist),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = info.statusLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(4.dp))
                TextButton(
                    onClick = if (isTracked) onRemoveFromLibrary else onAddToLibrary,
                ) {
                    Text(if (isTracked) stringResource(R.string.mangadetail_untrack) else stringResource(R.string.mangadetail_add_to_library))
                }
            }
        }

        if (!info.genres.isEmpty()) {
            CollapsibleGenreTags(
                genres = info.genres,
                expanded = genresExpanded,
                onToggle = { genresExpanded = !genresExpanded },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .animateContentSize(),
            )
        }

        if (!description.isNullOrBlank()) {
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = if (descriptionExpanded) Int.MAX_VALUE else 4,
                    overflow = TextOverflow.Ellipsis,
                )
                TextButton(onClick = { descriptionExpanded = !descriptionExpanded }) {
                    Text(if (descriptionExpanded) stringResource(R.string.mangadetail_show_less) else stringResource(R.string.mangadetail_read_more))
                }
            }
        }
    }
}

@Composable
private fun CollapsibleGenreTags(
    genres: List<String>,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val showLessLabel = stringResource(R.string.mangadetail_show_less)
    val moreCountFormat = stringResource(R.string.mangadetail_more_count)
    SubcomposeLayout(modifier = modifier) { constraints ->
        val maxWidth = constraints.maxWidth
        val horizontalSpacing = 8.dp.roundToPx()
        val verticalSpacing = 4.dp.roundToPx()

        val tagPlaceables = genres.mapIndexed { index, genre ->
            subcompose("genre_$index") {
                AssistChip(
                    onClick = {},
                    label = { Text(genre) },
                )
            }.first().measure(Constraints(maxWidth = maxWidth))
        }
        val rows = assignTagRows(
            itemWidthsPx = tagPlaceables.map { it.width },
            availableWidthPx = maxWidth,
            spacingPx = horizontalSpacing,
        )
        val hiddenCount = rows.count { it >= 2 }
        val showToggle = hiddenCount > 0
        val togglePlaceable = if (showToggle) {
            subcompose("genre_toggle") {
                AssistChip(
                    onClick = onToggle,
                    label = {
                        Text(
                            if (expanded) {
                                showLessLabel
                            } else {
                                moreCountFormat.format(hiddenCount)
                            },
                        )
                    },
                )
            }.first().measure(Constraints(maxWidth = maxWidth))
        } else {
            null
        }

        val visibleIndices = if (expanded) {
            genres.indices.toList()
        } else {
            genres.indices.filter { rows[it] < 2 }
        }
        val lastRow = visibleIndices.maxOfOrNull { rows[it] } ?: -1
        val rowHeights = HashMap<Int, Int>()
        visibleIndices.forEach { index ->
            val row = rows[index]
            rowHeights[row] = maxOf(rowHeights[row] ?: 0, tagPlaceables[index].height)
        }
        val rowTops = HashMap<Int, Int>()
        var totalHeight = 0
        for (row in 0..lastRow) {
            rowTops[row] = totalHeight
            totalHeight += rowHeights[row] ?: 0
            if (row < lastRow) totalHeight += verticalSpacing
        }
        var toggleTop = totalHeight
        if (togglePlaceable != null) {
            if (visibleIndices.isNotEmpty()) toggleTop += verticalSpacing
            totalHeight = toggleTop + togglePlaceable.height
        }

        layout(maxWidth, totalHeight) {
            val rowCursor = HashMap<Int, Int>()
            visibleIndices.forEach { index ->
                val row = rows[index]
                val placeable = tagPlaceables[index]
                val x = rowCursor[row] ?: 0
                placeable.placeRelative(x, rowTops[row] ?: 0)
                rowCursor[row] = x + placeable.width + horizontalSpacing
            }
            togglePlaceable?.placeRelative(0, toggleTop)
        }
    }
}

@Composable
private fun ChapterToolbar(
    selectedCount: Int,
    totalCount: Int,
    visibleCount: Int,
    sortDescending: Boolean,
    isTracked: Boolean,
    scanlatorFilterOptions: List<ScanlatorOption>,
    selectedScanlators: Set<String>,
    onToggleSort: () -> Unit,
    onToggleScanlator: (String) -> Unit,
    onClearScanlatorFilter: () -> Unit,
    onSelectAll: () -> Unit,
    onSelectUndownloaded: () -> Unit,
    onClearSelection: () -> Unit,
    onMarkRead: () -> Unit,
    onMarkUnread: () -> Unit,
    onMarkAboveRead: () -> Unit,
    onMarkAllRead: (Boolean) -> Unit,
) {
    val countText = if (visibleCount == totalCount) {
        stringResource(R.string.mangadetail_chapter_count, totalCount)
    } else {
        stringResource(R.string.mangadetail_chapter_visible_count, visibleCount, totalCount)
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = countText,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            TextButton(onClick = onToggleSort) {
                Text(
                    text = if (sortDescending) stringResource(R.string.mangadetail_chapter_newest_first) else stringResource(R.string.mangadetail_chapter_oldest_first),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(onClick = onSelectAll) {
                Text(
                    text = stringResource(R.string.mangadetail_select_all),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(onClick = onSelectUndownloaded) {
                Text(
                    text = stringResource(R.string.mangadetail_select_undownloaded),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(onClick = onClearSelection) {
                Text(
                    text = stringResource(R.string.mangadetail_clear_selection),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        if (isTracked) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (selectedCount > 0) {
                    TextButton(onClick = onMarkRead) {
                        Text(
                            text = stringResource(R.string.mangadetail_mark_selected_as_read),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    TextButton(onClick = onMarkUnread) {
                        Text(
                            text = stringResource(R.string.mangadetail_mark_as_unread),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    TextButton(onClick = onMarkAboveRead) {
                        Text(
                            text = stringResource(R.string.mangadetail_mark_above_as_read),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    TextButton(onClick = { onMarkAllRead(true) }) {
                        Text(
                            text = stringResource(R.string.mangadetail_mark_all_as_read),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    TextButton(onClick = { onMarkAllRead(false) }) {
                        Text(
                            text = stringResource(R.string.mangadetail_mark_all_as_unread),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        if (scanlatorFilterOptions.size >= 2) {
            Text(
                text = stringResource(R.string.mangadetail_scanlator_translation_group),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp),
            )
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "scanlator-all") {
                    FilterChip(
                        selected = selectedScanlators.isEmpty(),
                        onClick = onClearScanlatorFilter,
                        label = { Text(stringResource(R.string.mangadetail_all)) },
                    )
                }
                items(scanlatorFilterOptions, key = { it.key }) { option ->
                    FilterChip(
                        selected = option.key in selectedScanlators,
                        onClick = { onToggleScanlator(option.key) },
                        label = {
                            Text(
                                stringResource(
                                    R.string.mangadetail_scanlator_option,
                                    option.label,
                                    option.count,
                                ),
                            )
                        },
                    )
                }
            }
        }

        if (selectedCount > 0) {
            Text(
                text = stringResource(R.string.mangadetail_selected_chapters, selectedCount),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }
        HorizontalDivider(modifier = Modifier.padding(top = 4.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChapterRow(
    chapter: ChapterUi,
    selected: Boolean,
    progress: com.fukivo.app.domain.reader.StreamProgress?,
    onClick: () -> Unit,
    onToggle: () -> Unit,
) {
    val downloaded = chapter.downloadedChapterId != null
    val dateText = chapterDateText(chapter.dateUpload)
    val readLabel = stringResource(R.string.mangadetail_read)
    val progressText = buildList {
        if (progress != null && progress.pageCount > 0) {
            val current = (progress.lastPageIndex + 1).coerceIn(1, progress.pageCount)
            add("$current / ${progress.pageCount}")
        }
        if (progress?.completed == true) add(readLabel)
    }.joinToString(" · ")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onToggle)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = selected, onCheckedChange = { onToggle() })
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = chapter.name,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val details = buildList {
                dateText?.let { add(it) }
                chapter.scanlator?.let { add(it) }
                if (progressText.isNotBlank()) add(progressText)
            }
            if (details.isNotEmpty()) {
                Text(
                    text = details.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (downloaded) {
            Spacer(Modifier.width(8.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
            ) {
                Text(
                    text = stringResource(R.string.mangadetail_downloaded),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun DownloadBar(
    selectedCount: Int,
    canDownload: Boolean,
    enabled: Boolean,
    onDownload: () -> Unit,
) {
    Surface(tonalElevation = 3.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = when {
                    !canDownload -> stringResource(R.string.mangadetail_this_source_does_not_support_downloads)
                    selectedCount > 0 -> stringResource(R.string.mangadetail_selected_chapters, selectedCount)
                    else -> stringResource(R.string.mangadetail_select_chapters_to_download)
                },
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Button(onClick = onDownload, enabled = enabled) {
                Text(stringResource(R.string.mangadetail_download))
            }
        }
    }
}

@Composable
private fun DownloadCard(
    download: DownloadState,
    onCancel: () -> Unit,
    onRetryFailed: () -> Unit,
    onSaveWithoutFailures: () -> Unit,
    onDismiss: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
        ),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when (download.phase) {
                DownloadPhase.PREPARING,
                DownloadPhase.DOWNLOADING,
                DownloadPhase.SAVING -> {
                    Text(
                        text = stringResource(
                            R.string.mangadetail_download_progress,
                            download.chapterName,
                            download.completed + download.failed,
                            download.total,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    LinearProgressIndicator(
                        progress = { download.progressPercent / 100f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = stringResource(
                            R.string.mangadetail_download_counts,
                            download.completed,
                            download.failed,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    TextButton(onClick = onCancel) { Text(stringResource(R.string.mangadetail_cancel)) }
                }

                DownloadPhase.PARTIAL -> {
                    Text(
                        text = stringResource(R.string.mangadetail_download_partial, download.failed),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Button(onClick = onRetryFailed) {
                            Text(
                                text = stringResource(R.string.mangadetail_retry_failed),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        OutlinedButton(onClick = onSaveWithoutFailures) {
                            Text(
                                text = stringResource(R.string.mangadetail_save_without_failures),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    TextButton(onClick = onCancel) { Text(stringResource(R.string.mangadetail_cancel)) }
                }

                DownloadPhase.DONE -> {
                    Text(
                        text = stringResource(R.string.mangadetail_download_saved, download.savedPageCount),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.mangadetail_close)) }
                }

                DownloadPhase.FAILED,
                DownloadPhase.CANCELLED -> {
                    Text(
                        text = download.message ?: stringResource(R.string.mangadetail_download_could_not_be_completed),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.mangadetail_close)) }
                }

                DownloadPhase.IDLE -> Unit
            }
        }
    }
}
