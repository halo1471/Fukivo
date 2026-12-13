package com.example.panelceviri.data.translation

import com.example.panelceviri.data.analysis.ChapterAnalysisRepository
import com.example.panelceviri.data.local.ChapterDao
import com.example.panelceviri.data.local.DetectedBubbleDao
import com.example.panelceviri.data.local.PageDao
import com.example.panelceviri.data.local.StitchedBubbleDao
import com.example.panelceviri.data.local.entity.DetectedBubbleEntity
import com.example.panelceviri.data.local.entity.StitchedBubbleEntity
import com.example.panelceviri.domain.analysis.DetectedBubble
import com.example.panelceviri.domain.analysis.StitchedBubble
import com.example.panelceviri.domain.reader.ReaderSeriesKey
import com.example.panelceviri.domain.reader.readerSeriesKeyForLocalChapter
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Çevrilecek sayfanın kimliği ve bağlamı. */
data class TranslationPageContext(
    val chapterId: Long,
    val pagePath: String,
    val pageIndex: Int,
    val pageHash: String,
    val chapterTitle: String,
)

/** Bölümdeki bir sayfanın sırası ve yolu. */
data class TranslationPageInfo(
    val index: Int,
    val path: String,
)

/** Bölüm çeviri bağlamı. */
data class TranslationChapterContext(
    val chapterId: Long,
    val title: String,
    val status: String,
    val seriesKey: ReaderSeriesKey?,
)

/**
 * Çeviri hattının sayfa/bölüm verisi. Üretimde Room + dosya sistemi; testlerde
 * bellek içi sahte uygulama. Ağ erişimi yoktur.
 */
interface PageTranslationSource {
    suspend fun page(chapterId: Long, pagePath: String): TranslationPageContext?

    /** Stream/sayfa önbelleği gibi bölüm kaydı olmayan sayfalar için bağlam. */
    suspend fun transientPage(pagePath: String, pageIndex: Int): TranslationPageContext

    suspend fun pages(chapterId: Long): List<TranslationPageInfo>
    suspend fun chapter(chapterId: Long): TranslationChapterContext?
    suspend fun bubbles(pagePath: String): List<DetectedBubble>
    suspend fun bubble(id: String): DetectedBubble?

    /** Sayfada hiç baloncuk yoksa algılama + OCR çalıştırır. Ağ erişimi yoktur. */
    suspend fun ensureAnalyzed(chapterId: Long, pagePath: String, pageIndex: Int)
    suspend fun stitches(chapterId: Long): List<StitchedBubble>
    suspend fun stitch(groupId: String): StitchedBubble?
    suspend fun saveBubble(bubble: DetectedBubble)
    suspend fun saveStitch(stitch: StitchedBubble)
    suspend fun previousTranslatedLines(chapterId: Long, pageIndex: Int, limit: Int = 5): List<String>
}

@Singleton
class RoomPageTranslationSource @Inject constructor(
    private val chapterDao: ChapterDao,
    private val pageDao: PageDao,
    private val bubbleDao: DetectedBubbleDao,
    private val stitchDao: StitchedBubbleDao,
    private val analysisRepository: ChapterAnalysisRepository,
) : PageTranslationSource {

    override suspend fun page(chapterId: Long, pagePath: String): TranslationPageContext? {
        val chapter = chapterDao.getById(chapterId) ?: return null
        val page = pageDao.getByChapter(chapterId).firstOrNull { it.originalPath == pagePath }
        val hash = page?.hash?.takeIf { it.isNotBlank() } ?: fileHash(pagePath)
        return TranslationPageContext(
            chapterId = chapterId,
            pagePath = pagePath,
            pageIndex = page?.index ?: 0,
            pageHash = hash,
            chapterTitle = chapter.title,
        )
    }

    override suspend fun transientPage(pagePath: String, pageIndex: Int): TranslationPageContext =
        TranslationPageContext(
            chapterId = 0L,
            pagePath = pagePath,
            pageIndex = pageIndex,
            pageHash = fileHash(pagePath),
            chapterTitle = "",
        )

    override suspend fun pages(chapterId: Long): List<TranslationPageInfo> =
        pageDao.getByChapter(chapterId).map { TranslationPageInfo(it.index, it.originalPath) }

    override suspend fun chapter(chapterId: Long): TranslationChapterContext? {
        val chapter = chapterDao.getById(chapterId) ?: return null
        val domain = com.example.panelceviri.domain.model.Chapter(
            id = chapter.id,
            folderId = chapter.folderId,
            title = chapter.title,
            sourceUrl = chapter.sourceUrl,
            pageCount = chapter.pageCount,
            status = chapter.status,
            createdAt = chapter.createdAt,
            sourceId = chapter.sourceId,
            mangaUrl = chapter.mangaUrl,
            chapterUrl = chapter.chapterUrl,
        )
        return TranslationChapterContext(
            chapterId = chapterId,
            title = chapter.title,
            status = chapter.status,
            seriesKey = readerSeriesKeyForLocalChapter(domain),
        )
    }

    override suspend fun bubbles(pagePath: String): List<DetectedBubble> =
        bubbleDao.getByPage(pagePath).map { it.toDomain() }

    override suspend fun bubble(id: String): DetectedBubble? =
        bubbleDao.getById(id)?.toDomain()

    override suspend fun ensureAnalyzed(chapterId: Long, pagePath: String, pageIndex: Int) {
        if (chapterId <= 0L) return
        if (bubbleDao.getByPage(pagePath).isNotEmpty()) return
        val page = pageDao.getByChapter(chapterId).firstOrNull { it.originalPath == pagePath }
            ?: return
        runCatching {
            analysisRepository.analyzePage(
                chapterId = chapterId,
                pagePath = pagePath,
                pageIndex = page.index,
                pageWidth = page.width,
                pageHeight = page.height,
            )
        }
    }

    override suspend fun stitches(chapterId: Long): List<StitchedBubble> =
        stitchDao.getByChapter(chapterId).map { entity -> entity.toDomain() }

    override suspend fun stitch(groupId: String): StitchedBubble? =
        stitchDao.getById(groupId)?.toDomain()

    private fun StitchedBubbleEntity.toDomain(): StitchedBubble = StitchedBubble(
        groupId = groupId,
        chapterId = chapterId,
        parts = analysisRepository.decodeStitchParts(this),
        combinedOcrText = combinedOcrText,
        ocrRawText = ocrRawText,
        isApproved = isApproved,
        isManual = isManual,
        translatedText = translatedText,
        isTranslationManual = isTranslationManual,
    )

    override suspend fun saveBubble(bubble: DetectedBubble) {
        bubbleDao.upsert(DetectedBubbleEntity.fromDomain(bubble))
    }

    override suspend fun saveStitch(stitch: StitchedBubble) {
        val existing = stitchDao.getById(stitch.groupId)
        stitchDao.upsert(
            StitchedBubbleEntity(
                groupId = stitch.groupId,
                chapterId = stitch.chapterId,
                partsJson = existing?.partsJson ?: return,
                combinedOcrText = stitch.combinedOcrText,
                ocrRawText = stitch.ocrRawText,
                isApproved = stitch.isApproved,
                isManual = stitch.isManual,
                translatedText = stitch.translatedText,
                isTranslationManual = stitch.isTranslationManual,
            ),
        )
    }

    override suspend fun previousTranslatedLines(
        chapterId: Long,
        pageIndex: Int,
        limit: Int,
    ): List<String> = bubbleDao.previousTranslatedLines(chapterId, pageIndex, limit)

    private suspend fun fileHash(path: String): String = withContext(Dispatchers.IO) {
        val file = File(path)
        if (!file.isFile) return@withContext path
        runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered().use { stream ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = stream.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }.getOrDefault(path)
    }
}
