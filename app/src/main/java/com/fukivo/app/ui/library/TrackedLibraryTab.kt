@file:OptIn(ExperimentalFoundationApi::class)

package com.fukivo.app.ui.library

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.fukivo.app.domain.model.LibraryCategory
import com.fukivo.app.domain.model.LibraryMangaCard
import com.fukivo.app.domain.model.LibrarySort
import com.fukivo.app.ui.components.ModernEmptyState

@Composable
fun TrackedLibraryTab(
    viewModel: TrackedLibraryViewModel,
    onOpenManga: (LibraryMangaCard) -> Unit,
    modifier: Modifier = Modifier,
    downloadBadgeCount: Int = 0,
    onOpenDownloads: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var showCreateCategory by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<LibraryCategory?>(null) }
    var renameInputTarget by remember { mutableStateOf<LibraryCategory?>(null) }
    var deleteTarget by remember { mutableStateOf<LibraryCategory?>(null) }
    var showAssign by remember { mutableStateOf(false) }
    var sortMenuOpen by remember { mutableStateOf(false) }

    LaunchedEffect(state.notice) {
        if (state.notice != null) viewModel.clearNotice()
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = state.query,
                onValueChange = viewModel::setQuery,
                modifier = Modifier.weight(1f),
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                placeholder = { Text("Kitaplıkta ara") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.88f),
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.88f),
                ),
            )
            Box {
                IconButton(onClick = { sortMenuOpen = true }) {
                    Icon(Icons.AutoMirrored.Filled.List, contentDescription = "Sırala")
                }
                DropdownMenu(expanded = sortMenuOpen, onDismissRequest = { sortMenuOpen = false }) {
                    LibrarySort.entries.forEach { sort ->
                        DropdownMenuItem(
                            text = { Text(sortLabel(sort)) },
                            leadingIcon = if (state.sort == sort) {
                                { Icon(Icons.Filled.Check, contentDescription = null) }
                            } else {
                                null
                            },
                            onClick = {
                                sortMenuOpen = false
                                viewModel.setSort(sort)
                            },
                        )
                    }
                }
            }
            DownloadsBadgeIcon(count = downloadBadgeCount, onClick = onOpenDownloads)
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CategoryPill(
                name = "Tümü",
                selected = state.selectedCategoryId == null,
                onClick = { viewModel.selectCategory(null) },
                onLongClick = null,
            )
            state.categories.forEach { category ->
                CategoryPill(
                    name = category.name,
                    selected = state.selectedCategoryId == category.id,
                    onClick = { viewModel.selectCategory(category.id) },
                    onLongClick = if (category.isDefault) {
                        null
                    } else {
                        { renameTarget = category }
                    },
                )
            }
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.88f),
            ) {
                IconButton(
                    onClick = { showCreateCategory = true },
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = "Kategori ekle")
                }
            }
        }

        if (state.isSelectionMode) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${state.selectedMangaIds.size} seçili",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { showAssign = true }) { Text("Kategori") }
                TextButton(onClick = { viewModel.markSelectedRead(true) }) { Text("Okundu") }
                TextButton(onClick = { viewModel.markSelectedRead(false) }) { Text("Okunmadı") }
                TextButton(onClick = viewModel::removeSelected) {
                    Text("Kaldır", color = MaterialTheme.colorScheme.error)
                }
                IconButton(onClick = viewModel::clearSelection) {
                    Icon(Icons.Filled.Close, contentDescription = "Seçimi temizle")
                }
            }
        }

        when {
            !state.isLoaded -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }

            state.visibleCards.isEmpty() -> {
                val noCards = state.cards.isEmpty()
                ModernEmptyState(
                    icon = Icons.Filled.Search,
                    title = if (noCards) "Takip edilen seri yok" else "Sonuç bulunamadı",
                    description = if (noCards) {
                        "Kaynaklardan seri takip ettiğinizde burada görünür."
                    } else {
                        "Arama veya kategori filtresini değiştirin."
                    },
                    actionLabel = if (noCards) "Kategori ekle" else "Filtreyi temizle",
                    onAction = {
                        if (noCards) {
                            showCreateCategory = true
                        } else {
                            viewModel.setQuery("")
                            viewModel.selectCategory(null)
                        }
                    },
                )
            }

            else -> {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 108.dp),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(state.visibleCards, key = { it.manga.id }) { card ->
                        TrackedMangaCard(
                            card = card,
                            assets = viewModel.imageAssets(card.manga.sourceRuntimeId),
                            selected = card.manga.id in state.selectedMangaIds,
                            selectionMode = state.isSelectionMode,
                            onClick = {
                                if (state.isSelectionMode) {
                                    viewModel.toggleSelection(card.manga.id)
                                } else {
                                    onOpenManga(card)
                                }
                            },
                            onLongClick = { viewModel.toggleSelection(card.manga.id) },
                        )
                    }
                }
            }
        }
    }

    if (showCreateCategory) {
        CategoryNameDialog(
            title = "Yeni kategori",
            initialName = "",
            confirmLabel = "Oluştur",
            onDismiss = { showCreateCategory = false },
            onConfirm = { name ->
                showCreateCategory = false
                viewModel.createCategory(name)
            },
        )
    }

    renameTarget?.let { category ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text(category.name) },
            text = { Text("Bu kategoriyi yeniden adlandırabilir veya silebilirsiniz.") },
            confirmButton = {
                TextButton(onClick = {
                    renameTarget = null
                    renameInputTarget = category
                }) { Text("Yeniden adlandır") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        renameTarget = null
                        deleteTarget = category
                    }) {
                        Text("Sil", color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = { renameTarget = null }) { Text("İptal") }
                }
            },
        )
    }

    renameInputTarget?.let { category ->
        CategoryNameDialog(
            title = "Kategoriyi yeniden adlandır",
            initialName = category.name,
            confirmLabel = "Kaydet",
            onDismiss = { renameInputTarget = null },
            onConfirm = { name ->
                renameInputTarget = null
                viewModel.renameCategory(category.id, name)
            },
        )
    }

    deleteTarget?.let { category ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Kategoriyi sil") },
            text = {
                Text("Seriler başka kategoride değilse Varsayılan kategorisine taşınır.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteTarget = null
                        viewModel.deleteCategory(category.id)
                    },
                ) {
                    Text("Sil", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("İptal") }
            },
        )
    }

    if (showAssign) {
        CategoryPickerDialog(
            categories = state.categories,
            initialSelection = emptySet(),
            onDismiss = { showAssign = false },
            onConfirm = { ids ->
                showAssign = false
                viewModel.assignCategories(ids)
            },
        )
    }
}

@Composable
private fun CategoryPill(
    name: String,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
) {
    Surface(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        shape = RoundedCornerShape(50),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.88f)
        },
    ) {
        Text(
            text = name,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun TrackedMangaCard(
    card: LibraryMangaCard,
    assets: SourceImageAssets?,
    selected: Boolean,
    selectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val context = LocalContext.current
    val manga = card.manga
    val cover = manga.coverUrl
    val request = remember(cover, assets) {
        cover?.let { url ->
            ImageRequest.Builder(context)
                .data(url)
                .apply { assets?.let { headers(it.headers) } }
                .crossfade(true)
                .build()
        }
    }

    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.88f))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(6.dp)
                .aspectRatio(0.7f)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            if (request != null) {
                if (assets != null) {
                    AsyncImage(
                        model = request,
                        contentDescription = manga.title,
                        imageLoader = assets.imageLoader,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    AsyncImage(
                        model = request,
                        contentDescription = manga.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            } else {
                Text(
                    text = manga.title.take(1).uppercase(),
                    style = MaterialTheme.typography.headlineMedium,
                )
            }

            if (manga.sourceMissing) {
                Surface(
                    color = Color.Black.copy(alpha = 0.6f),
                    modifier = Modifier.align(Alignment.BottomStart),
                ) {
                    Text(
                        text = "Kaynak yok",
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }

            if (card.unreadCount > 0) {
                Surface(
                    color = MaterialTheme.colorScheme.primary,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp),
                ) {
                    Text(
                        text = card.unreadCount.toString(),
                        color = MaterialTheme.colorScheme.onPrimary,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }

            if (selectionMode) {
                Checkbox(
                    checked = selected,
                    onCheckedChange = { onClick() },
                    modifier = Modifier.align(Alignment.TopStart),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = manga.title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp),
        )
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun CategoryNameDialog(
    title: String,
    initialName: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                label = { Text("Kategori adı") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank(),
                onClick = { onConfirm(name) },
            ) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("İptal") }
        },
    )
}

@Composable
fun CategoryPickerDialog(
    categories: List<LibraryCategory>,
    initialSelection: Set<Long>,
    onDismiss: () -> Unit,
    onConfirm: (Set<Long>) -> Unit,
) {
    var selected by remember(initialSelection, categories) { mutableStateOf(initialSelection) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Kategoriler") },
        text = {
            Column {
                categories.forEach { category ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .combinedClickable(
                                onClick = {
                                    selected = if (category.id in selected) {
                                        selected - category.id
                                    } else {
                                        selected + category.id
                                    }
                                },
                                onLongClick = null,
                            )
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = category.id in selected,
                            onCheckedChange = { checked ->
                                selected = if (checked) selected + category.id else selected - category.id
                            },
                        )
                        Text(category.name)
                    }
                }
                Text(
                    text = "Hiçbiri seçilmezse Varsayılan kullanılır.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(selected) }) { Text("Kaydet") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("İptal") }
        },
    )
}

private fun sortLabel(sort: LibrarySort): String = when (sort) {
    LibrarySort.ALPHABETICAL -> "Alfabetik"
    LibrarySort.LAST_READ -> "Son okunan"
    LibrarySort.LAST_UPDATED -> "Son güncellenen"
    LibrarySort.UNREAD_COUNT -> "Okunmamış sayısı"
}
