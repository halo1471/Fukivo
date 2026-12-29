package com.fukivo.app.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.List
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fukivo.app.domain.model.Chapter
import androidx.compose.ui.res.stringResource
import com.fukivo.app.R

/** Bölüm sheet'inde gösterilen durum rozeti; null ise rozet çizilmez. */
data class ChapterActionsStatus(
    val label: String,
    val tone: ChapterBadgeTone,
)

/** Sheet başlığındaki kısa bilgi: sayfa etiketi ve varsa durum rozeti. */
fun chapterActionsSummary(pagesLabel: String, status: ChapterActionsStatus?): String =
    buildString {
        append(pagesLabel)
        status?.label?.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
    }

/**
 * Bölüm satırındaki "⋮" menüsünün yerini alan modern M3 alt sayfası.
 *
 * Tüm aksiyonlar callback olarak dışarıdan gelir; satıra dokununca sheet
 * önce kapanır, sonra aksiyon çalışır. Sheet açıkken liste kaymaz
 * (ModalBottomSheet varsayılanı), içerik uzunsa kendi içinde kayar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChapterActionsSheet(
    chapter: Chapter,
    status: ChapterActionsStatus?,
    activeOperation: Boolean = false,
    koharuBridgeEnabled: Boolean,
    onCancelOperation: () -> Unit = {},
    onDismiss: () -> Unit,
    onScan: () -> Unit,
    onTranslate: () -> Unit,
    onAnalyzeAndTranslate: () -> Unit = {},
    onKoharu: () -> Unit,
    onSmartStitch: () -> Unit,
    onExport: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onClearTranslation: () -> Unit,
    onClearDetection: () -> Unit,
    onDelete: () -> Unit,
) {
    // Her satır: önce kapat, sonra mevcut aksiyonu çalıştır.
    fun action(block: () -> Unit): () -> Unit = {
        onDismiss()
        block()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 20.dp),
        ) {
            // Başlık
            Text(
                text = chapter.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Text(
                text = chapterActionsSummary(
                    pagesLabel = stringResource(R.string.library_pages, chapter.pageCount),
                    status = status,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Spacer(Modifier.size(16.dp))

            if (activeOperation) {
                ChapterActionsGroup(title = stringResource(R.string.library_in_progress)) {
                    ChapterActionRow(
                        icon = Icons.Rounded.Close,
                        title = stringResource(R.string.library_cancel_operation),
                        subtitle = stringResource(R.string.library_completed_pages_are_kept),
                        contentColor = MaterialTheme.colorScheme.error,
                        onClick = action(onCancelOperation),
                    )
                }
                Spacer(Modifier.size(12.dp))
            }

            // Grup 1: Çeviri & Algılama
            ChapterActionsGroup(title = stringResource(R.string.library_translation_detection)) {
                ChapterActionRow(
                    icon = Icons.Rounded.PlayArrow,
                    title = stringResource(R.string.library_detect_translate),
                    subtitle = stringResource(R.string.library_runs_on_device_ocr_and_translation_in_one_step),
                    onClick = action(onAnalyzeAndTranslate),
                )
                ChapterActionsDivider()
                ChapterActionRow(
                    icon = Icons.Rounded.Search,
                    title = stringResource(R.string.library_scan_bubbles_ocr),
                    onClick = action(onScan),
                )
                ChapterActionsDivider()
                ChapterActionRow(
                    icon = Icons.AutoMirrored.Rounded.Send,
                    title = stringResource(R.string.library_translate),
                    onClick = action(onTranslate),
                )
                ChapterActionsDivider()
                ChapterActionRow(
                    icon = Icons.Rounded.Build,
                    title = stringResource(R.string.library_koharu_pc_bridge),
                    badge = if (koharuBridgeEnabled) stringResource(R.string.library_ready) else stringResource(R.string.library_off),
                    badgeIsActive = koharuBridgeEnabled,
                    showChevron = true,
                    onClick = action(onKoharu),
                )
            }
            Spacer(Modifier.size(12.dp))

            // Grup 2: Bölüm Araçları
            ChapterActionsGroup(title = stringResource(R.string.library_chapter_tools)) {
                ChapterActionRow(
                    icon = Icons.Rounded.List,
                    title = stringResource(R.string.library_smart_slice_pages_smartstitch),
                    onClick = action(onSmartStitch),
                )
                ChapterActionsDivider()
                ChapterActionRow(
                    icon = Icons.Rounded.Share,
                    title = stringResource(R.string.library_export),
                    onClick = action(onExport),
                )
                ChapterActionsDivider()
                ChapterActionRow(
                    icon = Icons.Rounded.Edit,
                    title = stringResource(R.string.library_rename),
                    onClick = action(onRename),
                )
                ChapterActionsDivider()
                ChapterActionRow(
                    icon = Icons.AutoMirrored.Rounded.ArrowForward,
                    title = stringResource(R.string.library_move),
                    onClick = action(onMove),
                )
            }
            Spacer(Modifier.size(12.dp))

            // Grup 3: Temizleme & Silme
            ChapterActionsGroup(
                title = stringResource(R.string.library_cleanup_delete),
                container = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f),
            ) {
                ChapterActionRow(
                    icon = Icons.Rounded.Refresh,
                    title = stringResource(R.string.library_clear_translation),
                    subtitle = stringResource(R.string.library_detection_is_preserved),
                    contentColor = MaterialTheme.colorScheme.error,
                    onClick = action(onClearTranslation),
                )
                ChapterActionsDivider()
                ChapterActionRow(
                    icon = Icons.Rounded.Clear,
                    title = stringResource(R.string.library_clear_detection_ocr),
                    subtitle = stringResource(R.string.library_all_boxes_and_ocr_data_are_deleted),
                    contentColor = MaterialTheme.colorScheme.error,
                    onClick = action(onClearDetection),
                )
                ChapterActionsDivider()
                ChapterActionRow(
                    icon = Icons.Rounded.Delete,
                    title = stringResource(R.string.library_delete),
                    contentColor = MaterialTheme.colorScheme.error,
                    onClick = action(onDelete),
                )
            }
        }
    }
}

/** Sheet içindeki tonal grup: başlık + 20.dp köşeli kart. */
@Composable
private fun ChapterActionsGroup(
    title: String,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    content: @Composable () -> Unit,
) {
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = container,
        ) {
            Column { content() }
        }
    }
}

/** Satırlar arası, ikon hizasına girintili ince ayırıcı. */
@Composable
private fun ChapterActionsDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 68.dp),
        thickness = 1.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
    )
}

/**
 * Tek aksiyon satırı. Sol ikon rozeti her satırda sabit 40.dp,
 * böylece tüm satırların başlıkları aynı hizada başlar.
 */
@Composable
private fun ChapterActionRow(
    icon: ImageVector,
    title: String,
    onClick: () -> Unit,
    subtitle: String? = null,
    badge: String? = null,
    badgeIsActive: Boolean = false,
    showChevron: Boolean = false,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(
                    if (contentColor == MaterialTheme.colorScheme.error) {
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (contentColor == MaterialTheme.colorScheme.error) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSecondaryContainer
                },
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!badge.isNullOrBlank()) {
            Spacer(Modifier.width(8.dp))
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = if (badgeIsActive) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHighest
                },
            ) {
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (badgeIsActive) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }
        if (showChevron) {
            Spacer(Modifier.width(4.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
