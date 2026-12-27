package com.fukivo.app.data.archive

import com.fukivo.app.data.local.ChapterDao
import com.fukivo.app.data.local.DetectedBubbleDao
import com.fukivo.app.data.local.FolderDao
import com.fukivo.app.data.local.PageDao
import com.fukivo.app.data.local.PageReviewDao
import com.fukivo.app.data.local.StitchedBubbleDao
import com.fukivo.app.data.local.entity.FolderEntity
import com.fukivo.app.domain.analysis.StitchPart
import com.fukivo.app.domain.analysis.StitchedBubble
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Room'dan arşiv dışa aktarma anlık görüntüsünü okur. Yalnız okuma yapar;
 * orijinal sayfa dosyalarına dokunmaz.
 */
@Singleton
class ArchiveChapterSource @Inject constructor(
    private val folderDao: FolderDao,
    private val chapterDao: ChapterDao,
    private val pageDao: PageDao,
    private val bubbleDao: DetectedBubbleDao,
    private val stitchDao: StitchedBubbleDao,
    private val pageReviewDao: PageReviewDao,
) {

    suspend fun loadChapter(chapterId: Long): ArchiveChapterData? {
        val chapter = chapterDao.getById(chapterId) ?: return null
        val pages = pageDao.getByChapter(chapterId)
            .sortedBy { it.index }
            .map { page ->
                ArchivePageData(
                    index = page.index,
                    file = java.io.File(page.originalPath),
                    width = page.width,
                    height = page.height,
                    sha256 = page.hash,
                )
            }
        if (pages.isEmpty()) return null
        val bubbles = bubbleDao.getByChapter(chapterId).map { it.toDomain() }
        val stitches = stitchDao.getByChapter(chapterId).mapNotNull(::decodeStitch)
        val approved = pageReviewDao.getByChapter(chapterId)
            .filter { it.isApproved }
            .mapTo(linkedSetOf()) { it.pagePath }
        return ArchiveChapterData(
            title = chapter.title,
            status = chapter.status,
            pages = pages,
            bubbles = bubbles,
            stitches = stitches,
            approvedPages = approved,
        )
    }

    suspend fun loadSelectedChapters(chapterIds: List<Long>): List<ArchiveChapterExport> =
        chapterIds.distinct().mapNotNull { chapterId ->
            loadChapter(chapterId)?.let { chapter ->
                ArchiveChapterExport(folderPath = emptyList(), chapter = chapter)
            }
        }

    suspend fun loadFolderTree(folderId: Long): FolderTreeSnapshot {
        val allFolders = folderDao.getAllOnce()
        val byId = allFolders.associateBy { it.id }
        val root = byId[folderId] ?: throw IllegalArgumentException("Klasör bulunamadı")
        val chainCache = mutableMapOf<Long, List<String>>()

        fun chain(folder: FolderEntity): List<String> {
            chainCache[folder.id]?.let { return it }
            val visited = mutableSetOf<Long>()
            val names = ArrayDeque<String>()
            var current: FolderEntity? = folder
            while (current != null && visited.add(current.id)) {
                names.addFirst(current.name)
                current = current.parentId?.let(byId::get)
            }
            return names.toList().also { chainCache[folder.id] = it }
        }

        val selectedChain = chain(root)
        val descendantIds = buildSet {
            val queue = ArrayDeque<Long>()
            queue += folderId
            while (queue.isNotEmpty()) {
                val current = queue.removeFirst()
                if (!add(current)) continue
                allFolders.filter { it.parentId == current }.forEach { queue += it.id }
            }
        }

        val chapters = mutableListOf<ArchiveChapterExport>()
        val emptyFolders = mutableListOf<List<String>>()
        descendantIds.forEach { id ->
            val folder = byId[id] ?: return@forEach
            val folderChain = chain(folder)
            if (folderChain.isEmpty()) return@forEach
            val visibleChain = folderChain.drop(selectedChain.size - 1)
            val folderChapters = chapterDao.getByFolder(id)
            if (folderChapters.isEmpty()) {
                emptyFolders += visibleChain
            } else {
                folderChapters.forEach { chapter ->
                    val data = loadChapter(chapter.id) ?: return@forEach
                    chapters += ArchiveChapterExport(
                        folderPath = visibleChain,
                        chapter = data,
                    )
                }
            }
        }
        return FolderTreeSnapshot(
            title = root.name,
            chapters = chapters,
            emptyFolders = emptyFolders,
        )
    }

    private fun decodeStitch(entity: com.fukivo.app.data.local.entity.StitchedBubbleEntity): StitchedBubble? {
        val parts = ArchiveJsonCodec.decodeStitchParts(entity.partsJson).mapNotNull { dto ->
            val pagePath = dto.pagePath.ifBlank { return@mapNotNull null }
            StitchPart(
                bubbleId = dto.bubbleId,
                pageIndex = dto.pageIndex,
                pagePath = pagePath,
                box = com.fukivo.app.domain.analysis.BubbleBox.of(
                    dto.left,
                    dto.top,
                    dto.right,
                    dto.bottom,
                ),
            )
        }
        if (parts.isEmpty()) return null
        return StitchedBubble(
            groupId = entity.groupId,
            chapterId = entity.chapterId,
            parts = parts,
            combinedOcrText = entity.combinedOcrText,
            ocrRawText = entity.ocrRawText,
            isApproved = entity.isApproved,
            isManual = entity.isManual,
            translatedText = entity.translatedText,
            isTranslationManual = entity.isTranslationManual,
        )
    }
}

data class FolderTreeSnapshot(
    val title: String,
    val chapters: List<ArchiveChapterExport>,
    val emptyFolders: List<List<String>>,
)
