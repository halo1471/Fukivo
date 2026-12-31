@file:OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)

package com.fukivo.app.ui.library

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.fukivo.app.R
import com.fukivo.app.data.analysis.KoharuProgress
import com.fukivo.app.data.analysis.TranslationQueueEntry
import com.fukivo.app.data.analysis.koharuPercent
import com.fukivo.app.data.archive.ArchiveExportSelection
import com.fukivo.app.domain.library.LibraryNaming
import com.fukivo.app.domain.library.LibraryTree
import com.fukivo.app.domain.model.Chapter
import com.fukivo.app.domain.model.Folder
import com.fukivo.app.ui.components.ModernEmptyState
import com.fukivo.app.ui.components.ModernIconBadge
import com.fukivo.app.ui.components.ModernStatusPill
import java.io.File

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
    val bulkAnalyzeTranslateFormat = stringResource(R.string.library_notice_bulk_analyze_translate)
    val smartStitchPagesFormat = stringResource(R.string.library_notice_smart_stitch_pages)
    val smartStitchSkippedText = stringResource(R.string.library_notice_smart_stitch_skipped)
    val cancelledWithProgressFormat = stringResource(R.string.library_notice_cancelled_with_progress)
    val cancelledText = stringResource(R.string.library_notice_cancelled)
    val pausedWithProgressFormat = stringResource(R.string.library_notice_paused_with_progress)
    val pausedText = stringResource(R.string.library_notice_paused)
    val selectedChaptersLabel = stringResource(R.string.library_selected_chapters)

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
        val uris = com.fukivo.app.data.files.DriveTransferHelper.extractUris(result.data)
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
                is LibraryNotice.BulkAnalyzeTranslateSummary ->
                    bulkAnalyzeTranslateFormat.format(notice.queued)
                is LibraryNotice.SmartStitchSummary ->
                    if (notice.pages > 0) {
                        smartStitchPagesFormat.format(notice.pages)
                    } else {
                        smartStitchSkippedText
                    }
                is LibraryNotice.KoharuResult -> notice.message
                is LibraryNotice.WorkCancelled ->
                    if (notice.total > 0) {
                        cancelledWithProgressFormat.format(notice.completed, notice.total)
                    } else {
                        cancelledText
                    }
                is LibraryNotice.WorkPaused ->
                    if (notice.total > 0) {
                        pausedWithProgressFormat.format(notice.completed, notice.total)
                    } else {
                        pausedText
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
        containerColor = Color.Transparent,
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
                                contentDescription = stringResource(R.string.library_clear_selection),
                            )
                        }
                    },
                    actions = {
                        if (!state.allChaptersSelected) {
                            TextButton(onClick = viewModel::toggleSelectAllChapters) {
                                Text(stringResource(R.string.library_select_all))
                            }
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
                        FilledTonalButton(
                            onClick = { importSourceOpen = true },
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                            modifier = Modifier.height(36.dp),
                        ) {
                            Text(stringResource(R.string.archive_import), maxLines = 1)
                        }
                        Spacer(Modifier.width(6.dp))
                        DownloadsBadgeIcon(count = downloadBadgeCount, onClick = onOpenDownloads)
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent,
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
                ModernEmptyState(
                    icon = Icons.Rounded.Home,
                    title = stringResource(R.string.library_empty),
                    description = stringResource(R.string.library_import_or_create_a_new_folder),
                    actionLabel = stringResource(R.string.archive_import),
                    onAction = { importSourceOpen = true },
                    modifier = Modifier.padding(innerPadding),
                )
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
                            onAnalyzeAndTranslate = viewModel::bulkAnalyzeAndTranslateChapters,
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
                                    suggestedBaseName = selectedChaptersLabel,
                                )
                            },
                        )
                    }
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(
                            items = state.folders,
                            key = { folder -> "folder-${folder.id}" },
                        ) { folder ->
                            FolderRow(
                                folder = folder,
                                coverPath = state.folderCovers[folder.id],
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
                                    if (!state.allChaptersSelected) {
                                        TextButton(onClick = viewModel::toggleSelectAllChapters) {
                                            Text(stringResource(R.string.library_select_all))
                                        }
                                    }
                                }
                            }
                            items(
                                items = state.chapters,
                                key = { chapter -> "chapter-${chapter.id}" },
                            ) { chapter ->
                                ChapterRow(
                                    chapter = chapter,
                                    coverPath = state.chapterCovers[chapter.id],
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
                                    onAnalyzeAndTranslateChapter = { viewModel.analyzeAndTranslateChapter(chapter.id) },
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
            title = stringResource(R.string.library_bulk_clear_translations_title),
            message = stringResource(
                R.string.library_bulk_clear_translations_message,
                state.selectedChapterIds.size,
            ),
            onDismiss = { chapterBulkClearTranslationsOpen = false },
            onConfirm = {
                chapterBulkClearTranslationsOpen = false
                viewModel.bulkClearTranslations()
            },
        )
    }

    if (chapterBulkClearDetectionOpen) {
        ChapterBulkClearDialog(
            title = stringResource(R.string.library_bulk_clear_detection_title),
            message = stringResource(
                R.string.library_bulk_clear_detection_message,
                state.selectedChapterIds.size,
            ),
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
                    com.fukivo.app.data.files.DriveTransferHelper.buildDriveImportIntent(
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
            .horizontalScroll(scrollState)
            .padding(start = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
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
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(50))
            .then(
                if (emphasized) {
                    Modifier.background(MaterialTheme.colorScheme.primaryContainer)
                } else {
                    Modifier
                },
            )
            .combinedClickable(
                onClick = onClick,
                onLongClick = null,
            )
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = if (emphasized) FontWeight.SemiBold else FontWeight.Medium,
            color = if (emphasized) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CoverArtwork(
    path: String?,
    contentDescription: String?,
    fallbackPainter: Painter,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val shape = RoundedCornerShape(8.dp)
    val model = remember(path) {
        path?.takeIf { it.isNotBlank() && File(it).isFile }
    }
    Box(
        modifier = modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                shape = shape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (model != null) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(File(model))
                    .size(160, 224)
                    .crossfade(true)
                    .build(),
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                painter = fallbackPainter,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun FolderCover(path: String?, folderName: String) {
    Box(modifier = Modifier.size(width = 44.dp, height = 60.dp)) {
        CoverArtwork(
            path = path,
            contentDescription = folderName,
            fallbackPainter = painterResource(R.drawable.ic_folder),
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(2.dp)
                .size(18.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(MaterialTheme.colorScheme.primaryContainer)
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(5.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_folder),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(11.dp),
            )
        }
    }
}

@Composable
private fun FolderRow(
    folder: Folder,
    coverPath: String?,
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
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.90f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.88f)
        },
        label = "folder-color",
    )
    var menuOpen by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
        shape = MaterialTheme.shapes.medium,
        color = containerColor,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FolderCover(path = coverPath, folderName = folder.name)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = folder.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                ModernStatusPill(
                    text = stringResource(R.string.library_folder_label),
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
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
                            contentDescription = stringResource(R.string.library_folder_options),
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
    coverPath: String?,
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
    onAnalyzeAndTranslateChapter: () -> Unit = {},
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
    val context = LocalContext.current
    var menuOpen by remember { mutableStateOf(false) }
    var showClearDetectionConfirm by remember { mutableStateOf(false) }
    val availability = chapterAvailability(chapter, installedPackageNames)
    val sourceMissing = sourceScanReady && chapterExtensionSource(chapter) && !availability.canDownload
    val badge = chapterBadge(context, chapter.status, queueEntry)
    val badgeDetail = badge?.detail
    val badgePercent = badge?.percent
    val isActiveOperation = badge?.tone == ChapterBadgeTone.ACTIVE
    val isPausedOperation = badge?.tone == ChapterBadgeTone.PAUSED
    // Tek motor kuralı: Koharu görünürken yerel kuyruk satırı çizilmez.
    val koharuActive = koharuProgress != null
    val localWorkActive = !koharuActive && (isActiveOperation || isPausedOperation)
    val workActive = koharuActive || localWorkActive
    val workPaused = if (koharuActive) {
        koharuProgress?.isPaused == true
    } else {
        isPausedOperation
    }
    val workPercent = if (koharuActive) {
        koharuPercent(koharuProgress?.completedCount ?: 0, koharuProgress?.totalCount ?: 0)
    } else {
        (badgePercent ?: queueEntry?.percent ?: 0).coerceIn(0, 100)
    }
    val workCompleted = if (koharuActive) {
        koharuProgress?.completedCount ?: 0
    } else {
        queueEntry?.completedPages ?: 0
    }
    val workTotal = if (koharuActive) {
        koharuProgress?.totalCount ?: 0
    } else {
        queueEntry?.totalPages ?: 0
    }
    val workEngineLabel = if (koharuActive) stringResource(R.string.library_koharu) else stringResource(R.string.library_local)
    val workHasLiveEntry = koharuActive || queueEntry != null
    val workStatusText = localWorkStatusText(
        context = context,
        engineLabel = workEngineLabel,
        paused = workPaused,
        percent = workPercent,
        completedPages = workCompleted,
        totalPages = workTotal,
        hasLiveEntry = workHasLiveEntry,
        chapterPageCount = chapter.pageCount,
    )
    val workResolvedTotal = when {
        workTotal > 0 -> workTotal
        !workHasLiveEntry && chapter.pageCount > 0 -> chapter.pageCount
        else -> 0
    }
    val workCancelling = koharuActive && koharuProgress?.isCancelling == true
    val containerColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.90f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.88f)
        },
        label = "chapter-color",
    )

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = containerColor,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp)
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
                // Kapak tıklaması: temiz okuma (cleanRead=true, baloncuk katmanı kapalı).
                // Satır ortası: OCR/baloncuk katmanı açık (cleanRead=false).
                Box(
                    modifier = Modifier
                        .size(width = 48.dp, height = 68.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(role = Role.Button) { onOpenChapter(true) },
                ) {
                    CoverArtwork(
                        path = coverPath,
                        contentDescription = "Temiz oku",
                        fallbackPainter = painterResource(R.drawable.ic_chapter),
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = chapter.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    modifier = Modifier.padding(top = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ModernStatusPill(
                        text = stringResource(R.string.library_pages, chapter.pageCount),
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    if (!workActive) badge?.let { ChapterStatusBadge(it) }
                }
                if (workActive) {
                    // Tek ilerleme çubuğu: motor adı + yüzde + X/Y, tek kontrol satırı.
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = if (workPaused) {
                            MaterialTheme.colorScheme.tertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        },
                        modifier = Modifier.padding(top = 4.dp),
                    ) {
                        Text(
                            text = workStatusText,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (workPaused) {
                                MaterialTheme.colorScheme.onTertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            },
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                    if (!workPaused && workResolvedTotal <= 0) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                        )
                    } else {
                        LinearProgressIndicator(
                            progress = { workPercent / 100f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (workPaused) {
                            FilledTonalButton(
                                onClick = if (koharuActive) onResumeKoharu else onResumeChapterWork,
                                enabled = !workCancelling,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.library_resume))
                            }
                        } else {
                            TextButton(
                                onClick = if (koharuActive) onPauseKoharu else onPauseChapterWork,
                                enabled = !workCancelling,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            ) {
                                Text(stringResource(R.string.library_pause))
                            }
                        }
                        TextButton(
                            onClick = if (koharuActive) onCancelKoharu else onCancelChapterWork,
                            enabled = !workCancelling,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.library_cancel_2),
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.library_cancel_2))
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
                        Text(
                            stringResource(
                                R.string.library_resume_with_progress,
                                partialProgress.completed,
                                partialProgress.total,
                            ),
                        )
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
                        text = stringResource(R.string.library_source_extension_is_not_installed),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (!selectionMode) {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = stringResource(R.string.library_chapter_options),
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
            onAnalyzeAndTranslate = onAnalyzeAndTranslateChapter,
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
            title = { Text(stringResource(R.string.library_clear_detection)) },
            text = {
                Text(stringResource(R.string.library_clear_detection_message))
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearDetectionConfirm = false
                        onClearChapterDetection()
                    },
                ) { Text(stringResource(R.string.library_clear)) }
            },
            dismissButton = {
                TextButton(onClick = { showClearDetectionConfirm = false }) {
                    Text(stringResource(R.string.library_cancel))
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
        ChapterBadgeTone.IDLE -> MaterialTheme.colorScheme.outline.copy(alpha = 0.16f)
    }
    val content = when (badge.tone) {
        ChapterBadgeTone.ACTIVE -> MaterialTheme.colorScheme.onPrimaryContainer
        ChapterBadgeTone.PAUSED -> MaterialTheme.colorScheme.onTertiaryContainer
        ChapterBadgeTone.DONE -> MaterialTheme.colorScheme.onSecondaryContainer
        ChapterBadgeTone.ERROR -> MaterialTheme.colorScheme.onErrorContainer
        ChapterBadgeTone.IDLE -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    ModernStatusPill(
        text = buildString {
            append(badge.label)
            if (badge.tone == ChapterBadgeTone.PAUSED) {
                badge.pageProgressText?.let { append(" · ").append(it) }
            } else {
                badge.percent?.let { append(" %").append(it) }
                badge.pageProgressText?.let { append(" (").append(it).append(")") }
            }
        },
        containerColor = container,
        contentColor = content,
    )
}

@Composable
private fun BulkActionChip(
    label: String,
    onClick: () -> Unit,
    contentColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSecondaryContainer,
) {
    FilledTonalButton(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
        modifier = Modifier.heightIn(min = 48.dp),
        colors = ButtonDefaults.filledTonalButtonColors(contentColor = contentColor),
    ) {
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ChapterBulkActionBar(
    selectedCount: Int,
    allSelected: Boolean,
    onToggleSelectAll: () -> Unit,
    onAnalyzeAndTranslate: () -> Unit,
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
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.library_bulk_selected_count, selectedCount),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!allSelected) {
                BulkActionChip(label = stringResource(R.string.library_select_all), onClick = onToggleSelectAll)
            }
            BulkActionChip(label = stringResource(R.string.library_bulk_detect_translate), onClick = onAnalyzeAndTranslate)
            BulkActionChip(label = stringResource(R.string.library_bulk_ocr_scan), onClick = onScan)
            BulkActionChip(label = stringResource(R.string.library_bulk_translate), onClick = onTranslate)
            BulkActionChip(label = stringResource(R.string.library_move), onClick = onMove)
            BulkActionChip(
                label = stringResource(R.string.library_delete),
                onClick = onDelete,
                contentColor = MaterialTheme.colorScheme.error,
            )
            Box {
                IconButton(onClick = { extraMenuOpen = true }) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = stringResource(R.string.library_more_actions),
                    )
                }
                DropdownMenu(
                    expanded = extraMenuOpen,
                    onDismissRequest = { extraMenuOpen = false },
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.library_clear_all_translations)) },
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
                        text = { Text(stringResource(R.string.library_clear_all_detection_ocr)) },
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
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.library_clear)) }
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
            Text(stringResource(R.string.library_bulk_delete_message, count))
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
