package com.example.panelceviri.data.archive

import com.example.panelceviri.data.local.entity.DetectedBubbleEntity
import com.example.panelceviri.data.local.entity.PageReviewEntity
import com.example.panelceviri.data.local.entity.StitchedBubbleEntity
import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.BubbleId
import com.example.panelceviri.domain.analysis.DetectedBubble
import java.security.MessageDigest

data class RestoredChapterEntities(
    val bubbles: List<DetectedBubbleEntity>,
    val stitches: List<StitchedBubbleEntity>,
    val reviews: List<PageReviewEntity>,
    val warnings: List<String>,
)

/**
 * `.ptz` içindeki baloncuk/stitch verisini yeni `chapterId` ve yeni sayfa
 * yollarına eşler. Saf Kotlin'dir; Room veya ağ bağımlılığı yoktur.
 */
object PtzEntityMapper {

    fun map(
        chapterId: Long,
        chapter: ExtractedChapter,
        pagePaths: Map<String, String>,
        now: Long = System.currentTimeMillis(),
    ): RestoredChapterEntities {
        val warnings = mutableListOf<String>()
        val byFileName = chapter.pages.associateBy { it.fileName }
        val translations = chapter.translations
        val bubbleIdMap = mutableMapOf<String, String>()
        val usedBubbleIds = mutableSetOf<String>()
        val bubbles = translations?.bubbles.orEmpty().mapNotNull { dto ->
            val page = byFileName[dto.page]
            val pagePath = page?.let { pagePaths[it.relativePath] }
            if (pagePath == null) {
                warnings += "Baloncuk sayfası bulunamadı: ${dto.page}"
                return@mapNotNull null
            }
            val box = dto.box.toDomain()
            val newId = uniqueBubbleId(pagePath, box, usedBubbleIds)
            bubbleIdMap[dto.id] = newId
            val domain = ArchiveJsonCodec.dtoToBubble(dto, pagePath).copy(
                id = newId,
                chapterId = chapterId,
                pageIndex = chapter.pages.indexOf(page) + 1,
            )
            DetectedBubbleEntity.fromDomain(domain)
        }

        val stitches = translations?.stitches.orEmpty().mapNotNull { dto ->
            val mappedParts = dto.parts.mapNotNull { part ->
                val page = byFileName[part.page]
                val pagePath = page?.let { pagePaths[it.relativePath] }
                if (pagePath == null) {
                    warnings += "Stitch sayfası bulunamadı: ${part.page}"
                    return@mapNotNull null
                }
                ArchiveStitchPartEntityDto(
                    bubbleId = bubbleIdMap[part.bubbleId] ?: part.bubbleId,
                    pageIndex = chapter.pages.indexOf(page) + 1,
                    pagePath = pagePath,
                    left = part.box.left,
                    top = part.box.top,
                    right = part.box.right,
                    bottom = part.box.bottom,
                )
            }
            if (mappedParts.isEmpty()) return@mapNotNull null
            StitchedBubbleEntity(
                groupId = importedGroupId(chapterId, dto.groupId, mappedParts),
                chapterId = chapterId,
                partsJson = ArchiveJsonCodec.encodeStitchParts(mappedParts),
                combinedOcrText = dto.combinedOcrText,
                ocrRawText = dto.ocrRawText,
                isApproved = dto.isApproved,
                isManual = dto.isManual,
                translatedText = dto.translatedText,
                isTranslationManual = dto.isTranslationManual,
            )
        }

        val reviews = translations?.approvedPages.orEmpty().mapNotNull { fileName ->
            val page = byFileName[fileName] ?: return@mapNotNull null
            val pagePath = pagePaths[page.relativePath] ?: return@mapNotNull null
            PageReviewEntity(
                pagePath = pagePath,
                chapterId = chapterId,
                isApproved = true,
                updatedAt = now,
            )
        }

        return RestoredChapterEntities(
            bubbles = bubbles,
            stitches = stitches,
            reviews = reviews,
            warnings = warnings,
        )
    }

    private fun uniqueBubbleId(
        pagePath: String,
        box: BubbleBox,
        used: MutableSet<String>,
    ): String {
        val base = BubbleId.stableId(pagePath, box)
        if (used.add(base)) return base
        var index = 2
        while (true) {
            val candidate = "${base.take(16)}-$index"
            if (used.add(candidate)) return candidate
            index++
        }
    }

    private fun importedGroupId(
        chapterId: Long,
        originalGroupId: String,
        parts: List<ArchiveStitchPartEntityDto>,
    ): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$chapterId|$originalGroupId|${parts.first().pageIndex}".toByteArray())
            .joinToString("") { "%02x".format(it) }
        return "import-$chapterId-${digest.take(20)}"
    }
}
