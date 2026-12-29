package com.fukivo.app.ui.library

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fukivo.app.data.analysis.KoharuHealthResult
import com.fukivo.app.data.analysis.KoharuProgress
import com.fukivo.app.ui.settings.SettingsSegmentedSelector
import kotlin.math.roundToInt
import androidx.compose.ui.res.stringResource
import com.fukivo.app.R

/** Koharu sheet kapsamı: tüm sayfalar veya tek sayfa. */
enum class KoharuPageScope {
    ALL,
    SINGLE,
}

/** Canlı durum rozeti tonu. */
enum class KoharuBridgeStatus {
    READY,
    KOHARU_CLOSED,
    BRIDGE_DISABLED,
    UNREACHABLE,
}

fun koharuBridgeStatus(
    bridgeEnabled: Boolean,
    health: KoharuHealthResult?,
): KoharuBridgeStatus = when {
    !bridgeEnabled -> KoharuBridgeStatus.BRIDGE_DISABLED
    health == KoharuHealthResult.Ready -> KoharuBridgeStatus.READY
    health == KoharuHealthResult.BridgeUpKoharuClosed -> KoharuBridgeStatus.KOHARU_CLOSED
    else -> KoharuBridgeStatus.UNREACHABLE
}

fun koharuBridgeStatusLabel(
    bridgeEnabled: Boolean,
    health: KoharuHealthResult?,
): String = when (koharuBridgeStatus(bridgeEnabled, health)) {
    KoharuBridgeStatus.READY -> "Hazır"
    KoharuBridgeStatus.KOHARU_CLOSED -> "Koharu kapalı"
    KoharuBridgeStatus.BRIDGE_DISABLED -> "Köprü kapalı"
    KoharuBridgeStatus.UNREACHABLE -> "Ulaşılamadı"
}

/** Sheet'te sayfa numarasını geçerli aralığa taşır. */
internal fun koharuInitialPageNumber(requested: Int, pageCount: Int): Int =
    requested.coerceIn(1, pageCount.coerceAtLeast(1))

/** Tek sayfa kapsamında 0 tabanlı dizin; tüm sayfalarda null. */
internal fun koharuSelectedPageIndex(
    scope: KoharuPageScope,
    pageNumber: Int,
    pageCount: Int,
): Int? = if (scope == KoharuPageScope.SINGLE) {
    koharuInitialPageNumber(pageNumber, pageCount) - 1
} else {
    null
}

/** Kısmi tamamlanma bilgi çubuğu metni. */
internal fun koharuResumeBadgeText(completed: Int, total: Int): String =
    "$completed / $total sayfa tamamlandı"

/** Tüm sayfalar bittiğinde rozet metni. */
internal fun koharuCompletedBadgeText(completed: Int, total: Int): String =
    "Tamamlandı ($completed/$total)"

/** Kapsamda kalan işlem varsa "Kaldığın yerden devam et" aksiyonu seçilir. */
internal fun koharuActionLabel(
    completed: Int,
    total: Int,
    allScope: Boolean,
): String = when {
    !allScope -> "Tümünü çalıştır"
    total > 0 && completed >= total -> "Baştan çalıştır"
    completed > 0 -> "Kaldığın yerden devam et"
    else -> "Tümünü çalıştır"
}

/** Tüm sayfalar bittiyse aksiyon baştan çalıştırır (skipCompleted = false). */
internal fun koharuActionSkipCompleted(completed: Int, total: Int): Boolean =
    !(total > 0 && completed >= total)

/** Bölüm menüsünden açılan Koharu alt sayfası. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KoharuBridgeSheet(
    chapterTitle: String,
    pageCount: Int,
    bridgeEnabled: Boolean,
    health: KoharuHealthResult?,
    running: Boolean,
    message: String?,
    messageIsError: Boolean,
    onDismiss: () -> Unit,
    onRefreshHealth: () -> Unit,
    onRunPipeline: (pageIndex: Int?, stages: Set<String>, skipCompleted: Boolean) -> Unit,
    onClearDetection: (pageIndex: Int?) -> Unit,
    onClearTranslations: (pageIndex: Int?) -> Unit,
    initialScope: KoharuPageScope = KoharuPageScope.ALL,
    initialPageNumber: Int = 1,
    singleScopeLabel: String = "",
    progress: KoharuProgress? = null,
    onCancel: () -> Unit = {},
    onPause: () -> Unit = {},
    onResume: () -> Unit = {},
    completedPages: Int = 0,
) {
    val maxPage = pageCount.coerceAtLeast(1)
    val completed = completedPages.coerceIn(0, maxPage)
    val allCompleted = maxPage > 0 && completed >= maxPage
    val partiallyCompleted = completed > 0 && completed < maxPage
    val defaultSkipCompleted = koharuActionSkipCompleted(completed, maxPage)
    val fullStages = linkedSetOf("detect", "recognize", "inpaint", "translate")
    // İşlem sürüyor veya duraklatıldı: kapsam/aşama/temizleme butonları kilitli.
    val operationActive = running || progress != null
    var scope by remember(initialScope) { mutableStateOf(initialScope) }
    var pageNumber by remember(initialPageNumber) {
        mutableStateOf(koharuInitialPageNumber(initialPageNumber, maxPage))
    }
    var confirmClearDetection by remember { mutableStateOf(false) }
    var confirmClearTranslations by remember { mutableStateOf(false) }
    val currentPage = koharuInitialPageNumber(pageNumber, maxPage)
    val selectedPageIndex = koharuSelectedPageIndex(scope, pageNumber, maxPage)
    val allPagesLabel = stringResource(R.string.library_koharu_scope_all)
    val singlePageLabel = singleScopeLabel.ifBlank {
        stringResource(R.string.library_koharu_single_page)
    }
    val scopeLabel = if (scope == KoharuPageScope.ALL) {
        allPagesLabel
    } else {
        stringResource(R.string.library_koharu_scope_page, currentPage)
    }
    val status = koharuBridgeStatus(bridgeEnabled, health)
    val statusLabel = stringResource(
        when (status) {
            KoharuBridgeStatus.READY -> R.string.library_koharu_status_ready
            KoharuBridgeStatus.KOHARU_CLOSED -> R.string.library_koharu_status_closed
            KoharuBridgeStatus.BRIDGE_DISABLED -> R.string.library_koharu_status_bridge_disabled
            KoharuBridgeStatus.UNREACHABLE -> R.string.library_koharu_status_unreachable
        },
    )
    val badgeContainer = when (status) {
        KoharuBridgeStatus.READY -> MaterialTheme.colorScheme.primaryContainer
        KoharuBridgeStatus.BRIDGE_DISABLED -> MaterialTheme.colorScheme.surfaceContainerHighest
        KoharuBridgeStatus.KOHARU_CLOSED,
        KoharuBridgeStatus.UNREACHABLE,
        -> MaterialTheme.colorScheme.errorContainer
    }
    val badgeContent = when (status) {
        KoharuBridgeStatus.READY -> MaterialTheme.colorScheme.onPrimaryContainer
        KoharuBridgeStatus.BRIDGE_DISABLED -> MaterialTheme.colorScheme.onSurface
        KoharuBridgeStatus.KOHARU_CLOSED,
        KoharuBridgeStatus.UNREACHABLE,
        -> MaterialTheme.colorScheme.onErrorContainer
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.library_koharu_pipeline),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        text = chapterTitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = badgeContainer,
                ) {
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = badgeContent,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }

            progress?.let { active ->
                KoharuProgressCard(
                    progress = active,
                    onCancel = onCancel,
                    onPause = onPause,
                    onResume = onResume,
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!bridgeEnabled) {
                    Text(
                        text = stringResource(R.string.library_bridge_off_enable_it_in_settings),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Text(
                        text = stringResource(R.string.library_the_koharu_server_on_the_pc_is_used_over_wi_fi),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                }
                TextButton(
                    onClick = onRefreshHealth,
                    enabled = !operationActive,
                ) {
                    Text(stringResource(R.string.library_refresh_status))
                }
            }

            Text(
                text = stringResource(R.string.library_scope),
                style = MaterialTheme.typography.titleSmall,
            )
            SettingsSegmentedSelector(
                options = KoharuPageScope.entries,
                selected = scope,
                label = { option ->
                    if (option == KoharuPageScope.ALL) allPagesLabel else singlePageLabel
                },
                onSelect = { scope = it },
                enabled = !operationActive,
            )
            if (scope == KoharuPageScope.SINGLE) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { pageNumber = (currentPage - 1).coerceAtLeast(1) },
                        enabled = !operationActive && currentPage > 1,
                    ) {
                        Text("-")
                    }
                    Text(
                        text = stringResource(R.string.library_koharu_page_of, currentPage, maxPage),
                        style = MaterialTheme.typography.labelLarge,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(
                        onClick = { pageNumber = (currentPage + 1).coerceAtMost(maxPage) },
                        enabled = !operationActive && currentPage < maxPage,
                    ) {
                        Text("+")
                    }
                }
            }

            if (completed > 0) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (allCompleted) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = if (allCompleted) {
                            stringResource(
                                R.string.library_koharu_completed_badge,
                                completed,
                                maxPage,
                            )
                        } else {
                            stringResource(
                                R.string.library_koharu_resume_badge,
                                completed,
                                maxPage,
                            )
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = if (allCompleted) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }

            Text(
                text = stringResource(R.string.library_pipeline),
                style = MaterialTheme.typography.titleSmall,
            )
            Button(
                onClick = {
                    onRunPipeline(selectedPageIndex, fullStages, defaultSkipCompleted)
                },
                enabled = bridgeEnabled && !operationActive,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    stringResource(
                        when {
                            scope != KoharuPageScope.ALL -> R.string.library_koharu_action_run_all
                            allCompleted -> R.string.library_koharu_action_restart
                            completed > 0 -> R.string.library_koharu_action_resume
                            else -> R.string.library_koharu_action_run_all
                        },
                    ),
                )
            }
            if (partiallyCompleted && scope == KoharuPageScope.ALL) {
                OutlinedButton(
                    onClick = {
                        onRunPipeline(selectedPageIndex, fullStages, false)
                    },
                    enabled = bridgeEnabled && !operationActive,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.library_koharu_restart_button))
                }
            }
            OutlinedButton(
                onClick = {
                    onRunPipeline(
                        selectedPageIndex,
                        linkedSetOf("detect", "recognize"),
                        defaultSkipCompleted,
                    )
                },
                enabled = bridgeEnabled && !operationActive,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.library_detection_ocr_only))
            }
            OutlinedButton(
                onClick = {
                    onRunPipeline(
                        selectedPageIndex,
                        linkedSetOf("inpaint", "translate"),
                        defaultSkipCompleted,
                    )
                },
                enabled = bridgeEnabled && !operationActive,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.library_inpaint_translate_only))
            }

            Text(
                text = stringResource(R.string.library_cleanup),
                style = MaterialTheme.typography.titleSmall,
            )
            OutlinedButton(
                onClick = { confirmClearDetection = true },
                enabled = !operationActive,
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.library_clear_koharu_detection_ocr))
            }
            OutlinedButton(
                onClick = { confirmClearTranslations = true },
                enabled = !operationActive,
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.library_clear_koharu_translations))
            }

            if (running && progress == null) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    text = stringResource(R.string.library_koharu_pipeline_is_running),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            message?.let { text ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (messageIsError) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (messageIsError) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
        }
    }

    if (confirmClearDetection) {
        AlertDialog(
            onDismissRequest = { confirmClearDetection = false },
            title = { Text(stringResource(R.string.library_clear_koharu_detection_ocr_2)) },
            text = {
                Text(
                    stringResource(
                        R.string.library_koharu_clear_detection_message,
                        scopeLabel,
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClearDetection = false
                        onClearDetection(selectedPageIndex)
                    },
                ) {
                    Text(stringResource(R.string.library_clear))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearDetection = false }) {
                    Text(stringResource(R.string.library_cancel))
                }
            },
        )
    }

    if (confirmClearTranslations) {
        AlertDialog(
            onDismissRequest = { confirmClearTranslations = false },
            title = { Text(stringResource(R.string.library_clear_koharu_translations_2)) },
            text = {
                Text(
                    stringResource(
                        R.string.library_koharu_clear_translations_message,
                        scopeLabel,
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClearTranslations = false
                        onClearTranslations(selectedPageIndex)
                    },
                ) {
                    Text(stringResource(R.string.library_clear))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearTranslations = false }) {
                    Text(stringResource(R.string.library_cancel))
                }
            },
        )
    }
}

/** İlerleme oranı 0..1; toplam bilinmiyorsa 0. */
internal fun koharuProgressFraction(progress: KoharuProgress): Float =
    if (progress.totalCount > 0) {
        (progress.completedCount.toFloat() / progress.totalCount).coerceIn(0f, 1f)
    } else {
        0f
    }

/** İlerleme kartının alt metni: "X / Y sayfa (%NN)". */
internal fun koharuProgressText(progress: KoharuProgress, fraction: Float): String =
    "${progress.completedCount} / ${progress.totalCount} sayfa " +
        "(%${(fraction * 100).roundToInt()})"

/** Canlı Koharu ilerleme kartı: başlık, yüzde, animasyonlu bar, Duraklat/Devam et ve İptal. */
@Composable
fun KoharuProgressCard(
    progress: KoharuProgress,
    onCancel: () -> Unit,
    onPause: () -> Unit = {},
    onResume: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val animatedFraction by animateFloatAsState(
        targetValue = koharuProgressFraction(progress),
        animationSpec = tween(durationMillis = 400),
        label = "koharu-progress",
    )
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = if (progress.isPaused) {
                    stringResource(R.string.library_koharu_paused)
                } else {
                    stringResource(R.string.library_koharu_is_running)
                },
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(
                    R.string.library_koharu_progress_text,
                    progress.completedCount,
                    progress.totalCount,
                    "%${(animatedFraction * 100).roundToInt()}",
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = progress.stageLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            LinearProgressIndicator(
                progress = { animatedFraction },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                if (progress.isPaused) {
                    FilledTonalButton(
                        onClick = onResume,
                        enabled = !progress.isCancelling,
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
                        onClick = onPause,
                        enabled = !progress.isCancelling,
                    ) {
                        Text(stringResource(R.string.library_pause))
                    }
                }
                TextButton(
                    onClick = onCancel,
                    enabled = !progress.isCancelling,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(if (progress.isCancelling) stringResource(R.string.library_cancelling) else stringResource(R.string.library_cancel_2))
                }
            }
        }
    }
}
