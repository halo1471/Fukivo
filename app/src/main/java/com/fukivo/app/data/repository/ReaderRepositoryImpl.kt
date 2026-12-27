package com.fukivo.app.data.repository

import com.fukivo.app.data.local.ChapterDao
import com.fukivo.app.data.local.PageDao
import com.fukivo.app.data.local.entity.ChapterEntity
import com.fukivo.app.data.local.entity.PageEntity
import com.fukivo.app.domain.model.Chapter
import com.fukivo.app.domain.model.Page
import com.fukivo.app.domain.repository.ReaderRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Room üzerinden okuyucu verilerini sağlar. Tüm sorgular IO dispatcher'da çalışır. */
class ReaderRepositoryImpl(
    private val chapterDao: ChapterDao,
    private val pageDao: PageDao,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ReaderRepository {

    override suspend fun getChapter(chapterId: Long): Chapter? = withContext(ioDispatcher) {
        chapterDao.getById(chapterId)?.toDomain()
    }

    override suspend fun getPages(chapterId: Long): List<Page> = withContext(ioDispatcher) {
        pageDao.getByChapter(chapterId).map { it.toDomain() }
    }

    override suspend fun getSiblingChapters(chapterId: Long): List<Chapter> =
        withContext(ioDispatcher) {
            val chapter = chapterDao.getById(chapterId) ?: return@withContext emptyList()
            chapterDao.getByFolder(chapter.folderId).map { it.toDomain() }
        }

    private fun ChapterEntity.toDomain(): Chapter = Chapter(
        id = id,
        folderId = folderId,
        title = title,
        sourceUrl = sourceUrl,
        pageCount = pageCount,
        status = status,
        createdAt = createdAt,
        sourceId = sourceId,
        mangaUrl = mangaUrl,
        chapterUrl = chapterUrl,
    )

    private fun PageEntity.toDomain(): Page = Page(
        id = id,
        chapterId = chapterId,
        index = index,
        originalPath = originalPath,
        width = width,
        height = height,
    )
}
