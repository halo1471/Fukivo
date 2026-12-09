package com.example.panelceviri.ui.history

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.panelceviri.domain.history.HistoryGrouping
import com.example.panelceviri.domain.model.LibraryUpdate
import com.example.panelceviri.domain.model.ReadingHistory
import com.example.panelceviri.ui.reader.StreamChapterRequest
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

    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.clearMessage()
    }

    Scaffold(
        modifier = modifier,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Column {
                TabRow(selectedTabIndex = selectedTab) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text("Geçmiş") },
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text("Güncellemeler") },
                    )
                }
                if (selectedTab == 0) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Okuma geçmişi",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            enabled = state.history.isNotEmpty(),
                            onClick = { confirmClear = true },
                        ) {
                            Text("Temizle", color = MaterialTheme.colorScheme.error)
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Yeni bölümler",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            enabled = !state.updateRunning,
                            onClick = viewModel::runUpdates,
                        ) {
                            if (state.updateRunning) {
                                CircularProgressIndicator(
                                    modifier = Modifier.padding(end = 8.dp),
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.padding(end = 4.dp),
                                )
                            }
                            Text("Şimdi güncelle")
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
                            viewModel.showMessage("Kaynak eklentisi kurulu değil")
                        } else {
                            onOpenStream(request)
                        }
                    }
                },
                onDelete = viewModel::deleteHistory,
                modifier = Modifier.padding(innerPadding),
            )
        } else {
            UpdatesList(
                updates = state.updates,
                onOpen = onOpenManga,
                onDownload = viewModel::downloadUpdate,
                modifier = Modifier.padding(innerPadding),
            )
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Geçmişi temizle") },
            text = { Text("Yalnızca okuma geçmişi silinir; indirilen dosyalar korunur.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    viewModel.clearHistory()
                }) {
                    Text("Temizle", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("İptal") }
            },
        )
    }
}

@Composable
private fun HistoryList(
    entries: List<ReadingHistory>,
    onOpen: (ReadingHistory) -> Unit,
    onDelete: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (entries.isEmpty()) {
        EmptyState(text = "Henüz okuma geçmişi yok", modifier = modifier)
        return
    }
    val groups = HistoryGrouping.group(entries)
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 12.dp),
    ) {
        groups.forEach { group ->
            item(key = "history-${group.label}") {
                Text(
                    text = group.label,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            items(group.entries, key = { "history-${it.id}" }) { entry ->
                HistoryRow(entry = entry, onClick = { onOpen(entry) }, onDelete = { onDelete(entry.id) })
                HorizontalDivider()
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
        shape = RoundedCornerShape(0.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.mangaTitle,
                    style = MaterialTheme.typography.bodyLarge,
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
                Text(
                    text = progressText(entry),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Filled.Delete,
                    contentDescription = "Geçmişten sil",
                )
            }
        }
    }
}

private fun progressText(entry: ReadingHistory): String {
    val pages = if (entry.pageCount > 0) entry.pageCount else 0
    val page = (entry.lastPageIndex + 1).coerceAtLeast(1)
    val suffix = if (entry.isLocal) "indirilen" else "stream"
    return if (pages > 0) "$page / $pages · $suffix" else suffix
}

@Composable
private fun UpdatesList(
    updates: List<LibraryUpdate>,
    onOpen: (LibraryUpdate) -> Unit,
    onDownload: (LibraryUpdate) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (updates.isEmpty()) {
        EmptyState(text = "Yeni bölüm yok", modifier = modifier)
        return
    }
    val grouped = updates
        .sortedByDescending { it.chapter.discoveredAt }
        .groupBy { dayLabel(it.chapter.discoveredAt) }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 12.dp),
    ) {
        grouped.forEach { (label, dayUpdates) ->
            item(key = "updates-$label") {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            items(dayUpdates, key = { "update-${it.chapter.id}" }) { update ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpen(update) },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = update.manga.title,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = update.chapter.name,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        TextButton(onClick = { onDownload(update) }) { Text("İndir") }
                        TextButton(onClick = { onOpen(update) }) { Text("Aç") }
                    }
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun EmptyState(text: String, modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text = text, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun dayLabel(timestamp: Long): String {
    val zone = ZoneId.systemDefault()
    val day = Instant.ofEpochMilli(timestamp).atZone(zone).toLocalDate()
    val today = Instant.now().atZone(zone).toLocalDate()
    return HistoryGrouping.dayLabel(day, today)
}
