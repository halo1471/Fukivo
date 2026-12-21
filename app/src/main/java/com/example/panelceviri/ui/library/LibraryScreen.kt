@file:OptIn(ExperimentalFoundationApi::class)

package com.example.panelceviri.ui.library

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.panelceviri.R
import com.example.panelceviri.data.analysis.KoharuProgress
import com.example.panelceviri.data.analysis.TranslationQueueEntry
import com.example.panelceviri.data.analysis.koharuPercent
import com.example.panelceviri.data.archive.ArchiveExportSelection
import com.example.panelceviri.domain.library.LibraryNaming
import com.example.panelceviri.domain.library.LibraryTree
import com.example.panelceviri.domain.model.Chapter
import com.example.panelceviri.domain.model.Folder

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsLibraryScreen(
    modifier: Modifier = Modifier,
    viewModel: LibraryViewModel = hiltViewModel(),
    onOpenChapter: (Long, Boolean) -> Unit = { _, _ -> },
    downloadBadgeCount: Int = 0,
    onOpenDownloads: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val koharuBridgeEnabled by viewModel.koharuBridgeEnabled.collectAsStateWithLifecycle()
    val activeKoharu by viewModel.koharuProgress.collectAsStateWithLifecycle()
    val archiveViewModel: ArchiveViewModel = hiltViewModel()
    val archiveState by archiveViewModel.state.collectAsStateWithLifecycle()
    val archiveShareIntent by archiveViewModel.shareIntent.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val genericError = stringResource(R.string.library_error_generic)
    val invalidMoveError = stringResource(R.string.library_error_invalid_move)
    val alreadyQueuedError = stringResource(R.string.library_error_already_queued)
    val bulkScanSummaryText = stringResource(R.string.library_bulk_scan_summary)
    val bulkTranslateSummaryText = stringResource(R.string.library_bulk_translate_summary)

    var showCreateFolder by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<Folder?>(null) }
    var moveTargetIds by remember { mutableStateOf<Set<Long>?>(null) }
    var deleteTargetIds by remember { mutableStateOf<Set<Long>?>(null) }
    var chapterRenameTarget by remember { mutableStateOf<Chapter?>(null) }
    var chapterMoveTarget by remember { mutableStateOf<Chapter?>(null) }
    var chapterMoveTargets by remember { mutableStateOf<Set<Long>?>(null) }
    var chapterDeleteTarget by remember { mutableStateOf<Chapter?>(null) }
    var chapterBulkDeleteOpen by remember { mutableStateOf(false) }
    var chapterBulkClearTranslationsOpen by remember { mutableStateOf(false) }
    var chapterBulkClearDetectionOpen by remember { mutableStateOf(false) }
    var exportTarget by remember { mutableStateOf<ArchiveExportTarget?>(null) }
    var pendingExport by remember { mutableStateOf<PendingArchiveExport?>(null) }
    var exportDestination by remember { mutableStateOf<PendingArchiveExport?>(null) }
    var importSourceOpen by remember { mutableStateOf(false) }
    var koharuChapter by remember { mutableStateOf<Chapter?>(null) }

    // SAF: MIME `application/octet-stream` seçilir; Android dosya adına `.zip` eklemez.
    val createArchiveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        val pending = pendingExport
        pendingExport = null
        if (uri != null && pending != null) {
            archiveViewModel.export(
                target = uri,
                selection = pending.target.selection,
                format = pending.format,
                suggestedName = pending.fileName,
            )
        }
    }
    val openArchiveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            archiveViewModel.importArchives(uris, state.currentFolderId)
        }
    }
    val openFolderTreeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            archiveViewModel.importFolder(uri, state.currentFolderId)
        }
    }
    // Google Drive içe aktarma: Drive seçicisi, yoksa standart belge seçici.
    val driveImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val uris = com.example.panelceviri.data.files.DriveTransferHelper.extractUris(result.data)
        if (uris.isNotEmpty()) {
            archiveViewModel.importArchives(uris, state.currentFolderId)
        }
    }
    // Drive'a gönderme intent'i hazır olunca başlat (ActivityNotFoundException korumalı).
    LaunchedEffect(archiveShareIntent) {
        val intent = archiveShareIntent ?: return@LaunchedEffect
        runCatching { context.startActivity(intent) }
        archiveViewModel.consumeShareIntent()
    }

    LaunchedEffect(archiveState.message, archiveState.error) {
        val text = archiveState.error ?: archiveState.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(text)
        archiveViewModel.clearTransient()
    }

    LaunchedEffect(state.notice) {
        val notice = state.notice ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(
            when (notice) {
                LibraryNotice.InvalidMove -> invalidMoveError
                LibraryNotice.AlreadyQueued -> alreadyQueuedError
                LibraryNotice.OperationFailed -> genericError
                is LibraryNotice.BulkScanSummary ->
                    bulkScanSummaryText.format(notice.queued, notice.skipped)
                is LibraryNotice.BulkTranslateSummary ->
                    bulkTranslateSummaryText.format(notice.queued, notice.skipped)
                is LibraryNotice.SmartStitchSummary ->
                    if (notice.pages > 0) {
                        "Akıllı dilimleme: ${notice.pages} güvenli sayfa oluşturuldu."
                    } else {
                        "Akıllı dilimleme uygulanmadı (webtoon değil veya ayar kapalı)."
                    }
                is LibraryNotice.KoharuResult -> notice.message
                is LibraryNotice.WorkCancelled ->
                    if (notice.total > 0) {
                        "İptal edildi (${notice.completed}/${notice.total} sayfa kaydedildi)"
                    } else {
                        "İptal edildi"
                    }
                is LibraryNotice.WorkPaused ->
                    if (notice.total > 0) {
                        "Duraklatıldı (${notice.completed}/${notice.total} sayfa kaydedildi)"
                    } else {
                        "Duraklatıldı"
                    }
            },
        )
        viewModel.clearNotice()
    }

    BackHandler(
        enabled = state.isSelectionMode || state.currentFolderId != null,
    ) {
        when {
            state.isChapterSelectionMode -> viewModel.clearChapterSelection()
            state.isFolderSelectionMode -> viewModel.clearSelection()
            else -> viewModel.openFolder(state.currentParentId)
        }
    }

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            when {
                state.isChapterSelectionMode -> TopAppBar(
                    windowInsets = WindowInsets(0, 0, 0, 0),
                    title = {
                        Text(
                            stringResource(
                                R.string.library_selected_count,
                                state.selectedChapterIds.size,
                            ),
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = viewModel::clearChapterSelection) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.library_close),
                            )
                        }
                    },
                    actions = {
                        TextButton(onClick = viewModel::toggleSelectAllChapters) {
                            Text(if (state.allChaptersSelected) "Kaldır" else "Tümünü seç")
                        }
                    },
                )

                state.isFolderSelectionMode -> TopAppBar(
                    windowInsets = WindowInsets(0, 0, 0, 0),
                    title = {
                        Text(
                            stringResource(
                                R.string.library_selected_count,
                                state.selectedFolderIds.size,
                            ),
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = viewModel::clearSelection) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.library_close),
                            )
                        }
                    },
                    actions = {
                        TextButton(
                            onClick = {
                                moveTargetIds = state.selectedFolderIds.toSet()
                            },
                        ) {
                            Text(stringResource(R.string.library_move))
                        }
                        TextButton(
                            onClick = {
                                deleteTargetIds = state.selectedFolderIds.toSet()
                            },
                        ) {
                            Text(
                                text = stringResource(R.string.library_delete),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    },
                )

                else -> TopAppBar(
                    windowInsets = WindowInsets(0, 0, 0, 0),
                    title = {
                        Breadcrumb(
                            breadcrumb = state.breadcrumb,
                            onNavigate = viewModel::openFolder,
                        )
                    },
                    actions = {
                        TextButton(onClick = { importSourceOpen = true }) {
                            Text(stringResource(R.string.archive_import))
                        }
                        DownloadsBadgeIcon(count = downloadBadgeCount, onClick = onOpenDownloads)
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                )
            }
        },
        floatingActionButton = {
            if (!state.isSelectionMode) {
                ExtendedFloatingActionButton(
                    onClick = { showCreateFolder = true },
                    icon = {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = null,
                        )
                    },
                    text = { Text(stringResource(R.string.library_new_folder)) },
                )
            }
        },
    ) { innerPadding ->
        when {
            !state.isLoaded -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }

            state.isEmpty -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.library_empty),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            else -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    if (state.isChapterSelectionMode) {
                        ChapterBulkActionBar(
                            selectedCount = state.selectedChapterIds.size,
                            allSelected = state.allChaptersSelected,
                            onToggleSelectAll = viewModel::toggleSelectAllChapters,
                            onScan = viewModel::bulkScanChapters,
                            onTranslate = viewModel::bulkTranslateChapters,
                            onMove = { chapterMoveTargets = state.selectedChapterIds.toSet() },
                            onDelete = { chapterBulkDeleteOpen = true },
                            onClearTranslations = { chapterBulkClearTranslationsOpen = true },
                            onClearDetection = { chapterBulkClearDetectionOpen = true },
                            onExport = {
                                exportTarget = ArchiveExportTarget(
                                    selection = ArchiveExportSelection.Chapters(
                                        state.selectedChapterIds.toList(),
                                    ),
                                    suggestedBaseName = "Seçili bölümler",
                                )
                            },
                        )
                    }
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(
                            items = state.folders,
                            key = { folder -> "folder-${folder.id}" },
                        ) { folder ->
                            FolderRow(
                                folder = folder,
                                selected = folder.id in state.selectedFolderIds,
                                selectionMode = state.isFolderSelectionMode,
                                onClick = {
                                    if (state.isFolderSelectionMode) {
                                        viewModel.toggleSelection(folder.id)
                                    } else {
                                        viewModel.openFolder(folder.id)
                                    }
                                },
                                onLongClick = { viewModel.toggleSelection(folder.id) },
                                onRename = { renameTarget = folder },
                                onMove = { moveTargetIds = setOf(folder.id) },
                                onDelete = { deleteTargetIds = setOf(folder.id) },
                                onExport = {
                                    exportTarget = ArchiveExportTarget(
                                        selection = ArchiveExportSelection.FolderTree(folder.id),
                                        suggestedBaseName = folder.name,
                                    )
                                },
                            )
                        }

                        if (state.chapters.isNotEmpty()) {
                            item(key = "chapters-header") {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = stringResource(R.string.library_chapters_section),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(top = 8.dp, bottom = 2.dp),
                                    )
                                    TextButton(onClick = viewModel::toggleSelectAllChapters) {
                                        Text(if (state.allChaptersSelected) "Kaldır" else "Tümünü seç")
                                    }
                                }
                            }
                            items(
                                items = state.chapters,
                                key = { chapter -> "chapter-${chapter.id}" },
                            ) { chapter ->
                                ChapterRow(
                                    chapter = chapter,
                                    queueEntry = state.queueEntries[chapter.id],
                                    selected = chapter.id in state.selectedChapterIds,
                                    selectionMode = state.isChapterSelectionMode,
                                    installedPackageNames = state.installedPackageNames,
                                    sourceScanReady = state.sourceScanReady,
                                    onOpenChapter = { cleanRead -> onOpenChapter(chapter.id, cleanRead) },
                                    onLongClick = { viewModel.toggleChapterSelection(chapter.id) },
                                    onToggleSelection = { viewModel.toggleChapterSelection(chapter.id) },
                                    onScanChapter = { viewModel.scanChapter(chapter.id) },
                                    onTranslateChapter = { viewModel.translateChapter(chapter.id) },
                                    onClearChapterTranslation = { viewModel.clearChapterTranslation(chapter.id) },
                                    onClearChapterDetection = { viewModel.clearChapterDetection(chapter.id) },
                                    onCancelChapterWork = { viewModel.cancelChapterWork(chapter.id) },
                                    onPauseChapterWork = { viewModel.pauseChapterWork(chapter.id) },
                                    onResumeChapterWork = { viewModel.resumeChapterWork(chapter.id) },
                                    partialProgress = state.partialProgress[chapter.id],
                                    onSmartStitchChapter = { viewModel.restitchChapter(chapter.id) },
                                    onRename = { chapterRenameTarget = chapter },
                                    onMove = { chapterMoveTarget = chapter },
                                    onDelete = { chapterDeleteTarget = chapter },
                                    koharuBridgeEnabled = koharuBridgeEnabled,
                                    koharuProgress = activeKoharu?.takeIf { it.chapterId == chapter.id },
                                    onPauseKoharu = { viewModel.pauseKoharuPipeline(chapter.id) },
                                    onResumeKoharu = { viewModel.resumeKoharuPipeline(chapter.id) },
                                    onCancelKoharu = { viewModel.cancelKoharuPipeline(chapter.id) },
                                    onOpenKoharuBridge = {
                                        koharuChapter = chapter
                                        viewModel.openKoharuBridgeSheet(chapter.id)
                                    },
                                    onExport = {
                                        exportTarget = ArchiveExportTarget(
                                            selection = ArchiveExportSelection.Chapters(
                                                listOf(chapter.id),
                                            ),
                                            suggestedBaseName = chapter.title,
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateFolder) {
        FolderNameDialog(
            title = stringResource(R.string.library_new_folder),
            initialName = "",
            confirmLabel = stringResource(R.string.library_create),
            onDismiss = { showCreateFolder = false },
            onConfirm = { name ->
                showCreateFolder = false
                viewModel.createFolder(name)
            },
        )
    }

    renameTarget?.let { folder ->
        FolderNameDialog(
            title = stringResource(R.string.library_rename),
            initialName = folder.name,
            confirmLabel = stringResource(R.string.library_save),
            onDismiss = { renameTarget = null },
            onConfirm = { name ->
                renameTarget = null
                viewModel.renameFolder(folder.id, name)
            },
        )
    }

    moveTargetIds?.let { ids ->
        val initialTargetId = if (ids.size == 1) {
            state.allFolders.firstOrNull { it.id == ids.first() }?.parentId
        } else {
            null
        }
        val excludedIds = remember(state.allFolders, ids) {
            buildSet {
                ids.forEach { folderId ->
                    add(folderId)
                    addAll(LibraryTree.descendantIds(state.allFolders, folderId))
                }
            }
        }
        FolderPickerDialog(
            allFolders = state.allFolders,
            excludedIds = excludedIds,
            initialTargetId = initialTargetId,
            onDismiss = { moveTargetIds = null },
            onConfirm = { targetParentId ->
                moveTargetIds = null
                viewModel.moveFolders(ids, targetParentId)
            },
        )
    }

    deleteTargetIds?.let { ids ->
        DeleteFoldersDialog(
            count = ids.size,
            onDismiss = { deleteTargetIds = null },
            onConfirm = {
                deleteTargetIds = null
                viewModel.deleteFolders(ids)
            },
        )
    }

    chapterMoveTargets?.let { ids ->
        FolderPickerDialog(
            allFolders = state.allFolders,
            excludedIds = emptySet(),
            initialTargetId = null,
            title = stringResource(R.string.chapter_move_title),
            targetLabel = stringResource(R.string.chapter_move_target),
            confirmLabel = stringResource(R.string.library_move),
            onDismiss = { chapterMoveTargets = null },
            onConfirm = { targetParentId ->
                chapterMoveTargets = null
                if (targetParentId != null) {
                    viewModel.moveChapters(ids, targetParentId)
                }
            },
        )
    }

    if (chapterBulkDeleteOpen) {
        ChapterBulkDeleteDialog(
            count = state.selectedChapterIds.size,
            onDismiss = { chapterBulkDeleteOpen = false },
            onConfirm = {
                chapterBulkDeleteOpen = false
                viewModel.bulkDeleteChapters()
            },
        )
    }

    if (chapterBulkClearTranslationsOpen) {
        ChapterBulkClearDialog(
            title = "Toplu çeviri temizlensin mi?",
            message = "${state.selectedChapterIds.size} bölümün çevirisi ve render yamaları " +
                "temizlenecek. OCR ve kutular korunur; bölümler ANALYZED olur.",
            onDismiss = { chapterBulkClearTranslationsOpen = false },
            onConfirm = {
                chapterBulkClearTranslationsOpen = false
                viewModel.bulkClearTranslations()
            },
        )
    }

    if (chapterBulkClearDetectionOpen) {
        ChapterBulkClearDialog(
            title = "Toplu algılama (OCR) temizlensin mi?",
            message = "${state.selectedChapterIds.size} bölümün baloncuk, sınır ve yama verileri " +
                "sıfırlanacak. Orijinal sayfa görselleri değişmez; bölümler RAW olur.",
            onDismiss = { chapterBulkClearDetectionOpen = false },
            onConfirm = {
                chapterBulkClearDetectionOpen = false
                viewModel.bulkClearDetection()
            },
        )
    }

    chapterRenameTarget?.let { chapter ->
        ChapterRenameDialog(
            chapter = chapter,
            onDismiss = { chapterRenameTarget = null },
            onConfirm = { name ->
                chapterRenameTarget = null
                viewModel.renameChapter(chapter.id, name)
            },
        )
    }

    chapterDeleteTarget?.let { chapter ->
        ChapterDeleteDialog(
            chapter = chapter,
            onDismiss = { chapterDeleteTarget = null },
            onConfirm = {
                chapterDeleteTarget = null
                viewModel.deleteChapter(chapter.id)
            },
        )
    }

    chapterMoveTarget?.let { chapter ->
        FolderPickerDialog(
            allFolders = state.allFolders,
            excludedIds = emptySet(),
            initialTargetId = null,
            title = stringResource(R.string.chapter_move_title),
            targetLabel = stringResource(R.string.chapter_move_target),
            confirmLabel = stringResource(R.string.library_move),
            onDismiss = { chapterMoveTarget = null },
            onConfirm = { targetParentId ->
                chapterMoveTarget = null
                if (targetParentId != null) {
                    viewModel.moveChapters(setOf(chapter.id), targetParentId)
                }
            },
        )
    }

    exportTarget?.let { target ->
        ArchiveFormatDialog(
            onDismiss = { exportTarget = null },
            onSelect = { format ->
                exportTarget = null
                exportDestination = PendingArchiveExport(target = target, format = format)
            },
        )
    }

    exportDestination?.let { pending ->
        ArchiveExportDestinationDialog(
            onDismiss = { exportDestination = null },
            onLocal = {
                exportDestination = null
                pendingExport = pending
                createArchiveLauncher.launch(pending.fileName)
            },
            onDrive = {
                exportDestination = null
                archiveViewModel.exportToDrive(
                    selection = pending.target.selection,
                    format = pending.format,
                    suggestedName = pending.fileName,
                )
            },
        )
    }

    if (importSourceOpen) {
        ArchiveImportSourceDialog(
            onDismiss = { importSourceOpen = false },
            onPickArchive = {
                importSourceOpen = false
                openArchiveLauncher.launch(arrayOf("*/*"))
            },
            onPickFolder = {
                importSourceOpen = false
                openFolderTreeLauncher.launch(null)
            },
            onPickDrive = {
                importSourceOpen = false
                driveImportLauncher.launch(
                    com.example.panelceviri.data.files.DriveTransferHelper.buildDriveImportIntent(
                        context = context,
                        mimeType = "*/*",
                        allowMultiple = true,
                    ),
                )
            },
        )
    }

    koharuChapter?.let { chapter ->
        val koharuHealth by viewModel.koharuHealth.collectAsStateWithLifecycle()
        val koharuRunning by viewModel.koharuRunning.collectAsStateWithLifecycle()
        val koharuMessage by viewModel.koharuMessage.collectAsStateWithLifecycle()
        val koharuMessageIsError by viewModel.koharuMessageIsError.collectAsStateWithLifecycle()
        val koharuProgress by viewModel.koharuProgress.collectAsStateWithLifecycle()
        val koharuCompletion by viewModel.koharuCompletion.collectAsStateWithLifecycle()
        LaunchedEffect(koharuBridgeEnabled) { viewModel.refreshKoharuHealth() }
        KoharuBridgeSheet(
            chapterTitle = chapter.title,
            pageCount = chapter.pageCount,
            bridgeEnabled = koharuBridgeEnabled,
            health = koharuHealth,
            running = koharuRunning || koharuProgress != null,
            message = koharuMessage,
            messageIsError = koharuMessageIsError,
            progress = koharuProgress,
            completedPages = koharuCompletion?.first ?: 0,
            onCancel = { viewModel.cancelKoharu() },
            onPause = { viewModel.pauseKoharuPipeline(chapter.id) },
            onResume = { viewModel.resumeKoharuPipeline(chapter.id) },
            onDismiss = { koharuChapter = null },
            onRefreshHealth = { viewModel.refreshKoharuHealth() },
            onRunPipeline = { pageIndex, stages, skipCompleted ->
                viewModel.runKoharuPipeline(chapter.id, pageIndex, stages, skipCompleted)
            },
            onClearDetection = { pageIndex ->
                viewModel.clearKoharuDetection(chapter.id, pageIndex)
            },
            onClearTranslations = { pageIndex ->
                viewModel.clearKoharuTranslations(chapter.id, pageIndex)
            },
        )
    }

    if (archiveState.busy) {
        ArchiveBusyDialog(title = archiveState.title, detail = archiveState.detail)
    }
}

@Composable
private fun Breadcrumb(
    breadcrumb: List<Folder>,
    onNavigate: (Long?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()
    LaunchedEffect(breadcrumb.size, scrollState.maxValue) {
        if (scrollState.maxValue > 0) {
            scrollState.animateScrollTo(scrollState.maxValue)
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(scrollState),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BreadcrumbItem(
            label = stringResource(R.string.library_root),
            emphasized = breadcrumb.isEmpty(),
            onClick = { onNavigate(null) },
        )
        breadcrumb.forEachIndexed { index, folder ->
            Text(
                text = "›",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
            BreadcrumbItem(
                label = folder.name,
                emphasized = index == breadcrumb.lastIndex,
                onClick = { onNavigate(folder.id) },
            )
        }
    }
}

@Composable
private fun BreadcrumbItem(
    label: String,
    emphasized: Boolean,
    onClick: () -> Unit,
) {
    Text(
        text = label,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = if (emphasized) FontWeight.SemiBold else FontWeight.Normal,
        color = if (emphasized) {
            MaterialTheme.colorScheme.onSurface
        } else {
            MaterialTheme.colorScheme.primary
        },
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = null,
            )
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

@Composable
private fun FolderRow(
    folder: Folder,
    selected: Boolean,
    selectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
    onExport: () -> Unit = {},
) {
    val containerColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        },
        label = "folder-color",
    )
    var menuOpen by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_folder),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = folder.name,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(R.string.library_folder_label),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (selectionMode) {
                Checkbox(
                    checked = selected,
                    onCheckedChange = { onClick() },
                )
            } else {
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = null,
                        )
                    }
                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.library_rename)) },
                            leadingIcon = {
                                Icon(imageVector = Icons.Filled.Edit, contentDescription = null)
                            },
                            onClick = {
                                menuOpen = false
                                onRename()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.library_move)) },
                            onClick = {
                                menuOpen = false
                                onMove()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.archive_export)) },
                            onClick = {
                                menuOpen = false
                                onExport()
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = stringResource(R.string.library_delete),
                                    color = MaterialTheme.colorScheme.error,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.Delete,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            },
                            onClick = {
                                menuOpen = false
                                onDelete()
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChapterRow(
    chapter: Chapter,
    queueEntry: TranslationQueueEntry?,
    selected: Boolean,
    selectionMode: Boolean,
    installedPackageNames: Set<String>,
    sourceScanReady: Boolean,
    onOpenChapter: (Boolean) -> Unit,
    onLongClick: () -> Unit,
    onToggleSelection: () -> Unit,
    onScanChapter: () -> Unit = {},
    onTranslateChapter: () -> Unit = {},
    onClearChapterTranslation: () -> Unit = {},
    onClearChapterDetection: () -> Unit = {},
    onCancelChapterWork: () -> Unit = {},
    onPauseChapterWork: () -> Unit = {},
    onResumeChapterWork: () -> Unit = {},
    partialProgress: ChapterStageProgress? = null,
    onSmartStitchChapter: () -> Unit = {},
    onRename: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
    onExport: () -> Unit = {},
    koharuBridgeEnabled: Boolean = true,
    koharuProgress: KoharuProgress? = null,
    onPauseKoharu: () -> Unit = {},
    onResumeKoharu: () -> Unit = {},
    onCancelKoharu: () -> Unit = {},
    onOpenKoharuBridge: () -> Unit = {},
) {
    var menuOpen by remember { mutableStateOf(false) }
    var showClearDetectionConfirm by remember { mutableStateOf(false) }
    val availability = chapterAvailability(chapter, installedPackageNames)
    val sourceMissing = sourceScanReady && chapterExtensionSource(chapter) && !availability.canDownload
    val badge = chapterBadge(chapter.status, queueEntry)
    val badgeDetail = badge?.detail
    val badgePercent = badge?.percent
    val isActiveOperation = badge?.tone == ChapterBadgeTone.ACTIVE
    val isPausedOperation = badge?.tone == ChapterBadgeTone.PAUSED

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.2f)
        },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .combinedClickable(
                    onClick = {
                        if (selectionMode) onToggleSelection() else onOpenChapter(false)
                    },
                    onLongClick = {
                        if (!selectionMode) onLongClick()
                    },
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selectionMode) {
                Checkbox(
                    checked = selected,
                    onCheckedChange = { onToggleSelection() },
                )
            } else {
                // Kitap ikonu: temiz okuma (cleanRead=true, baloncuk katmanı kapalı).
                // Satır ortası: OCR/baloncuk katmanı açık (cleanRead=false).
                IconButton(onClick = { onOpenChapter(true) }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_chapter),
                        contentDescription = "Temiz oku",
                        tint = MaterialTheme.colorScheme.secondary,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = chapter.title,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.library_pages, chapter.pageCount),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    badge?.let { ChapterStatusBadge(it) }
                }
                if (badgePercent != null && (isActiveOperation || isPausedOperation)) {
                    LinearProgressIndicator(
                        progress = { badgePercent / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                    )
                }
                if (isActiveOperation) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            onClick = onPauseChapterWork,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Text("Duraklat")
                        }
                        TextButton(
                            onClick = onCancelChapterWork,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "İptal",
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("İptal")
                        }
                    }
                } else if (isPausedOperation) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalButton(
                            onClick = onResumeChapterWork,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Devam et")
                        }
                        TextButton(
                            onClick = onCancelChapterWork,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "İptal",
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("İptal")
                        }
                    }
                } else if (partialProgress != null) {
                    TextButton(
                        onClick = onResumeChapterWork,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Devam et (${partialProgress.completed}/${partialProgress.total})")
                    }
                }
                koharuProgress?.let { koharu ->
                    Text(
                        text = if (koharu.isPaused) {
                            "Koharu duraklatıldı · ${koharu.completedCount}/${koharu.totalCount}"
                        } else {
                            "Koharu · %${koharuPercent(koharu.completedCount, koharu.totalCount)}" +
                                " (${koharu.completedCount}/${koharu.totalCount})"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LinearProgressIndicator(
                        progress = { koharuProgressFraction(koharu) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (koharu.isPaused) {
                            FilledTonalButton(
                                onClick = onResumeKoharu,
                                enabled = !koharu.isCancelling,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("Devam et")
                            }
                        } else {
                            TextButton(
                                onClick = onPauseKoharu,
                                enabled = !koharu.isCancelling,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            ) {
                                Text("Duraklat")
                            }
                        }
                        TextButton(
                            onClick = onCancelKoharu,
                            enabled = !koharu.isCancelling,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "İptal",
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("İptal")
                        }
                    }
                }
                if (badgeDetail != null) {
                    Text(
                        text = badgeDetail,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (sourceMissing) {
                    Text(
                        text = "Kaynak eklentisi kurulu değil",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (!selectionMode) {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = null,
                    )
                }
            }
        }
    }

    if (menuOpen) {
        ChapterActionsSheet(
            chapter = chapter,
            status = badge?.let { ChapterActionsStatus(label = it.label, tone = it.tone) },
            activeOperation = isActiveOperation || isPausedOperation,
            koharuBridgeEnabled = koharuBridgeEnabled,
            onCancelOperation = onCancelChapterWork,
            onDismiss = { menuOpen = false },
            onScan = onScanChapter,
            onTranslate = onTranslateChapter,
            onKoharu = onOpenKoharuBridge,
            onSmartStitch = onSmartStitchChapter,
            onExport = onExport,
            onRename = onRename,
            onMove = onMove,
            onClearTranslation = onClearChapterTranslation,
            onClearDetection = { showClearDetectionConfirm = true },
            onDelete = onDelete,
        )
    }

    if (showClearDetectionConfirm) {
        AlertDialog(
            onDismissRequest = { showClearDetectionConfirm = false },
            title = { Text("Algılama temizlensin mi?") },
            text = {
                Text(
                    "OCR metinleri, baloncuklar, sayfa sınırı birleştirmeleri ve " +
                        "sayfa onayları silinir. Bölüm RAW durumuna döner.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearDetectionConfirm = false
                        onClearChapterDetection()
                    },
                ) { Text("Temizle") }
            },
            dismissButton = {
                TextButton(onClick = { showClearDetectionConfirm = false }) {
                    Text("Vazgeç")
                }
            },
        )
    }
}

@Composable
private fun ChapterStatusBadge(badge: ChapterBadge) {
    val container = when (badge.tone) {
        ChapterBadgeTone.ACTIVE -> MaterialTheme.colorScheme.primaryContainer
        ChapterBadgeTone.PAUSED -> MaterialTheme.colorScheme.tertiaryContainer
        ChapterBadgeTone.DONE -> MaterialTheme.colorScheme.secondaryContainer
        ChapterBadgeTone.ERROR -> MaterialTheme.colorScheme.errorContainer
        ChapterBadgeTone.IDLE -> MaterialTheme.colorScheme.surfaceVariant
    }
    val content = when (badge.tone) {
        ChapterBadgeTone.ACTIVE -> MaterialTheme.colorScheme.onPrimaryContainer
        ChapterBadgeTone.PAUSED -> MaterialTheme.colorScheme.onTertiaryContainer
        ChapterBadgeTone.DONE -> MaterialTheme.colorScheme.onSecondaryContainer
        ChapterBadgeTone.ERROR -> MaterialTheme.colorScheme.onErrorContainer
        ChapterBadgeTone.IDLE -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(color = container, shape = RoundedCornerShape(6.dp)) {
        Text(
            text = buildString {
                append(badge.label)
                if (badge.tone == ChapterBadgeTone.PAUSED) {
                    badge.pageProgressText?.let { append(" · ").append(it) }
                } else {
                    badge.percent?.let { append(" %").append(it) }
                    badge.pageProgressText?.let { append(" (").append(it).append(")") }
                }
            },
            style = MaterialTheme.typography.labelSmall,
            color = content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun ChapterBulkActionBar(
    selectedCount: Int,
    allSelected: Boolean,
    onToggleSelectAll: () -> Unit,
    onScan: () -> Unit,
    onTranslate: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
    onClearTranslations: () -> Unit = {},
    onClearDetection: () -> Unit = {},
    onExport: () -> Unit = {},
) {
    var extraMenuOpen by remember { mutableStateOf(false) }
    Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = "$selectedCount bölüm",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = onToggleSelectAll) {
                Text(if (allSelected) "Kaldır" else "Tümünü seç")
            }
            TextButton(onClick = onScan) { Text("Toplu OCR Tara") }
            TextButton(onClick = onTranslate) { Text("Toplu Çevir") }
            TextButton(onClick = onMove) { Text(stringResource(R.string.library_move)) }
            TextButton(onClick = onDelete) {
                Text(
                    text = stringResource(R.string.library_delete),
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Box {
                IconButton(onClick = { extraMenuOpen = true }) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = "Ekstra işlemler",
                    )
                }
                DropdownMenu(
                    expanded = extraMenuOpen,
                    onDismissRequest = { extraMenuOpen = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("Toplu çeviriyi temizle") },
                        onClick = {
                            extraMenuOpen = false
                            onClearTranslations()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.archive_export)) },
                        onClick = {
                            extraMenuOpen = false
                            onExport()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Toplu algılamayı (OCR) temizle") },
                        onClick = {
                            extraMenuOpen = false
                            onClearDetection()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun ChapterBulkClearDialog(
    title: String,
    message: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("Temizle") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.library_cancel))
            }
        },
    )
}

@Composable
private fun ChapterBulkDeleteDialog(
    count: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.library_delete_title)) },
        text = {
            Text(
                "$count bölüm diskten ve veritabanından silinecek. " +
                    "Bu işlem geri alınamaz.",
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = stringResource(R.string.library_delete),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.library_cancel))
            }
        },
    )
}

@Composable
private fun FolderNameDialog(
    title: String,
    initialName: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    val safeName = LibraryNaming.sanitizeName(name)
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.library_folder_name)) },
                    singleLine = true,
                    isError = name.isNotBlank() && safeName.isBlank(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                )
                if (name.isNotBlank() && safeName.isBlank()) {
                    Text(
                        text = stringResource(R.string.library_invalid_name),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = safeName.isNotBlank(),
                onClick = { onConfirm(name) },
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.library_cancel))
            }
        },
    )
}

@Composable
private fun DeleteFoldersDialog(
    count: Int,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.library_delete_title)) },
        text = { Text(stringResource(R.string.library_delete_message, count)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = stringResource(R.string.library_delete),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.library_cancel))
            }
        },
    )
}

@Composable
private fun ChapterRenameDialog(
    chapter: Chapter,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember(chapter.title) { mutableStateOf(chapter.title) }
    val safeName = LibraryNaming.sanitizeName(name)
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.chapter_rename_title)) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.chapter_rename_message)) },
                    singleLine = true,
                    isError = name.isNotBlank() && safeName.isBlank(),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                )
                if (name.isNotBlank() && safeName.isBlank()) {
                    Text(
                        text = stringResource(R.string.library_invalid_name),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = safeName.isNotBlank(),
                onClick = { onConfirm(name) },
            ) {
                Text(stringResource(R.string.library_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.library_cancel))
            }
        },
    )
}

@Composable
private fun ChapterDeleteDialog(
    chapter: Chapter,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.chapter_delete_title)) },
        text = { Text(stringResource(R.string.chapter_delete_message)) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = stringResource(R.string.library_delete),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.library_cancel))
            }
        },
    )
}
