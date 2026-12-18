package com.example.panelceviri.data.files

import com.example.panelceviri.data.local.ChapterDao
import com.example.panelceviri.data.local.PageDao
import com.example.panelceviri.data.local.entity.ChapterEntity
import com.example.panelceviri.data.local.entity.PageEntity
import com.example.panelceviri.domain.download.ChapterDownloadRequest
import com.example.panelceviri.domain.model.ChapterStatus
import java.io.File

data class SaveResult(
    val chapterId: Long,
    val pageCount: Int,
    val missingIndices: List<Int>,
    val directory: File,
)

/**
 * Geçici klasördeki başarılı sayfaları bölüm klasörüne taşır ve Room'a
 * `Chapter` + `Page` kayıtlarını yazar. Sayfa kaydı başarısız olursa hem
 * veritabanı hem disk geri alınır.
 */
class ChapterSaver(
    private val chapterDao: ChapterDao,
    private val pageDao: PageDao,
    private val fileStore: LibraryFileStore,
    private val staging: ChapterStaging,
    private val restitcher: WebtoonRestitcher,
    private val now: () -> Long = System::currentTimeMillis,
) {

    suspend fun save(
        request: ChapterDownloadRequest,
        folderNames: List<String>,
        tempDirectory: File,
        successes: List<StagedPage>,
        total: Int,
    ): SaveResult {
        val folderId = request.folderId
            ?: throw IllegalStateException("Bölüm için hedef klasör seçilmedi")

        val parent = fileStore.directoryFor(folderNames)
        // Webtoon ise sayfalar kayıptan önce güvenli dilimlere bölünür (ayar açıksa).
        val effectiveSuccesses = restitcher.restitchStaged(tempDirectory, successes) ?: successes
        val finalized = staging.finalize(
            tempDirectory = tempDirectory,
            successes = effectiveSuccesses,
            targetParent = parent,
            desiredChapterName = request.chapterName,
            total = total,
        )

        val chapterEntity = ChapterEntity(
            folderId = folderId,
            title = finalized.directory.name,
            sourceUrl = request.pageUrl,
            pageCount = finalized.pages.size,
            status = ChapterStatus.RAW,
            createdAt = now(),
            sourceId = request.sourceId,
            mangaUrl = request.mangaUrl,
            chapterUrl = request.chapterUrl,
        )

        val chapterId = chapterDao.insert(chapterEntity)
        try {
            val pages = finalized.pages.mapIndexed { position, page ->
                PageEntity(
                    chapterId = chapterId,
                    index = position + 1,
                    originalPath = page.file.absolutePath,
                    width = page.width,
                    height = page.height,
                    hash = page.hash,
                )
            }
            pageDao.insertAll(pages)
        } catch (throwable: Throwable) {
            chapterDao.deleteById(chapterId)
            finalized.directory.deleteRecursively()
            throw throwable
        }

        return SaveResult(
            chapterId = chapterId,
            pageCount = finalized.pages.size,
            missingIndices = finalized.missingIndices,
            directory = finalized.directory,
        )
    }
}
