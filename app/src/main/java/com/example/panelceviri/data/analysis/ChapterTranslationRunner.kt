package com.example.panelceviri.data.analysis

import com.example.panelceviri.data.local.ChapterDao
import com.example.panelceviri.data.translation.PageTranslationSource
import com.example.panelceviri.data.translation.TranslatePageUseCase
import com.example.panelceviri.data.translation.TranslationGlossaryStore
import com.example.panelceviri.data.translation.TranslationPageInfo
import com.example.panelceviri.data.translation.TranslationSettingsStore
import com.example.panelceviri.domain.translation.TranslationSettings
import com.example.panelceviri.domain.analysis.AnalysisProgress
import com.example.panelceviri.domain.model.ChapterStatus
import com.example.panelceviri.domain.translation.FailedPageRetryPolicy
import com.example.panelceviri.domain.translation.TranslationErrorClassifier
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Bölüm çevirisinin özeti. [failedPageIndices] 1 tabanlı sayfa sıralarıdır. */
data class ChapterTranslationSummary(
    val totalPages: Int = 0,
    val translatedPages: Int = 0,
    val failedPageIndices: List<Int> = emptyList(),
    val error: String? = null,
)

/**
 * Bölüm çeviri koşucusu: gerekirse analiz eder, sayfa sayfa [TranslatePageUseCase]
 * çalıştırır, bölüm sonunda yalnız geçici hataları en fazla
 * [FailedPageRetryPolicy.MAX_EXTRA_ROUNDS] kez tekrar dener.
 */
interface ChapterTranslationRunner {
    suspend fun translateChapter(
        chapterId: Long,
        pageIndices: Set<Int> = emptySet(),
        onProgress: suspend (AnalysisProgress) -> Unit,
    ): ChapterTranslationSummary

    /**
     * Yerel analiz + çeviri zinciri. Koharu köprüsüne asla düşmez; iki aşama
     * da kalıcı sayfa işaretlerini atlar.
     */
    suspend fun analyzeAndTranslateChapter(
        chapterId: Long,
        pageIndices: Set<Int> = emptySet(),
        onProgress: suspend (AnalysisProgress) -> Unit,
    ): ChapterTranslationSummary = translateChapter(chapterId, pageIndices, onProgress)
}

internal const val STAGE_COMBINED_ANALYZE = "Algıla + Çevir · Algılanıyor"
internal const val STAGE_COMBINED_TRANSLATE = "Algıla + Çevir · Çevriliyor"

/**
 * RAW/ERROR/PENDING bölümde analyze işareti olmayan sayfa varsa yerel analiz
 * gerekir. Koharu detect+recognize sayfayı işaretlediyse gerekmez.
 */
internal fun needsLocalAnalysis(
    status: String,
    pagePaths: List<String>,
    isAnalyzed: (String) -> Boolean,
): Boolean = (status == ChapterStatus.RAW ||
    status == ChapterStatus.ERROR ||
    status == ChapterStatus.PENDING) && pagePaths.any { !isAnalyzed(it) }

@Singleton
class DefaultChapterTranslationRunner @Inject constructor(
    private val engine: ChapterAnalysisEngine,
    private val chapterDao: ChapterDao,
    private val source: PageTranslationSource,
    private val useCase: TranslatePageUseCase,
    private val settingsStore: TranslationSettingsStore,
    private val glossaryStore: TranslationGlossaryStore,
    private val localStageProgressStore: LocalStageProgressStore? = null,
) : ChapterTranslationRunner {

    override suspend fun translateChapter(
        chapterId: Long,
        pageIndices: Set<Int>,
        onProgress: suspend (AnalysisProgress) -> Unit,
    ): ChapterTranslationSummary {
        val chapter = source.chapter(chapterId)
            ?: return ChapterTranslationSummary(error = "Bölüm bulunamadı.")
        val allPages = source.pages(chapterId)
        if (allPages.isEmpty()) {
            return ChapterTranslationSummary(error = "Bölümde çevrilecek sayfa yok.")
        }
        val settings = settingsStore.current().normalized()
        val glossary = chapter.seriesKey?.let { key ->
            runCatching { glossaryStore.get(key) }.getOrDefault(emptyMap())
        }.orEmpty()

        val store = localStageProgressStore
        if (needsLocalAnalysis(chapter.status, allPages.map { it.path }) { path ->
                store?.isDone(path, LocalStageProgressStore.STAGE_ANALYZE) == true
            }
        ) {
            engine.analyzeChapter(chapterId) { progress -> onProgress(progress) }
        }

        return translatePages(
            chapterId = chapterId,
            allPages = allPages,
            pageIndices = pageIndices,
            settings = settings,
            glossary = glossary,
            onProgress = onProgress,
        )
    }

    override suspend fun analyzeAndTranslateChapter(
        chapterId: Long,
        pageIndices: Set<Int>,
        onProgress: suspend (AnalysisProgress) -> Unit,
    ): ChapterTranslationSummary {
        val chapter = source.chapter(chapterId)
            ?: return ChapterTranslationSummary(error = "Bölüm bulunamadı.")
        val allPages = source.pages(chapterId)
        if (allPages.isEmpty()) {
            return ChapterTranslationSummary(error = "Bölümde çevrilecek sayfa yok.")
        }
        val settings = settingsStore.current().normalized()
        val glossary = chapter.seriesKey?.let { key ->
            runCatching { glossaryStore.get(key) }.getOrDefault(emptyMap())
        }.orEmpty()

        // Aşama 1: yalnız yerel OCR/analiz; tamamlanan sayfalar atlanır.
        // Tüm sayfaların analizi bittiyse (ör. duraklatılan çeviri aşamasına
        // dönüş) analiz hattı hiç çalıştırılmaz; doğrudan çeviriye devam edilir.
        val store = localStageProgressStore
        val allAnalyzed = store != null && allPages.all { page ->
            store.isDone(page.path, LocalStageProgressStore.STAGE_ANALYZE)
        }
        if (!allAnalyzed) {
            engine.analyzeChapter(
                chapterId = chapterId,
                onProgress = { progress ->
                    onProgress(progress.copy(stage = STAGE_COMBINED_ANALYZE))
                },
                skipCompleted = true,
            )
        }
        // Aşama 2: aktif çeviri motoru + yerel render; çevrilmiş sayfalar atlanır.
        return translatePages(
            chapterId = chapterId,
            allPages = allPages,
            pageIndices = pageIndices,
            settings = settings,
            glossary = glossary,
            onProgress = { progress ->
                onProgress(progress.copy(stage = STAGE_COMBINED_TRANSLATE))
            },
        )
    }

    private suspend fun translatePages(
        chapterId: Long,
        allPages: List<TranslationPageInfo>,
        pageIndices: Set<Int>,
        settings: TranslationSettings,
        glossary: Map<String, String>,
        onProgress: suspend (AnalysisProgress) -> Unit,
    ): ChapterTranslationSummary {
        val pages = if (pageIndices.isEmpty()) {
            allPages
        } else {
            allPages.filter { it.index in pageIndices }
        }
        if (pages.isEmpty()) {
            return ChapterTranslationSummary(error = "Çevrilecek sayfa bulunamadı.")
        }

        val store = localStageProgressStore
        chapterDao.updateStatus(chapterId, ChapterStatus.TRANSLATING)
        val donePages = pages.filter { page ->
            store?.isDone(page.path, LocalStageProgressStore.STAGE_TRANSLATE) == true
        }
        val doneIndices = donePages.mapTo(mutableSetOf()) { it.index }
        val pendingPages = pages.filterNot { it.index in doneIndices }
        if (pendingPages.isEmpty()) {
            // Tüm sayfalar zaten çevrilmiş: ağ/render çalışmadan bitir.
            onProgress(
                AnalysisProgress(
                    chapterId = chapterId,
                    stage = "Çeviri tamamlandı",
                    percent = 100,
                    pageIndex = pages.size,
                    pageCount = pages.size,
                ),
            )
            chapterDao.updateStatus(chapterId, ChapterStatus.TRANSLATED)
            return ChapterTranslationSummary(
                totalPages = pages.size,
                translatedPages = pages.size,
            )
        }
        val failures = mutableMapOf<Int, Throwable>()
        var translated = donePages.size
        var missingTranslator = false
        val initialDone = donePages.size
        val total = pages.size

        suspend fun runRound(round: Int, targets: Set<Int>, baseDone: Int) {
            val roundPages = if (round == 0) {
                pendingPages
            } else {
                pages.filter { it.index in targets }
            }
            if (roundPages.isEmpty()) return
            val stageName = if (round == 0) "Çevriliyor" else "Tekrar deneniyor"
            roundPages.forEachIndexed { index, page ->
                // İptal anında sonraki sayfaya geçmeden dur; bitmiş sayfalar korunur.
                currentCoroutineContext().ensureActive()
                val completedBefore = baseDone + index
                onProgress(
                    AnalysisProgress(
                        chapterId = chapterId,
                        stage = stageName,
                        percent = (completedBefore * 100 / total).coerceIn(0, 99),
                        pageIndex = completedBefore,
                        pageCount = total,
                    ),
                )
                try {
                    val result = useCase.translatePage(
                        chapterId = chapterId,
                        pagePath = page.path,
                        settings = settings,
                        glossary = glossary,
                    )
                    if (result.needsTranslator) {
                        missingTranslator = true
                    } else {
                        failures.remove(page.index)
                        translated += 1
                        // 0 baloncuklu sayfa dahil başarıyla biten sayfa işaretlenir.
                        store?.markDone(page.path, LocalStageProgressStore.STAGE_TRANSLATE)
                        onProgress(
                            AnalysisProgress(
                                chapterId = chapterId,
                                stage = stageName,
                                percent = ((completedBefore + 1) * 100 / total).coerceIn(0, 99),
                                pageIndex = completedBefore + 1,
                                pageCount = total,
                            ),
                        )
                    }
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (throwable: Throwable) {
                    failures[page.index] = throwable
                }
            }
        }

        runRound(0, pendingPages.map { it.index }.toSet(), initialDone)

        if (settings.autoRetryFailedPagesAtEnd) {
            var round = 1
            while (round <= FailedPageRetryPolicy.MAX_EXTRA_ROUNDS) {
                // Yalnızca geçici hatalar (503/429/timeout/ağ); kalıcı hatalar bekler.
                val retryTargets = failures.filterValues { error ->
                    TranslationErrorClassifier.isRetryable(error)
                }.keys
                if (retryTargets.isEmpty()) break
                runRound(round, retryTargets, translated)
                round += 1
            }
        }

        val failed = failures.keys.sorted()
        val error = when {
            missingTranslator ->
                "Aktif çeviri motoru yok. Ayarlar > Çeviri Motorları bölümünden bir motor ekleyin."
            failed.isNotEmpty() -> "${failed.size} sayfa çevrilemedi."
            else -> null
        }
        onProgress(
            AnalysisProgress(
                chapterId = chapterId,
                stage = error ?: "Çeviri tamamlandı",
                percent = 100,
                pageIndex = pages.size,
                pageCount = pages.size,
            ),
        )

        val success = failed.isEmpty() && !missingTranslator
        chapterDao.updateStatus(
            chapterId,
            if (success) ChapterStatus.TRANSLATED else ChapterStatus.ANALYZED,
        )

        return ChapterTranslationSummary(
            totalPages = pages.size,
            translatedPages = translated,
            failedPageIndices = failed,
            error = if (missingTranslator) error else null,
        )
    }
}
