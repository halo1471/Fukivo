package com.example.panelceviri.ui.library

import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable

/**
 * Bölüm satırı menüsündeki baloncuk/çeviri aksiyonları.
 *
 * - "Baloncukları tara (OCR)": cihaz içi analiz kuyruğa girer.
 * - "Çevir": gerçek çeviri kuyruğuna alır; motor yoksa uyarı gösterilir.
 * - "Koharu (PC Bridge)": PC köprüsü işlem hattı sayfasını açar.
 * - "Çeviriyi temizle": OCR/kutular korunur, bölüm ANALYZED olur.
 * - "Algılamayı (OCR) temizle": onay diyaloğundan sonra tam sıfırlama, bölüm RAW.
 * - "Dışa aktar": bölümü `.cbz`/`.ptz` arşivi olarak kaydeder.
 * - "Sayfaları akıllı dilimle": webtoon sayfalarını güvenli dilimlere böler (SmartStitch).
 */
@Composable
fun ChapterActionsMenuItems(
    onScan: () -> Unit,
    onTranslate: () -> Unit,
    onClearTranslation: () -> Unit,
    onClearDetection: () -> Unit,
    onExport: () -> Unit = {},
    onSmartStitch: () -> Unit = {},
    onKoharuBridge: () -> Unit = {},
    koharuBridgeEnabled: Boolean = true,
) {
    DropdownMenuItem(
        text = { Text("Baloncukları tara (OCR)") },
        onClick = onScan,
    )
    DropdownMenuItem(
        text = { Text("Çevir") },
        onClick = onTranslate,
    )
    DropdownMenuItem(
        text = {
            Column {
                Text("Koharu (PC Bridge)")
                if (!koharuBridgeEnabled) {
                    Text(
                        text = "Köprü kapalı — Ayarlar'dan açın",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        leadingIcon = {
            Icon(
                imageVector = Icons.Filled.Build,
                contentDescription = null,
            )
        },
        onClick = onKoharuBridge,
    )
    DropdownMenuItem(
        text = { Text("Dışa aktar") },
        onClick = onExport,
    )
    DropdownMenuItem(
        text = { Text("Sayfaları akıllı dilimle (SmartStitch)") },
        onClick = onSmartStitch,
    )
    DropdownMenuItem(
        text = { Text("Çeviriyi temizle") },
        onClick = onClearTranslation,
    )
    DropdownMenuItem(
        text = {
            Text(
                text = "Algılamayı (OCR) temizle",
                color = MaterialTheme.colorScheme.error,
            )
        },
        onClick = onClearDetection,
    )
}
