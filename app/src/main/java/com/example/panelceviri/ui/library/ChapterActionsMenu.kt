package com.example.panelceviri.ui.library

import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable

/**
 * Bölüm satırı menüsündeki baloncuk/çeviri aksiyonları.
 *
 * - "Baloncukları tara (OCR)": cihaz içi analiz kuyruğa girer.
 * - "Çevir": 10-a'da analizi yürütür (çeviri katmanı 10-c), ağ çağrısı yapmaz.
 * - "Çeviriyi temizle": OCR/kutular korunur, bölüm ANALYZED olur.
 * - "Algılamayı (OCR) temizle": onay diyaloğundan sonra tam sıfırlama, bölüm RAW.
 */
@Composable
fun ChapterActionsMenuItems(
    onScan: () -> Unit,
    onTranslate: () -> Unit,
    onClearTranslation: () -> Unit,
    onClearDetection: () -> Unit,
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
