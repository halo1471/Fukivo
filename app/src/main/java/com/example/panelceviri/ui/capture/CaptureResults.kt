package com.example.panelceviri.ui.capture

import android.graphics.Bitmap
import android.webkit.CookieManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.panelceviri.R
import com.example.panelceviri.data.capture.DataUriDecoder
import com.example.panelceviri.domain.capture.CaptureImage
import com.example.panelceviri.domain.capture.CaptureImageType
import com.example.panelceviri.domain.library.LibraryTree
import com.example.panelceviri.ui.library.FolderPickerDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Headers

@Composable
fun CaptureResultsContent(
    state: CaptureUiState,
    userAgent: String,
    onBack: () -> Unit,
    onToggleImage: (String) -> Unit,
    onToggleAll: () -> Unit,
    onMoveImage: (Int, Int) -> Unit,
    onChapterNameChanged: (String) -> Unit,
    onFolderSelected: (Long?) -> Unit,
    onCreateFolder: (String, (Long?) -> Unit) -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showFolderPicker by remember { mutableStateOf(false) }
    val rootLabel = stringResource(R.string.library_root)
    val folderLabel = remember(state.allFolders, state.targetFolderId) {
        val id = state.targetFolderId
        if (id == null) {
            null
        } else {
            LibraryTree.breadcrumb(state.allFolders, id)
                .joinToString(" / ") { folder -> folder.name }
                .ifBlank { null }
        }
    } ?: rootLabel

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.capture_back),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.capture_results_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = stringResource(
                        R.string.capture_selected_count,
                        state.selectedCount,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            TextButton(onClick = onToggleAll) {
                Text(
                    text = stringResource(
                        if (state.allSelected) {
                            R.string.capture_clear_all
                        } else {
                            R.string.capture_select_all
                        },
                    ),
                )
            }
        }

        HorizontalDivider()

        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            itemsIndexed(
                items = state.images,
                key = { _, image -> image.url },
            ) { index, image ->
                CaptureImageTile(
                    image = image,
                    position = index,
                    selected = image.url in state.selectedUrls,
                    pageUrl = state.pageUrl,
                    userAgent = userAgent,
                    onToggle = { onToggleImage(image.url) },
                    onMove = onMoveImage,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        Surface(tonalElevation = 3.dp) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = state.chapterName,
                    onValueChange = onChapterNameChanged,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(stringResource(R.string.capture_chapter_name)) },
                )

                OutlinedButton(
                    onClick = { showFolderPicker = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.capture_target_folder) + ": " + folderLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Text(
                    text = stringResource(R.string.capture_save_note),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Button(
                    onClick = onSave,
                    enabled = state.canSave,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                ) {
                    Text(stringResource(R.string.capture_save))
                }
            }
        }
    }

    if (showFolderPicker) {
        FolderPickerDialog(
            allFolders = state.allFolders,
            excludedIds = emptySet(),
            initialTargetId = state.targetFolderId,
            title = stringResource(R.string.capture_target_folder),
            targetLabel = stringResource(R.string.capture_target_folder),
            confirmLabel = stringResource(R.string.capture_choose),
            onDismiss = { showFolderPicker = false },
            onConfirm = { folderId ->
                showFolderPicker = false
                onFolderSelected(folderId)
            },
            onCreateFolder = onCreateFolder,
        )
    }
}

@Composable
private fun CaptureImageTile(
    image: CaptureImage,
    position: Int,
    selected: Boolean,
    pageUrl: String,
    userAgent: String,
    onToggle: () -> Unit,
    onMove: (Int, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (image.failed) {
        CaptureFailedTile(position = position, modifier = modifier)
        return
    }

    val context = LocalContext.current
    val density = LocalDensity.current
    val dragThreshold = with(density) { 130.dp.toPx() }
    var dragOffset by remember(image.url) { mutableFloatStateOf(0f) }
    var dragging by remember(image.url) { mutableStateOf(false) }
    val currentPosition by rememberUpdatedState(position)
    val currentOnMove by rememberUpdatedState(onMove)

    var dataBitmap by remember(image.url, image.type) { mutableStateOf<Bitmap?>(null) }
    var dataDecoding by remember(image.url, image.type) {
        mutableStateOf(image.type == CaptureImageType.DATA)
    }

    LaunchedEffect(image.url, image.type) {
        dataDecoding = image.type == CaptureImageType.DATA
        dataBitmap = if (image.type == CaptureImageType.DATA) {
            withContext(Dispatchers.Default) { DataUriDecoder.decode(image.url) }
        } else {
            null
        }
        dataDecoding = false
    }

    val request = remember(image.url, pageUrl, userAgent, image.type, image.noReferrer) {
        if (image.type == CaptureImageType.BLOB || image.type == CaptureImageType.DATA) {
            null
        } else {
            val headers = Headers.Builder().apply {
                // noReferrer ise Referer başlığı gönderilmez.
                if (!image.noReferrer && pageUrl.isNotBlank()) add("Referer", pageUrl)
                if (userAgent.isNotBlank()) add("User-Agent", userAgent)
                val cookie = runCatching {
                    CookieManager.getInstance().getCookie(image.url)
                }.getOrNull()
                if (!cookie.isNullOrBlank()) add("Cookie", cookie)
            }.build()

            ImageRequest.Builder(context)
                .data(image.url)
                .headers(headers)
                .crossfade(true)
                .build()
        }
    }

    Box(
        modifier = modifier
            .aspectRatio(0.72f)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .graphicsLayer {
                scaleX = if (dragging) 0.96f else 1f
                scaleY = if (dragging) 0.96f else 1f
                alpha = if (dragging) 0.85f else 1f
            }
            .zIndex(if (dragging) 1f else 0f)
            .pointerInput(image.url) {
                detectTapGestures(onTap = { onToggle() })
            }
            .pointerInput(image.url) {
                detectDragGesturesAfterLongPress(
                    onDragStart = {
                        dragging = true
                        dragOffset = 0f
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        dragOffset += dragAmount.y
                        if (dragOffset > dragThreshold) {
                            currentOnMove(currentPosition, currentPosition + 1)
                            dragOffset -= dragThreshold
                        } else if (dragOffset < -dragThreshold) {
                            currentOnMove(currentPosition, currentPosition - 1)
                            dragOffset += dragThreshold
                        }
                    },
                    onDragEnd = {
                        dragging = false
                        dragOffset = 0f
                    },
                    onDragCancel = {
                        dragging = false
                        dragOffset = 0f
                    },
                )
            },
    ) {
        when {
            dataBitmap != null -> {
                AsyncImage(
                    model = dataBitmap,
                    contentDescription = stringResource(R.string.capture_image_number, position + 1),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            request != null -> {
                AsyncImage(
                    model = request,
                    contentDescription = stringResource(R.string.capture_image_number, position + 1),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            image.type == CaptureImageType.DATA && dataDecoding -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                    )
                }
            }

            else -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(
                            if (image.type == CaptureImageType.DATA) {
                                R.string.capture_data_badge
                            } else {
                                R.string.capture_blob_badge
                            },
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (!selected) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.5f)),
            )
        }

        Surface(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(6.dp),
            shape = RoundedCornerShape(8.dp),
            color = Color.Black.copy(alpha = 0.65f),
        ) {
            Text(
                text = (position + 1).toString(),
                color = Color.White,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }

        Surface(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(6.dp),
            shape = CircleShape,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                Color.Black.copy(alpha = 0.45f)
            },
        ) {
            Box(
                modifier = Modifier.size(22.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .border(2.dp, Color.White, CircleShape),
                    )
                }
            }
        }

        if (image.isBlob) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp),
                shape = RoundedCornerShape(6.dp),
                color = Color.Black.copy(alpha = 0.65f),
            ) {
                Text(
                    text = stringResource(R.string.capture_blob_badge),
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
        }

        Icon(
            imageVector = Icons.Filled.Menu,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.85f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(6.dp)
                .size(16.dp),
        )
    }
}

/** Lazy yüklenemeyen sayfa için sırası korunan, seçilemeyen yer tutucu. */
@Composable
private fun CaptureFailedTile(
    position: Int,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .aspectRatio(0.72f)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = (position + 1).toString(),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(R.string.capture_failed_badge),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}
