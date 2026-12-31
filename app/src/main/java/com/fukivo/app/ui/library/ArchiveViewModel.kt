package com.fukivo.app.ui.library

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fukivo.app.data.archive.ArchiveExportRequest
import com.fukivo.app.data.archive.ArchiveExportSelection
import com.fukivo.app.data.archive.ArchiveExporter
import com.fukivo.app.data.archive.ArchiveFormat
import com.fukivo.app.data.archive.ArchiveImportProgress
import com.fukivo.app.R
import com.fukivo.app.data.archive.ArchiveImporter
import com.fukivo.app.ui.locale.AppLocaleManager
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Arşiv dışa/içe aktarma sırasında gösterilen geçici UI durumu. */
data class ArchiveUiState(
    val busy: Boolean = false,
    val title: String = "",
    val detail: String = "",
    val message: String? = null,
    val error: String? = null,
)

/**
 * `.cbz`/`.ptz` ve görsel klasörü dışa/içe aktarma akışını yönetir.
 * Ağır iş [ArchiveExporter]/[ArchiveImporter] içinde IO üzerinde çalışır;
 * burada yalnız kullanıcıya gösterilen durum tutulur.
 */
@HiltViewModel
class ArchiveViewModel @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
    private val exporter: ArchiveExporter,
    private val importer: ArchiveImporter,
) : ViewModel() {

    private fun str(id: Int, vararg args: Any): String =
        AppLocaleManager.localizedContext(context).getString(id, *args)

    private val _shareIntent = MutableStateFlow<android.content.Intent?>(null)
    val shareIntent: StateFlow<android.content.Intent?> = _shareIntent.asStateFlow()

    fun consumeShareIntent() {
        _shareIntent.value = null
    }

    /**
     * Seçimi `drive_export/` altında geçici dosyaya yazar ve Drive'a gönderme
     * intent'ini yayınlar (UI `startActivity` eder). Mevcut yerel dışa aktarım
     * akışı aynen korunur.
     */
    fun exportToDrive(
        selection: ArchiveExportSelection,
        format: ArchiveFormat,
        suggestedName: String,
    ) {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update {
                it.copy(
                    busy = true,
                    title = str(R.string.archive_drive_preparing),
                    detail = suggestedName,
                    message = null,
                    error = null,
                )
            }
            try {
                val file = com.fukivo.app.data.files.DriveTransferHelper
                    .prepareExportCacheFile(context, suggestedName)
                val result = exporter.exportToFile(
                    outFile = file,
                    request = ArchiveExportRequest(
                        selection = selection,
                        format = format,
                        suggestedName = suggestedName,
                    ),
                ) { completed, total ->
                    _state.update { it.copy(detail = str(R.string.archive_pages_progress, completed, total)) }
                }
                _state.update {
                    it.copy(
                        busy = false,
                        detail = "",
                        message = str(R.string.archive_drive_ready, result.chapterCount, result.pageCount),
                    )
                }
                _shareIntent.value = com.fukivo.app.data.files.DriveTransferHelper
                    .buildDriveExportIntent(
                        context = context,
                        file = file,
                        mimeType = "application/octet-stream",
                        title = suggestedName,
                    )
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (throwable: Throwable) {
                _state.update {
                    it.copy(
                        busy = false,
                        detail = "",
                        error = throwable.message ?: str(R.string.archive_drive_failed),
                    )
                }
            }
        }
    }

    private val _state = MutableStateFlow(ArchiveUiState())
    val state: StateFlow<ArchiveUiState> = _state.asStateFlow()

    fun export(
        target: Uri,
        selection: ArchiveExportSelection,
        format: ArchiveFormat,
        suggestedName: String,
    ) {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update {
                it.copy(
                    busy = true,
                    title = str(R.string.archive_exporting),
                    detail = suggestedName,
                    message = null,
                    error = null,
                )
            }
            try {
                val result = exporter.export(
                    target = target,
                    request = ArchiveExportRequest(
                        selection = selection,
                        format = format,
                        suggestedName = suggestedName,
                    ),
                ) { completed, total ->
                    _state.update { it.copy(detail = str(R.string.archive_pages_progress, completed, total)) }
                }
                _state.update {
                    it.copy(
                        busy = false,
                        detail = "",
                        message = str(R.string.archive_exported, result.chapterCount, result.pageCount),
                    )
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (throwable: Throwable) {
                _state.update {
                    it.copy(
                        busy = false,
                        detail = "",
                        error = throwable.message ?: str(R.string.archive_export_failed),
                    )
                }
            }
        }
    }

    fun importArchives(uris: List<Uri>, targetFolderId: Long?) {
        if (uris.isEmpty() || _state.value.busy) return
        viewModelScope.launch {
            _state.update {
                it.copy(
                    busy = true,
                    title = str(R.string.archive_importing),
                    detail = str(R.string.archive_opening_archive),
                    message = null,
                    error = null,
                )
            }
            var chapters = 0
            var pages = 0
            val failures = mutableListOf<String>()
            uris.forEach { uri ->
                runCatching {
                    importer.importArchive(
                        uri = uri,
                        targetFolderId = targetFolderId,
                        fallbackName = str(R.string.archive_imported_archive_name),
                        onProgress = ::publishProgress,
                    )
                }.onSuccess { result ->
                    chapters += result.chapterCount
                    pages += result.pageCount
                }.onFailure { throwable ->
                    if (throwable is CancellationException) throw throwable
                    failures += throwable.message ?: str(R.string.archive_import_failed)
                }
            }
            finishImport(chapters, pages, failures)
        }
    }

    fun importFolder(treeUri: Uri, targetFolderId: Long?) {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update {
                it.copy(
                    busy = true,
                    title = str(R.string.archive_importing),
                    detail = str(R.string.archive_scanning_folder),
                    message = null,
                    error = null,
                )
            }
            var chapters = 0
            var pages = 0
            val failures = mutableListOf<String>()
            runCatching {
                importer.importFolderTree(
                    treeUri = treeUri,
                    targetFolderId = targetFolderId,
                    fallbackName = str(R.string.archive_imported_folder_name),
                    onProgress = ::publishProgress,
                )
            }.onSuccess { result ->
                chapters += result.chapterCount
                pages += result.pageCount
            }.onFailure { throwable ->
                if (throwable is CancellationException) throw throwable
                failures += throwable.message ?: str(R.string.archive_folder_failed)
            }
            finishImport(chapters, pages, failures)
        }
    }

    fun clearTransient() {
        _state.update { it.copy(message = null, error = null) }
    }

    private fun publishProgress(progress: ArchiveImportProgress) {
        _state.update {
            it.copy(
                detail = if (progress.total > 0) {
                    str(R.string.archive_progress_detail, progress.stage, progress.completed, progress.total)
                } else {
                    progress.stage
                },
            )
        }
    }

    private fun finishImport(chapters: Int, pages: Int, failures: List<String>) {
        _state.update {
            it.copy(
                busy = false,
                detail = "",
                message = if (chapters > 0) {
                    str(R.string.archive_imported, chapters, pages)
                } else {
                    null
                },
                error = failures.firstOrNull()?.let { message ->
                    if (failures.size > 1) str(R.string.archive_error_more, message, failures.size - 1) else message
                },
            )
        }
    }
}
