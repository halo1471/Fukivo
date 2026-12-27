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

    val launchManualVerification: () -> Unit = {
        val url = viewModel.manualVerificationUrl()
        if (url == null) {
            scope.launch {
                snackbarHostState.showSnackbar("Bu kaynakta tarayıcı doğrulaması açılamıyor.")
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
                        text = state.title.ifBlank { "Seri" },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Geri",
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
                message = "Seri bulunamadı.",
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
            title = "İndirme klasörü",
            targetLabel = "Hedef klasör",
            confirmLabel = "İndir",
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
            Text("Seri yükleniyor…", style = MaterialTheme.typography.bodyMedium)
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
                OutlinedButton(onClick = onBack) { Text("Geri") }
                Button(onClick = onRetry) { Text("Tekrar dene") }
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
                text = error?.message ?: "Seri yüklenemedi.",
                style = MaterialTheme.typography.titleMedium,
            )
            if (error?.isCloudflare == true) {
                Text(
                    text = "Site doğrulama istiyor. Tarayıcıda doğrulayıp tekrar deneyin.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onBack) { Text("Geri") }
                Button(onClick = onRetry) { Text("Tekrar dene") }
                if (error?.isCloudflare == true) {
                    OutlinedButton(onClick = onVerify) { Text("Tarayıcıda doğrula") }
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
                        text = "Bölüm bulunamadı.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(24.dp),
                    )
                }
            }

            visible.isEmpty() -> {
                item(key = "detail-filter-empty") {
                    Text(
                        text = "Bu filtrede bölüm yok.",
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
                        text = "Yazar: $author",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                info.artist?.let { artist ->
                    Text(
                        text = "Çizer: $artist",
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
                    Text(if (isTracked) "Takibi bırak" else "Kütüphaneye ekle")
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
                    Text(if (descriptionExpanded) "Daha az göster" else "Devamını oku")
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
                    label = { Text(if (expanded) "Daha az göster" else "+$hiddenCount daha") },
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
        "$totalCount bölüm"
    } else {
        "$visibleCount / $totalCount bölüm"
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
                    text = if (sortDescending) "Bölüm: büyükten küçüğe" else "Bölüm: küçükten büyüğe",
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(onClick = onSelectAll) {
                Text(
                    text = "Tümünü seç",
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(onClick = onSelectUndownloaded) {
                Text(
                    text = "İndirilmemişleri seç",
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(onClick = onClearSelection) {
                Text(
                    text = "Seçimi temizle",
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
                            text = "Seçilenleri okundu say",
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    TextButton(onClick = onMarkUnread) {
                        Text(
                            text = "Okunmadı say",
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    TextButton(onClick = onMarkAboveRead) {
                        Text(
                            text = "Yukarıdakileri okundu say",
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    TextButton(onClick = { onMarkAllRead(true) }) {
                        Text(
                            text = "Tümünü okundu say",
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    TextButton(onClick = { onMarkAllRead(false) }) {
                        Text(
                            text = "Tümünü okunmadı say",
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
                text = "Fansub / Çeviri grubu",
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
                        label = { Text("Tümü") },
                    )
                }
                items(scanlatorFilterOptions, key = { it.key }) { option ->
                    FilterChip(
                        selected = option.key in selectedScanlators,
                        onClick = { onToggleScanlator(option.key) },
                        label = { Text("${option.label} (${option.count})") },
                    )
                }
            }
        }

        if (selectedCount > 0) {
            Text(
                text = "$selectedCount bölüm seçildi",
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
    val progressText = buildList {
        if (progress != null && progress.pageCount > 0) {
            val current = (progress.lastPageIndex + 1).coerceIn(1, progress.pageCount)
            add("$current / ${progress.pageCount}")
        }
        if (progress?.completed == true) add("Okundu")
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
                    text = "İndirildi",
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
                    !canDownload -> "Bu kaynak indirmeyi desteklemiyor."
                    selectedCount > 0 -> "$selectedCount bölüm seçildi"
                    else -> "İndirmek için bölüm seçin"
                },
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Button(onClick = onDownload, enabled = enabled) {
                Text("İndir")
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
                        text = "${download.chapterName}: ${download.completed + download.failed}/${download.total}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    LinearProgressIndicator(
                        progress = { download.progressPercent / 100f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = "Başarılı: ${download.completed} · Hatalı: ${download.failed}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    TextButton(onClick = onCancel) { Text("İptal") }
                }

                DownloadPhase.PARTIAL -> {
                    Text(
                        text = "${download.failed} sayfa indirilemedi. Ne yapmak istersiniz?",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Button(onClick = onRetryFailed) {
                            Text(
                                text = "Hatalıları tekrar dene",
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        OutlinedButton(onClick = onSaveWithoutFailures) {
                            Text(
                                text = "Hatalılar olmadan kaydet",
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    TextButton(onClick = onCancel) { Text("İptal") }
                }

                DownloadPhase.DONE -> {
                    Text(
                        text = "Kaydedildi: ${download.savedPageCount} sayfa",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(onClick = onDismiss) { Text("Kapat") }
                }

                DownloadPhase.FAILED,
                DownloadPhase.CANCELLED -> {
                    Text(
                        text = download.message ?: "İndirme tamamlanamadı.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(onClick = onDismiss) { Text("Kapat") }
                }

                DownloadPhase.IDLE -> Unit
            }
        }
    }
}
