package com.fukivo.app.ui.reader

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fukivo.app.R
import com.fukivo.app.domain.analysis.BubbleType
import com.fukivo.app.domain.analysis.DetectedBubble

/** Baloncuk türü renkleri: BUBBLE mavi, FREE_TEXT yeşil, SFX turuncu. */
fun bubbleTypeColor(type: BubbleType): Color = when (type) {
    BubbleType.BUBBLE -> Color(0xFF2196F3)
    BubbleType.FREE_TEXT -> Color(0xFF4CAF50)
    BubbleType.SFX -> Color(0xFFFF9800)
}

/**
 * Sayfa görseli üzerine baloncuk katmanı (okuma sırası numaralarıyla).
 * Kutu tıklaması tek detay/düzenleme diyaloğunu açar.
 */
@Composable
fun BubbleOverlay(
    bubbles: List<DetectedBubble>,
    pageWidth: Int,
    pageHeight: Int,
    pagerFit: Boolean,
    onBubbleClick: (DetectedBubble) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (pageWidth <= 0 || pageHeight <= 0) return
    BoxWithConstraints(modifier = modifier) {
        val density = LocalDensity.current
        val containerWidthPx = with(density) { maxWidth.toPx() }.toInt().coerceAtLeast(1)
        val containerHeightPx = with(density) { maxHeight.toPx() }.toInt().coerceAtLeast(1)
        val transform = if (pagerFit) {
            ImageToScreenTransform.fit(pageWidth, pageHeight, containerWidthPx, containerHeightPx)
        } else {
            ImageToScreenTransform.fillWidth(pageWidth, pageHeight, containerWidthPx)
        }
        for (bubble in bubbles) {
            val rect = transform.pageToScreen(bubble.box)
            val widthDp = with(density) { rect.width.toDp() }
            val heightDp = with(density) { rect.height.toDp() }
            val xDp = with(density) { rect.left.toDp() }
            val yDp = with(density) { rect.top.toDp() }
            Box(
                modifier = Modifier
                    .absoluteOffset(x = xDp, y = yDp)
                    .size(width = widthDp, height = heightDp)
                    .border(2.dp, bubbleTypeColor(bubble.effectiveType))
                    .clickable { onBubbleClick(bubble) },
            ) {
                if (bubble.readingOrder > 0) {
                    Text(
                        text = bubble.readingOrder.toString(),
                        color = bubbleTypeColor(bubble.effectiveType),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(2.dp),
                    )
                }
            }
        }
    }
}

/**
 * Tek baloncuk detay/düzenleme diyaloğu. Uygulamada üst üste ikinci bir
 * AlertDialog açılmaz; tüm düzenleme bu tek diyalogdan yapılır.
 */
@Composable
fun BubbleDetailDialog(
    bubble: DetectedBubble,
    onDismiss: () -> Unit,
    onSave: (DetectedBubble) -> Unit,
) {
    var ocrText by remember(bubble.id) { mutableStateOf(bubble.ocrText.orEmpty()) }
    var translateOverride by remember(bubble.id) {
        mutableStateOf(bubble.translateOverride.orEmpty())
    }
    var selectedType by remember(bubble.id) { mutableStateOf(bubble.effectiveType) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.bubble_overlay_title, bubble.readingOrder)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = stringResource(
                        R.string.bubble_overlay_meta,
                        bubble.effectiveType.name,
                        bubble.detectionSource.name,
                        bubble.ocrConfidence?.let { "%.2f".format(it) } ?: "—",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
                    BubbleType.entries.forEach { type ->
                        FilterChip(
                            selected = selectedType == type,
                            onClick = { selectedType = type },
                            label = { Text(type.name) },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = ocrText,
                    onValueChange = { ocrText = it },
                    label = { Text(stringResource(R.string.bubble_ocr_text)) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 5,
                )
                if (!bubble.ocrRawText.isNullOrBlank() && bubble.ocrRawText != ocrText) {
                    TextButton(onClick = { ocrText = bubble.ocrRawText }) {
                        Text(stringResource(R.string.bubble_revert_raw))
                    }
                    Text(
                        text = stringResource(R.string.bubble_overlay_raw, bubble.ocrRawText.orEmpty()),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = translateOverride,
                    onValueChange = { translateOverride = it },
                    label = { Text(stringResource(R.string.bubble_overlay_translation_fix_label)) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 1,
                    maxLines = 3,
                )
                if (!bubble.translatedText.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.bubble_overlay_translation, bubble.translatedText.orEmpty()),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        bubble.copy(
                            type = selectedType,
                            manualType = selectedType,
                            isManual = true,
                            ocrText = ocrText.ifBlank { null },
                            translateOverride = translateOverride.ifBlank { null },
                            isTranslationManual = translateOverride.isNotBlank(),
                        ),
                    )
                    onDismiss()
                },
            ) { Text(stringResource(R.string.library_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.reader_close)) }
        },
    )
}

/** Debug sekmesi renk açıklaması. */
@Composable
fun BubbleLegend(modifier: Modifier = Modifier) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        BubbleType.entries.forEach { type ->
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .border(2.dp, bubbleTypeColor(type))
                    .padding(end = 4.dp),
            )
            Text(
                text = "${type.name}  ",
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}
