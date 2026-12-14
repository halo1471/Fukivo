package com.example.panelceviri.data.archive

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import dagger.hilt.android.qualifiers.ApplicationContext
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
        val plan = ArchiveExportPlanBuilder.build(planRequest)
        var completed = 0
        try {
            val output = context.contentResolver.openOutputStream(target, "w")
                ?: throw ArchiveFormatException("Seçilen hedefe yazılamıyor")
            output.use { stream ->
                ArchiveZipWriter.write(plan, stream) { done, total ->
                    completed = done
                    onProgress(done, total)
                }
            }
        } catch (throwable: Throwable) {
            deletePartialDocument(target)
            throw throwable
        }
        ArchiveExportResult(
            chapterCount = planRequest.chapters.size,
            pageCount = plan.pageCount,
            entryCount = plan.entries.size,
        ).also {
            if (completed == 0 && plan.pageCount > 0) {
                onProgress(plan.pageCount, plan.pageCount)
            }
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
