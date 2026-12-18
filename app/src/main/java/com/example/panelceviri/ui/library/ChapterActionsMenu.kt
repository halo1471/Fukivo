package com.example.panelceviri.ui.library

import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable

/**
 * Bölüm satırı menüsündeki baloncuk/çeviri aksiyonları.
 *
 * - "Baloncukları tara (OCR)": cihaz içi analiz kuyruğa girer.
 * - "Çevir": gerçek çeviri kuyruğuna alır; motor yoksa uyarı gösterilir.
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
