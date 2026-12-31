package com.fukivo.app.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.fukivo.app.R
import com.fukivo.app.data.archive.ArchiveExportSelection
import com.fukivo.app.data.archive.ArchiveFormat

/** Diyalogdan sonra hangi seçimin, hangi adla dışa aktarılacağı. */
data class ArchiveExportTarget(
    val selection: ArchiveExportSelection,
    val suggestedBaseName: String,
)

/** Biçim seçildikten sonra SAF belgesi oluşturulurken kullanılan istek. */
data class PendingArchiveExport(
    val target: ArchiveExportTarget,
    val format: ArchiveFormat,
) {
    val fileName: String
        get() {
            val safe = com.fukivo.app.domain.library.LibraryNaming
                .sanitizeName(target.suggestedBaseName)
                .ifBlank { "arsiv" }
            return "$safe.${format.extension}"
        }
}

/** Dışa aktarma biçimi seçimi: `.cbz` yalnız görseller, `.ptz` çeviri verisiyle. */
@Composable
fun ArchiveFormatDialog(
    onDismiss: () -> Unit,
    onSelect: (ArchiveFormat) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.archive_export_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.archive_export_message),
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedButton(
                    onClick = { onSelect(ArchiveFormat.CBZ) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.archive_export_cbz))
                }
                OutlinedButton(
                    onClick = { onSelect(ArchiveFormat.PTZ) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.archive_export_ptz))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.library_cancel))
            }
        },
    )
}

/** İçe aktarma kaynağı: arşiv dosyası(ları), SAF görsel klasörü veya Google Drive. */
@Composable
fun ArchiveImportSourceDialog(
    onDismiss: () -> Unit,
    onPickArchive: () -> Unit,
    onPickFolder: () -> Unit,
    onPickDrive: () -> Unit = {},
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.archive_import_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.archive_import_message),
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedButton(
                    onClick = onPickArchive,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.archive_import_archive))
                }
                OutlinedButton(
                    onClick = onPickFolder,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.archive_import_folder))
                }
                OutlinedButton(
                    onClick = onPickDrive,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.archive_import_drive))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.library_cancel))
            }
        },
    )
}

/** Dışa aktarma hedefi: yerel SAF belgesi veya Google Drive. */
@Composable
fun ArchiveExportDestinationDialog(
    onDismiss: () -> Unit,
    onLocal: () -> Unit,
    onDrive: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.archive_export_destination_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onLocal, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.archive_export_local))
                }
                OutlinedButton(onClick = onDrive, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.archive_export_drive))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.library_cancel))
            }
        },
    )
}

/** İşlem sürerken gösterilen, kapatılamayan ilerleme diyaloğu. */
@Composable
fun ArchiveBusyDialog(title: String, detail: String) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text(title.ifBlank { stringResource(R.string.archive_busy_title) }) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                if (detail.isNotBlank()) {
                    Text(text = detail, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {},
    )
}
