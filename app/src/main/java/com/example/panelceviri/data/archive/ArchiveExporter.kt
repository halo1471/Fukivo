package com.example.panelceviri.data.archive

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed interface ArchiveExportSelection {
    data class Chapters(val chapterIds: List<Long>) : ArchiveExportSelection
    data class FolderTree(val folderId: Long) : ArchiveExportSelection
}

data class ArchiveExportRequest(
    val selection: ArchiveExportSelection,
    val format: ArchiveFormat,
    val suggestedName: String,
)

data class ArchiveExportResult(
    val chapterCount: Int,
    val pageCount: Int,
    val entryCount: Int,
)

/**
 * SAF hedefine stream ederek `.cbz` / `.ptz` yazar. Orijinal sayfa dosyaları
 * salt okunur; tüm çıktı tek bir ZIP akışıdır.
 */
@Singleton
class ArchiveExporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val source: ArchiveChapterSource,
) {

    suspend fun export(
        target: Uri,
        request: ArchiveExportRequest,
        onProgress: (completedPages: Int, totalPages: Int) -> Unit = { _, _ -> },
    ): ArchiveExportResult = withContext(Dispatchers.IO) {
        val prepared = prepare(request)
        var completed = 0
        try {
            val output = context.contentResolver.openOutputStream(target, "w")
                ?: throw ArchiveFormatException("Seçilen hedefe yazılamıyor")
            output.use { stream ->
                ArchiveZipWriter.write(prepared.plan, stream) { done, total ->
                    completed = done
                    onProgress(done, total)
                }
            }
        } catch (throwable: Throwable) {
            deletePartialDocument(target)
            throw throwable
        }
        resultOf(prepared, completed, onProgress)
    }

    /**
     * Aynı dışa aktarımı yerel [outFile]'a yazar (Google Drive'a gönderme akışı
     * için). Mevcut [export] davranışı değişmez.
     */
    suspend fun exportToFile(
        outFile: File,
        request: ArchiveExportRequest,
        onProgress: (completedPages: Int, totalPages: Int) -> Unit = { _, _ -> },
    ): ArchiveExportResult = withContext(Dispatchers.IO) {
        val prepared = prepare(request)
        outFile.parentFile?.mkdirs()
        var completed = 0
        outFile.outputStream().buffered().use { stream ->
            ArchiveZipWriter.write(prepared.plan, stream) { done, total ->
                completed = done
                onProgress(done, total)
            }
        }
        resultOf(prepared, completed, onProgress)
    }

    private data class PreparedExport(
        val plan: ArchiveExportPlan,
        val chapterCount: Int,
    )

    private suspend fun prepare(request: ArchiveExportRequest): PreparedExport {
        val planRequest = when (val selection = request.selection) {
            is ArchiveExportSelection.Chapters -> {
                val chapters = source.loadSelectedChapters(selection.chapterIds)
                require(chapters.isNotEmpty()) { "Dışa aktarılacak bölüm yok" }
                ArchiveExportPlanRequest(
                    chapters = chapters,
                    format = request.format,
                    singleChapterAtRoot = chapters.size == 1,
                )
            }

            is ArchiveExportSelection.FolderTree -> {
                val tree = source.loadFolderTree(selection.folderId)
                require(tree.chapters.isNotEmpty()) { "Klasörde dışa aktarılacak bölüm yok" }
                ArchiveExportPlanRequest(
                    chapters = tree.chapters,
                    format = request.format,
                    emptyFolders = tree.emptyFolders,
                )
            }
        }
        return PreparedExport(
            plan = ArchiveExportPlanBuilder.build(planRequest),
            chapterCount = planRequest.chapters.size,
        )
    }

    private fun resultOf(
        prepared: PreparedExport,
        completed: Int,
        onProgress: (Int, Int) -> Unit,
    ): ArchiveExportResult = ArchiveExportResult(
        chapterCount = prepared.chapterCount,
        pageCount = prepared.plan.pageCount,
        entryCount = prepared.plan.entries.size,
    ).also {
        if (completed == 0 && prepared.plan.pageCount > 0) {
            onProgress(prepared.plan.pageCount, prepared.plan.pageCount)
        }
    }

    /** İptal/hata durumunda yarım SAF belgesini silmeye çalışır; başarısızlık yutulur. */
    fun deletePartialDocument(uri: Uri) {
        runCatching {
            if (uri.scheme == "content") {
                DocumentsContract.deleteDocument(context.contentResolver, uri)
            }
        }
    }
}
