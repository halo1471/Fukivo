package com.example.panelceviri.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.example.panelceviri.domain.analysis.BubbleType
import com.example.panelceviri.domain.analysis.DetectedBubble
import com.example.panelceviri.domain.render.CleanMethod
import java.io.File

/**
 * Tam ekran baloncuk düzenleyici: kutu sürükle/boyutlandır/ekle/sil,
 * tür değiştirme, translateOverride, ham metne dönme, sayfa onayı (APPROVED)
 * ve "Sayfa Sınırı" diyaloğu. Tek diyalog kullanılır.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PageBubbleEditorScreen(
    onBack: () -> Unit,
    initialBoundaryOpen: Boolean = false,
    modifier: Modifier = Modifier,
    viewModel: PageBubbleEditorViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var showBoundaryDialog by remember { mutableStateOf(initialBoundaryOpen) }
    val context = LocalContext.current

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (state.isApproved) {
                            "Baloncuk düzenleyici (onaylı)"
                        } else {
                            "Baloncuk düzenleyici"
                        },
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri")
                    }
                },
                actions = {
                    TextButton(onClick = { showBoundaryDialog = true }) {
                        Text("Sayfa Sınırı")
                    }
                    TextButton(onClick = viewModel::togglePageApproved) {
                        Text(if (state.isApproved) "Onayı kaldır" else "Sayfayı onayla")
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (state.isLoading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                return@Column
            }
            if (state.error != null) {
                Text(state.error!!, color = MaterialTheme.colorScheme.error)
                return@Column
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Sayfa ${state.pageIndex} · ${state.bubbles.count { !it.isIgnored }} baloncuk",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Button(onClick = viewModel::addBubble) { Text("Kutu ekle") }
            }

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(Color.Black.copy(alpha = 0.08f)),
            ) {
                val density = LocalDensity.current
                val containerWidthPx = with(density) { maxWidth.toPx() }.toInt().coerceAtLeast(1)
                val containerHeightPx = with(density) { maxHeight.toPx() }.toInt().coerceAtLeast(1)
                val transform = remember(state.pageWidth, state.pageHeight, containerWidthPx, containerHeightPx) {
                    ImageToScreenTransform.fit(
                        state.pageWidth,
                        state.pageHeight,
                        containerWidthPx,
                        containerHeightPx,
                    )
                }
                val request = remember(state.pagePath) {
                    ImageRequest.Builder(context)
                        .data(File(state.pagePath))
                        .size(
                            containerWidthPx.coerceAtLeast(1),
                            containerHeightPx.coerceAtLeast(1),
                        )
                        .crossfade(true)
                        .build()
                }
                SubcomposeAsyncImage(
                    model = request,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    loading = {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    },
                    error = {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("Sayfa görseli yüklenemedi")
                        }
                    },
                )
                for (bubble in state.bubbles.filter { !it.isIgnored }) {
                    EditableBubbleBox(
                        bubble = bubble,
                        transform = transform,
                        selected = bubble.id == state.selectedId,
                        onSelect = { viewModel.select(bubble.id) },
                        onMove = { moved -> viewModel.updateBubbleLocal(moved) },
                        onResize = { resized -> viewModel.updateBubbleLocal(resized) },
                        onDragEnd = { finished -> viewModel.persistBubble(finished) },
                    )
                }
                // 10-b önizleme: temizlenmiş yama (+metin) ya da maske gösterimi.
                val preview = state.preview
                if (state.previewEnabled && preview != null && preview.bubbleId == state.selectedId) {
                    val previewBitmap = remember(preview, state.showMask) {
                        if (state.showMask) viewModel.tintedMaskBitmap() ?: preview.patchBitmap
                        else preview.patchBitmap
                    }
                    TranslationRenderOverlay(
                        items = listOf(
                            TranslationRenderItem(
                                patchKey = "preview:${preview.bubbleId}",
                                patchBitmap = previewBitmap,
                                cropRect = preview.cropRect,
                                innerRect = preview.innerRect,
                                clipRect = preview.clipRect,
                                lines = if (state.showMask) emptyList() else preview.lines,
                                fontSizeSp = preview.fontSizeSp,
                                lineSpacing = preview.lineSpacing,
                                isOverflow = preview.isOverflow,
                            ),
                        ),
                        pageWidth = state.pageWidth,
                        pageHeight = state.pageHeight,
                        pagerFit = true,
                        showText = !state.showMask,
                        showOverflowIndicator = true,
                        font = state.overlayFont,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            state.selected?.let { bubble ->
                BubbleEditorPanel(
                    bubble = bubble,
                    onTypeChange = { type -> viewModel.changeType(bubble.id, type) },
                    onSaveText = { text ->
                        val updated = bubble.copy(ocrText = text.ifBlank { null }, isManual = true)
                        viewModel.updateBubbleLocal(updated)
                        viewModel.persistBubble(updated)
                    },
                    onRevertToRaw = { viewModel.revertToRawText(bubble.id) },
                    onSaveOverride = { text ->
                        val updated = bubble.copy(
                            translateOverride = text.ifBlank { null },
                            isTranslationManual = text.isNotBlank(),
                        )
                        viewModel.updateBubbleLocal(updated)
                        viewModel.persistBubble(updated)
                    },
                    onDelete = { viewModel.deleteBubble(bubble.id) },
                    onToggleIgnored = { viewModel.setIgnored(bubble.id, !bubble.isIgnored) },
                    previewEnabled = state.previewEnabled,
                    showMask = state.showMask,
                    previewInProgress = state.previewInProgress,
                    previewError = state.previewError,
                    onPreviewEnabledChange = viewModel::setPreviewEnabled,
                    onShowMaskChange = { show -> viewModel.setShowMask(show) },
                    onRefreshPreview = viewModel::refreshPreview,
                    onManualFontSizeSave = { size -> viewModel.setManualFontSize(bubble.id, size) },
                    onCleanMethodChange = { method -> viewModel.setCleanMethod(bubble.id, method) },
                )
            }
        }
    }

    if (showBoundaryDialog) {
        PageBoundaryDialog(
            pageIndex = state.pageIndex,
            stitches = state.stitches,
            onDismiss = { showBoundaryDialog = false },
            onApprove = { groupId, approved -> viewModel.approveStitch(groupId, approved) },
            onDelete = { groupId -> viewModel.deleteStitch(groupId) },
        )
    }
}

@Composable
private fun EditableBubbleBox(
    bubble: DetectedBubble,
    transform: ImageToScreenTransform,
    selected: Boolean,
    onSelect: () -> Unit,
    onMove: (DetectedBubble) -> Unit,
    onResize: (DetectedBubble) -> Unit,
    onDragEnd: (DetectedBubble) -> Unit,
) {
    val density = LocalDensity.current
    val currentBubble by rememberUpdatedState(bubble)
    val rect = transform.pageToScreen(bubble.box)
    val widthDp = with(density) { rect.width.toDp() }
    val heightDp = with(density) { rect.height.toDp() }
    val xDp = with(density) { rect.left.toDp() }
    val yDp = with(density) { rect.top.toDp() }
    val color = bubbleTypeColor(bubble.effectiveType)

    Box(
        modifier = Modifier
            .offset(x = xDp, y = yDp)
            .size(width = widthDp, height = heightDp)
            .background(if (selected) color.copy(alpha = 0.18f) else Color.Transparent)
            .border(if (selected) 3.dp else 2.dp, color)
            .pointerInput(bubble.id) {
                detectTapGestures(onTap = { onSelect() })
            }
            .pointerInput(bubble.id) {
                detectDragGestures(
                    onDragStart = { onSelect() },
                    onDragEnd = { onDragEnd(currentBubble) },
                    onDragCancel = { onDragEnd(currentBubble) },
                ) { change, dragAmount ->
                    change.consume()
                    val latest = currentBubble
                    val moved = latest.copy(box = transform.moveBox(latest.box, dragAmount))
                    onMove(moved)
                }
            },
    ) {
        Text(
            text = bubble.readingOrder.toString(),
            color = color,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(2.dp),
        )
        // Boyutlandırma tutamacı (sağ alt köşe).
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .size(20.dp)
                .background(color.copy(alpha = 0.85f))
                .pointerInput(bubble.id) {
                    detectDragGestures(
                        onDragStart = { onSelect() },
                        onDragEnd = { onDragEnd(currentBubble) },
                        onDragCancel = { onDragEnd(currentBubble) },
                    ) { change, dragAmount ->
                        change.consume()
                        val latest = currentBubble
                        val resized = latest.copy(box = transform.resizeBox(latest.box, dragAmount))
                        onResize(resized)
                    }
                },
        )
    }
}

@Composable
private fun BubbleEditorPanel(
    bubble: DetectedBubble,
    onTypeChange: (BubbleType) -> Unit,
    onSaveText: (String) -> Unit,
    onRevertToRaw: () -> Unit,
    onSaveOverride: (String) -> Unit,
    onDelete: () -> Unit,
    onToggleIgnored: () -> Unit,
    previewEnabled: Boolean = false,
    showMask: Boolean = false,
    previewInProgress: Boolean = false,
    previewError: String? = null,
    onPreviewEnabledChange: (Boolean) -> Unit = {},
    onShowMaskChange: (Boolean) -> Unit = {},
    onRefreshPreview: () -> Unit = {},
    onManualFontSizeSave: (Float?) -> Unit = {},
    onCleanMethodChange: (CleanMethod) -> Unit = {},
) {
    var ocrText by remember(bubble.id, bubble.ocrRawText) {
        mutableStateOf(bubble.ocrText.orEmpty())
    }
    var overrideText by remember(bubble.id) {
        mutableStateOf(bubble.translateOverride.orEmpty())
    }
    var manualFontText by remember(bubble.id) {
        mutableStateOf(bubble.manualFontSizeSp?.toString().orEmpty())
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "#${bubble.readingOrder} · ${bubble.effectiveType.name} · ${bubble.detectionSource.name}",
            style = MaterialTheme.typography.titleSmall,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            BubbleType.entries.forEach { type ->
                FilterChip(
                    selected = bubble.effectiveType == type,
                    onClick = { onTypeChange(type) },
                    label = { Text(type.name) },
                )
            }
        }
        OutlinedTextField(
            value = ocrText,
            onValueChange = { ocrText = it },
            label = { Text("OCR metni") },
            modifier = Modifier.fillMaxWidth(),
            minLines = 2,
            maxLines = 4,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onSaveText(ocrText) }) { Text("Metni kaydet") }
            if (!bubble.ocrRawText.isNullOrBlank() && bubble.ocrRawText != bubble.ocrText) {
                TextButton(
                    onClick = {
                        onRevertToRaw()
                        ocrText = bubble.ocrRawText.orEmpty()
                    },
                ) { Text("Ham metne dön") }
            }
        }
        OutlinedTextField(
            value = overrideText,
            onValueChange = { overrideText = it },
            label = { Text("Çeviri düzeltmesi") },
            modifier = Modifier.fillMaxWidth(),
            minLines = 1,
            maxLines = 3,
        )
        Button(onClick = { onSaveOverride(overrideText) }) { Text("Düzeltmeyi kaydet") }

        Text(
            text = "Temizleme / Yerleştirme önizlemesi",
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(top = 4.dp),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = previewEnabled, onCheckedChange = onPreviewEnabledChange)
            Text("Önizlemeyi göster", modifier = Modifier.padding(start = 8.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Switch(checked = showMask, onCheckedChange = onShowMaskChange)
            Text("Maskeyi göster", modifier = Modifier.padding(start = 8.dp))
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(onClick = onRefreshPreview, enabled = !previewInProgress) {
                Text("Önizlemeyi yenile")
            }
            if (previewInProgress) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp))
            }
        }
        if (previewError != null) {
            Text(
                text = previewError,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        OutlinedTextField(
            value = manualFontText,
            onValueChange = { manualFontText = it },
            label = { Text("Manuel punto (sp, boş = otomatik)") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )
        TextButton(
            onClick = {
                onManualFontSizeSave(manualFontText.trim().toFloatOrNull())
            },
        ) { Text("Puntoyu kaydet") }
        Text(
            text = "Temizleme yöntemi",
            style = MaterialTheme.typography.labelLarge,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CleanMethod.entries.forEach { method ->
                FilterChip(
                    selected = (bubble.manualCleanMethod ?: CleanMethod.AUTO) == method,
                    onClick = { onCleanMethodChange(method) },
                    label = { Text(method.name) },
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onToggleIgnored) {
                Text(if (bubble.isIgnored) "Yoksaymayı kaldır" else "Yoksay")
            }
            TextButton(onClick = onDelete) {
                Text("Sil", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

/** Sayfa sınırı birleştirmeleri diyaloğu: "Bu sınır / Tüm sınırlar" çipleri + LazyColumn. */
@Composable
private fun PageBoundaryDialog(
    pageIndex: Int,
    stitches: List<com.example.panelceviri.domain.analysis.StitchedBubble>,
    onDismiss: () -> Unit,
    onApprove: (String, Boolean) -> Unit,
    onDelete: (String) -> Unit,
) {
    var thisBoundaryOnly by remember { mutableStateOf(true) }
    val filtered = if (thisBoundaryOnly) {
        stitches.filter { stitch ->
            stitch.parts.any { part ->
                part.pageIndex == pageIndex || part.pageIndex == pageIndex + 1
            }
        }
    } else {
        stitches
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sayfa Sınırı") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = thisBoundaryOnly,
                        onClick = { thisBoundaryOnly = true },
                        label = { Text("Bu sınır") },
                    )
                    FilterChip(
                        selected = !thisBoundaryOnly,
                        onClick = { thisBoundaryOnly = false },
                        label = { Text("Tüm sınırlar") },
                    )
                }
                if (filtered.isEmpty()) {
                    Text(
                        text = "Bu bölümde birleştirilmiş baloncuk yok.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp),
                    ) {
                        items(filtered, key = { it.groupId }) { stitch ->
                            Column(modifier = Modifier.padding(vertical = 6.dp)) {
                                Text(
                                    text = stitch.parts.joinToString(" + ") { "S.${it.pageIndex}" } +
                                        if (stitch.isApproved) " · onaylı" else "",
                                    style = MaterialTheme.typography.labelLarge,
                                )
                                Text(
                                    text = stitch.combinedOcrText ?: stitch.ocrRawText ?: "(metin yok)",
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 3,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(
                                        onClick = { onApprove(stitch.groupId, !stitch.isApproved) },
                                    ) {
                                        Text(if (stitch.isApproved) "Onayı kaldır" else "Onayla")
                                    }
                                    TextButton(onClick = { onDelete(stitch.groupId) }) {
                                        Text("Sil", color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Kapat") }
        },
    )
}
