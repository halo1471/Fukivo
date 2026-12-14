package com.example.panelceviri.data.archive

import com.example.panelceviri.data.analysis.ChapterAnalysisRepository
import com.example.panelceviri.data.local.PageDao
import com.example.panelceviri.data.render.RenderPatchGenerator
import com.example.panelceviri.data.translation.TranslationSettingsStore
import com.example.panelceviri.domain.analysis.BoundaryTextSplitter
import com.example.panelceviri.domain.analysis.DetectedBubble
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * İçe aktarılan `.ptz` bölümünün ilk sayfası için yamaları **yalnız cihaz
 * içinde** üretir. `RenderPatchGenerator` ağ çağrısı yapmaz; OpenCvInpainter ve
 * AndroidTypesetter kullanır. Hata durumunda okuyucu ilk açılışta yeniden dener.
 */
@Singleton
class PtzRenderWarmer @Inject constructor(
    private val analysisRepository: ChapterAnalysisRepository,
    private val pageDao: PageDao,
    private val renderPatchGenerator: RenderPatchGenerator,
    private val settingsStore: TranslationSettingsStore,
) {

    suspend fun warm(chapterId: Long, maxPageIndex: Int = 1) = withContext(Dispatchers.Default) {
        val pages = runCatching { pageDao.getByChapter(chapterId) }
            .getOrDefault(emptyList())
            .filter { it.index <= maxPageIndex }
        if (pages.isEmpty()) return@withContext
        val settings = runCatching { settingsStore.current() }.getOrNull() ?: return@withContext

        val bubbles = pages.flatMap { page ->
            runCatching { analysisRepository.getBubblesByPage(page.originalPath) }
                .getOrDefault(emptyList())
        }
        val stitches = runCatching { analysisRepository.getStitchGroups(chapterId) }
            .getOrDefault(emptyList())
            .filter { stitch ->
                stitch.parts.any { part ->
                    pages.any { page -> page.originalPath == part.pagePath }
                }
            }
        val covered = stitches.flatMapTo(mutableSetOf()) { stitch ->
            stitch.parts.map { it.bubbleId }
        }

        bubbles.filter { bubble ->
            bubble.id !in covered &&
                !bubble.isIgnored &&
                (!bubble.translatedText.isNullOrBlank() || !bubble.translateOverride.isNullOrBlank())
        }.forEach { bubble ->
            runCatching { renderPatchGenerator.generate(bubble, settings) }
        }

        stitches.forEach { stitch ->
            val text = stitch.translatedText?.takeIf { it.isNotBlank() } ?: return@forEach
            val parts = stitch.parts.mapNotNull { part ->
                runCatching { analysisRepository.getBubbleById(part.bubbleId) }.getOrNull()
            }.map { it.copy(isIgnored = false) }
            if (parts.isEmpty()) return@forEach
            val texts = BoundaryTextSplitter.split(text, weights(parts))
            runCatching {
                renderPatchGenerator.generateForStitchParts(parts, texts, settings, stitch.groupId)
            }
        }
    }

    private fun weights(parts: List<DetectedBubble>): List<Float> =
        parts.map { it.box.area.toFloat().coerceAtLeast(1f) }
}
