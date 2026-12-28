@file:OptIn(ExperimentalLayoutApi::class)

package com.fukivo.app.ui.downloads

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fukivo.app.R
import com.fukivo.app.domain.download.DownloadQueueItem
import com.fukivo.app.domain.download.DownloadQueueStatus
import com.fukivo.app.domain.download.formatDownloadSpeed
import com.fukivo.app.ui.components.ModernEmptyState
import com.fukivo.app.ui.components.ModernIconBadge
import com.fukivo.app.ui.components.ModernStatusPill
import com.fukivo.app.ui.components.ModernTabBar

/**
 * İndirmeler ekranı sekmeleri. İleride "Çeviriler" sekmesi buraya eklenir;
 * tek sekme varken TabRow gösterilmez.
 */
enum class DownloadsTab(val label: String) {
    DOWNLOADS("İndirmeler"),
    TRANSLATIONS("Çeviriler"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    viewModel: DownloadsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var selectedTab by remember { mutableStateOf(DownloadsTab.DOWNLOADS) }
    val listState = rememberLazyListState()
    var draggingId by remember { mutableLongStateOf(-1L) }
    var dragTranslation by remember { mutableFloatStateOf(0f) }

    fun finishDrag() {
        val itemId = draggingId
        if (itemId >= 0L) {
            val visible = listState.layoutInfo.visibleItemsInfo
            val dragged = visible.firstOrNull { it.key == itemId }
            if (dragged != null) {
                val center = dragged.offset + dragged.size / 2 + dragTranslation.toInt()
                val target = visible.firstOrNull {
                    center in it.offset until (it.offset + it.size)
                }?.index ?: dragged.index
                if (target != dragged.index) {
                    viewModel.moveItemTo(itemId, target)
                }
            }
        }
        draggingId = -1L
        dragTranslation = 0f
    }

    Scaffold(
        modifier = modifier,
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text(selectedTab.label) },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Geri",
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                ),
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            if (DownloadsTab.entries.size > 1) {
                ModernTabBar(
                    tabs = DownloadsTab.entries.map { it.label },
                    selectedIndex = selectedTab.ordinal,
                    onSelect = { selectedTab = DownloadsTab.entries[it] },
                )
            }

            if (selectedTab == DownloadsTab.DOWNLOADS) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.88f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DownloadSettingsControls(
                            wifiOnly = state.wifiOnly,
                            maxConcurrentChapters = state.maxConcurrentChapters,
                            onWifiOnlyChange = viewModel::setWifiOnly,
                            onMaxConcurrentChange = viewModel::setMaxConcurrentChapters,
                        )
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            TextButton(
                                onClick = viewModel::pauseAll,
                                enabled = state.hasPausable,
                            ) { Text("Tümünü duraklat") }
                            TextButton(
                                onClick = viewModel::resumeAll,
                                enabled = state.hasResumable,
                            ) { Text("Tümünü sürdür") }
                            TextButton(
                                onClick = viewModel::clearCompleted,
                                enabled = state.hasCompleted,
                            ) { Text("Tamamlananları temizle") }
                        }
                    }
                }
            }

            if (selectedTab == DownloadsTab.TRANSLATIONS) {
                TranslationQueueList(
                    entries = state.translations,
                    onCancel = viewModel::cancelTranslation,
                    onRetry = viewModel::retryTranslation,
                )
            } else if (state.items.isEmpty()) {
                ModernEmptyState(
                    painter = painterResource(R.drawable.ic_download),
                    title = "İndirme yok",
                    description = "Kuyruğa bölüm eklediğinizde indirmeler burada görünür.",
                    actionLabel = if (onBack != null) "Geri dön" else null,
                    onAction = onBack,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    itemsIndexed(state.items, key = { _, item -> item.id }) { index, item ->
                        DownloadQueueRow(
                            item = item,
                            index = index,
                            itemCount = state.items.size,
                            dragging = draggingId == item.id,
                            dragTranslation = if (draggingId == item.id) dragTranslation else 0f,
                            onPause = { viewModel.pauseItem(item.id) },
                            onResume = { viewModel.resumeItem(item.id) },
                            onCancel = { viewModel.cancelItem(item.id) },
                            onRetry = { viewModel.retryItem(item.id) },
                            onSaveWithoutFailures = { viewModel.saveWithoutFailures(item.id) },
                            onMoveToFront = { viewModel.moveItemToFront(item.id) },
                            onMoveToEnd = { viewModel.moveItemToEnd(item.id) },
                            onMoveUp = { viewModel.moveItemTo(item.id, index - 1) },
                            onMoveDown = { viewModel.moveItemTo(item.id, index + 1) },
                            onDragStart = {
                                draggingId = item.id
                                dragTranslation = 0f
                            },
                            onDrag = { amountY -> dragTranslation += amountY },
                            onDragEnd = { finishDrag() },
                            onDragCancel = {
                                draggingId = -1L
                                dragTranslation = 0f
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TranslationQueueList(
    entries: List<com.fukivo.app.data.analysis.TranslationQueueEntry>,
    onCancel: (Long) -> Unit,
    onRetry: (Long) -> Unit,
) {
    if (entries.isEmpty()) {
        ModernEmptyState(
            icon = Icons.Filled.Refresh,
            title = "Çeviri/analiz kuyruğu boş",
            description = "Çeviri veya analiz başlatıldığında ilerleme burada görünür.",
            modifier = Modifier.fillMaxSize(),
        )
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(entries, key = { it.chapterId }) { entry ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.88f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = entry.chapterTitle.ifBlank { "Bölüm #${entry.chapterId}" },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    ModernStatusPill(
                        text = "${entry.stage} %${entry.percent}",
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    LinearProgressIndicator(
                        progress = { entry.percent.coerceIn(0, 100) / 100f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (entry.failedPageIndices.isNotEmpty()) {
                        Text(
                            text = "Hatalı sayfalar: ${entry.failedPageIndices.joinToString(", ")}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (entry.error != null || entry.failedPageIndices.isNotEmpty()) {
                        if (entry.error != null) {
                            Text(
                                text = entry.error,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { onRetry(entry.chapterId) }) {
                                Text(
                                    if (entry.failedPageIndices.isEmpty()) {
                                        "Tekrar dene"
                                    } else {
                                        "Hatalıları tekrar dene"
                                    },
                                )
                            }
                            TextButton(onClick = { onCancel(entry.chapterId) }) {
                                Text("Kapat")
                            }
                        }
                    } else {
                        TextButton(onClick = { onCancel(entry.chapterId) }) {
                            Text("İptal")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadQueueRow(
    item: DownloadQueueItem,
    index: Int,
    itemCount: Int,
    dragging: Boolean,
    dragTranslation: Float,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onSaveWithoutFailures: () -> Unit,
    onMoveToFront: () -> Unit,
    onMoveToEnd: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDragStart: () -> Unit,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
) {
    var menuOpen by remember(item.id) { mutableStateOf(false) }
    var failuresExpanded by remember(item.id) { mutableStateOf(false) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                translationY = if (dragging) dragTranslation else 0f
            }
            .pointerInput(item.id) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { onDragStart() },
                    onDrag = { change, amount ->
                        onDrag(amount.y)
                        change.consume()
                    },
                    onDragEnd = { onDragEnd() },
                    onDragCancel = { onDragCancel() },
                )
            },
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.88f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ModernIconBadge(
                icon = Icons.Filled.Menu,
                contentDescription = "Sıralamak için sürükle",
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Column(modifier = Modifier.weight(1f).padding(start = 10.dp)) {
                Text(
                    text = item.chapterName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.pageTitle.isNotBlank() && item.pageTitle != item.chapterName) {
                    Text(
                        text = item.pageTitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                ModernStatusPill(
                    text = item.statusLabel(),
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "Seçenekler")
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("En başa al") },
                        enabled = index > 0,
                        onClick = { menuOpen = false; onMoveToFront() },
                    )
                    DropdownMenuItem(
                        text = { Text("En sona al") },
                        enabled = index < itemCount - 1,
                        onClick = { menuOpen = false; onMoveToEnd() },
                    )
                    DropdownMenuItem(
                        text = { Text("Yukarı taşı") },
                        enabled = index > 0,
                        onClick = { menuOpen = false; onMoveUp() },
                    )
                    DropdownMenuItem(
                        text = { Text("Aşağı taşı") },
                        enabled = index < itemCount - 1,
                        onClick = { menuOpen = false; onMoveDown() },
                    )
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = progressText(item),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            if (item.status == DownloadQueueStatus.DOWNLOADING) {
                Text(
                    text = formatDownloadSpeed(item.speedBytesPerSecond),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (item.totalPages > 0) {
            LinearProgressIndicator(
                progress = { item.progressPercent / 100f },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (item.failures.isNotEmpty()) {
            TextButton(onClick = { failuresExpanded = !failuresExpanded }) {
                Text("Hatalı sayfalar (${item.failures.size})")
            }
            if (failuresExpanded) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    item.failures.forEach { failure ->
                        Text(
                            text = "Sayfa ${failure.index}: ${failure.reason}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }

        item.errorMessage?.takeIf { item.status == DownloadQueueStatus.FAILED }?.let { message ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when (item.status) {
                DownloadQueueStatus.DOWNLOADING, DownloadQueueStatus.PENDING ->
                    TextButton(onClick = onPause) { Text("Duraklat") }

                DownloadQueueStatus.PAUSED ->
                    TextButton(onClick = onResume) { Text("Sürdür") }

                DownloadQueueStatus.PARTIAL -> {
                    TextButton(onClick = onRetry) { Text("Tekrar dene") }
                    TextButton(onClick = onSaveWithoutFailures) { Text("Hatasızları kaydet") }
                }

                DownloadQueueStatus.FAILED ->
                    TextButton(onClick = onRetry) { Text("Tekrar dene") }

                DownloadQueueStatus.COMPLETED -> Unit
            }
            if (item.status != DownloadQueueStatus.COMPLETED) {
                TextButton(onClick = onCancel) {
                    Text("İptal", color = MaterialTheme.colorScheme.error)
                }
            }
        }
        }
    }
}

private fun DownloadQueueItem.statusLabel(): String {
    if (waitingForWifi) return "Wi-Fi bekleniyor"
    return when (status) {
        DownloadQueueStatus.PENDING -> "Bekliyor"
        DownloadQueueStatus.DOWNLOADING -> "İndiriliyor"
        DownloadQueueStatus.PAUSED -> "Duraklatıldı"
        DownloadQueueStatus.PARTIAL -> "Kısmi hatalı"
        DownloadQueueStatus.FAILED -> "Başarısız"
        DownloadQueueStatus.COMPLETED -> "Tamamlandı"
    }
}

private fun progressText(item: DownloadQueueItem): String =
    if (item.totalPages > 0) {
        "${item.downloadedPages}/${item.totalPages}"
    } else {
        "Hazırlanıyor"
    }
