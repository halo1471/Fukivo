package com.fukivo.app.ui.history

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fukivo.app.R
import com.fukivo.app.domain.history.HistoryGrouping
import com.fukivo.app.domain.model.LibraryUpdate
import com.fukivo.app.domain.model.ReadingHistory
import com.fukivo.app.ui.components.ModernEmptyState
import com.fukivo.app.ui.components.ModernIconBadge
import com.fukivo.app.ui.components.ModernStatusPill
import com.fukivo.app.ui.components.ModernTabBar
import com.fukivo.app.ui.reader.StreamChapterRequest
import java.time.Instant
import java.time.ZoneId
@Composable
fun HistoryScreen(
    initialTab: String = "history",
    onOpenLocal: (Long) -> Unit,
    onOpenStream: (StreamChapterRequest) -> Unit,
    onOpenManga: (LibraryUpdate) -> Unit,
    modifier: Modifier = Modifier,
    viewModel: HistoryViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var selectedTab by remember(initialTab) {
        mutableIntStateOf(if (initialTab == "updates") 1 else 0)
    }
    var confirmClear by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val extensionNotInstalledMessage = stringResource(R.string.history_source_extension_is_not_installed)

    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearMessage()
    }

    Scaffold(
        modifier = modifier,
        containerColor = Color.Transparent,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Column {
                ModernTabBar(
                    tabs = listOf(stringResource(R.string.history_history), stringResource(R.string.history_updates)),
                    selectedIndex = selectedTab,
                    onSelect = { selectedTab = it },
                )
                if (selectedTab == 0) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.history_reading_history),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            enabled = state.history.isNotEmpty(),
                            onClick = { confirmClear = true },
                        ) {
                            Text(stringResource(R.string.history_clear), color = MaterialTheme.colorScheme.error)
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.history_new_chapters),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
                        FilledTonalButton(
                            enabled = !state.updateRunning,
                            onClick = viewModel::runUpdates,
                            shape = RoundedCornerShape(50),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        ) {
                            if (state.updateRunning) {
                                CircularProgressIndicator(
                                    modifier = Modifier
                                        .padding(end = 8.dp)
                                        .size(18.dp),
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier
                                        .padding(end = 4.dp)
                                        .size(18.dp),
                                )
                            }
                            Text(stringResource(R.string.history_update_now))
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        if (selectedTab == 0) {
            HistoryList(
                entries = state.history,
                onOpen = { entry ->
                    val chapterId = entry.chapterId
                    if (entry.isLocal && chapterId != null) {
                        onOpenLocal(chapterId)
                    } else {
                        val request = viewModel.buildStreamRequest(entry)
                        if (request == null) {
                            viewModel.showMessage(extensionNotInstalledMessage)
                        } else {
                            onOpenStream(request)
                        }
                    }
                },
                onDelete = viewModel::deleteHistory,
                onShowUpdates = { selectedTab = 1 },
                modifier = Modifier.padding(innerPadding),
            )
        } else {
            UpdatesList(
                updates = state.updates,
                onOpen = onOpenManga,
                onDownload = viewModel::downloadUpdate,
                onRefresh = viewModel::runUpdates,
                modifier = Modifier.padding(innerPadding),
            )
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.history_clear_history)) },
            text = { Text(stringResource(R.string.history_only_reading_history_is_deleted_downloaded_files)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    viewModel.clearHistory()
                }) {
                    Text(stringResource(R.string.history_clear), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.history_cancel)) }
            },
        )
    }
}

@Composable
private fun HistoryList(
    entries: List<ReadingHistory>,
    onOpen: (ReadingHistory) -> Unit,
    onDelete: (Long) -> Unit,
    onShowUpdates: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (entries.isEmpty()) {
        ModernEmptyState(
            icon = Icons.AutoMirrored.Filled.List,
            title = stringResource(R.string.history_no_reading_history_yet),
            description = stringResource(R.string.history_chapters_you_have_read_are_listed_here),
            actionLabel = stringResource(R.string.history_view_updates),
            onAction = onShowUpdates,
            modifier = modifier,
        )
        return
    }
    val groups = HistoryGrouping.group(entries)
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        groups.forEach { group ->
            item(key = "history-${group.label}") {
                Text(
                    text = localizedDayLabel(group.label),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }
            items(group.entries, key = { "history-${it.id}" }) { entry ->
                HistoryRow(entry = entry, onClick = { onOpen(entry) }, onDelete = { onDelete(entry.id) })
            }
        }
    }
}

@Composable
private fun HistoryRow(
    entry: ReadingHistory,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.88f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ModernIconBadge(
                icon = Icons.AutoMirrored.Filled.List,
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.mangaTitle,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = entry.chapterName,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.size(4.dp))
                ModernStatusPill(
                    text = progressText(entry),
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Filled.Delete,
                    contentDescription = stringResource(R.string.history_remove_from_history),
                )
            }
        }
    }
}

@Composable
private fun progressText(entry: ReadingHistory): String {
    val pages = if (entry.pageCount > 0) entry.pageCount else 0
    val page = (entry.lastPageIndex + 1).coerceAtLeast(1)
    val suffix = stringResource(
        if (entry.isLocal) R.string.history_downloaded else R.string.history_stream,
    )
    return if (pages > 0) "$page / $pages · $suffix" else suffix
}

@Composable
private fun UpdatesList(
    updates: List<LibraryUpdate>,
    onOpen: (LibraryUpdate) -> Unit,
    onDownload: (LibraryUpdate) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (updates.isEmpty()) {
        ModernEmptyState(
            icon = Icons.Filled.Refresh,
            title = stringResource(R.string.history_no_new_chapters),
            description = stringResource(R.string.history_new_chapters_from_tracked_series_appear_here),
            actionLabel = stringResource(R.string.history_update_now),
            onAction = onRefresh,
            modifier = modifier,
        )
        return
    }
    val grouped = updates
        .sortedByDescending { it.chapter.discoveredAt }
        .groupBy { dayLabel(it.chapter.discoveredAt) }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        grouped.forEach { (label, dayUpdates) ->
            item(key = "updates-$label") {
                Text(
                    text = localizedDayLabel(label),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }
            items(dayUpdates, key = { "update-${it.chapter.id}" }) { update ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpen(update) },
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.88f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ModernIconBadge(
                                icon = Icons.Filled.Refresh,
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = update.manga.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = update.chapter.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextButton(onClick = { onDownload(update) }) { Text(stringResource(R.string.history_download)) }
                            TextButton(onClick = { onOpen(update) }) { Text(stringResource(R.string.history_open)) }
                        }
                    }
                }
            }
        }
    }
}

private fun dayLabel(timestamp: Long): String {
    val zone = ZoneId.systemDefault()
    val day = Instant.ofEpochMilli(timestamp).atZone(zone).toLocalDate()
    val today = Instant.now().atZone(zone).toLocalDate()
    return HistoryGrouping.dayLabel(day, today)
}

@Composable
private fun localizedDayLabel(label: String): String = when (label) {
    "Bugün" -> stringResource(R.string.history_today)
    "Dün" -> stringResource(R.string.history_yesterday)
    else -> label
}
