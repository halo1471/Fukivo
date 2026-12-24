package com.example.panelceviri.data.analysis

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.panelceviri.data.local.ChapterDao
import com.example.panelceviri.data.local.PanelCeviriDatabase
import com.example.panelceviri.data.local.entity.ChapterEntity
import com.example.panelceviri.data.local.entity.FolderEntity
import com.example.panelceviri.data.local.entity.PageEntity
import com.example.panelceviri.data.local.entity.PageReviewEntity
import com.example.panelceviri.data.render.KoharuCleanPageCache
import com.example.panelceviri.data.render.RenderPatchCacheManager
import com.example.panelceviri.data.translation.InMemoryTranslationCacheStore
import com.example.panelceviri.data.translation.PageTranslationSource
import com.example.panelceviri.data.translation.RenderedPatch
import com.example.panelceviri.data.translation.RoomTranslationCacheStore
import com.example.panelceviri.data.translation.TranslatePageUseCase
import com.example.panelceviri.data.translation.TranslationChapterContext
import com.example.panelceviri.data.translation.TranslationGlossaryStore
import com.example.panelceviri.data.translation.TranslationPageContext
import com.example.panelceviri.data.translation.TranslationPageInfo
import com.example.panelceviri.data.translation.TranslationRenderer
import com.example.panelceviri.data.translation.TranslationSettingsStore
import com.example.panelceviri.data.translation.TranslatorResolver
import com.example.panelceviri.data.translation.ResolvedTranslator
import com.example.panelceviri.data.translation.translationGlossaryDataStore
import com.example.panelceviri.data.translation.translationSettingsDataStore
import com.example.panelceviri.domain.analysis.AnalysisProgress
import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.BubbleType
import com.example.panelceviri.domain.analysis.DetectedBubble
import com.example.panelceviri.domain.analysis.DetectionSource
import com.example.panelceviri.domain.analysis.PageAnalysisResult
import com.example.panelceviri.domain.analysis.StitchedBubble
import com.example.panelceviri.domain.model.ChapterStatus
import com.example.panelceviri.domain.translation.EngineProfile
import com.example.panelceviri.domain.translation.FakeTranslator
import com.example.panelceviri.domain.translation.TranslationEngineType
import com.example.panelceviri.domain.translation.TranslationRequest
import com.example.panelceviri.domain.translation.TranslationResult
import com.example.panelceviri.domain.translation.TranslationSettings
import com.example.panelceviri.domain.translation.Translator
import com.example.panelceviri.ml.detection.BubbleRegionExpander
import com.example.panelceviri.ml.detection.OnnxBubbleDetector
import com.example.panelceviri.ml.detection.PageSliceProcessor
import com.example.panelceviri.ml.ocr.MlKitOcrEngine
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * "Algıla + Çevir" yerel zincir sözleşmesi: tamamlanan analiz/çeviri sayfaları
 * atlanır, duraklatma/iptal kalıcı işaretleri korur ve Koharu köprüsüne hiç
 * ağ isteği gitmez.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AnalyzeAndTranslateChapterTest {

    private lateinit var context: Context
    private lateinit var store: LocalStageProgressStore
    private val createdFiles = mutableListOf<File>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        store = LocalStageProgressStore(context)
        store.clearAll()
    }

    @After
    fun tearDown() {
        store.clearAll()
        createdFiles.forEach { it.delete() }
        createdFiles.clear()
    }

    private fun createPages(count: Int): List<String> {
        val stamp = System.nanoTime()
        return (0 until count).map { index ->
            File(context.cacheDir, "combined-$index-$stamp.png")
                .apply { writeBytes(byteArrayOf(1, 2, 3, index.toByte())) }
                .also { createdFiles += it }
                .absolutePath
        }
    }

    private suspend fun waitUntil(condition: () -> Boolean) {
        withTimeout(10_000) {
            while (!condition()) delay(20)
        }
    }

    private class FakeEngine(
        private val paths: List<String>,
        private val store: LocalStageProgressStore,
    ) : ChapterAnalysisEngine {
        var analyzeCalls = 0
        val analyzedPages = mutableListOf<Int>()
        val skippedFlags = mutableListOf<Boolean>()
        val cancelled = mutableListOf<Long>()

        override suspend fun analyzeChapter(
            chapterId: Long,
            onProgress: suspend (AnalysisProgress) -> Unit,
        ) = analyzeChapter(chapterId, onProgress, skipCompleted = true)

        override suspend fun analyzeChapter(
            chapterId: Long,
            onProgress: suspend (AnalysisProgress) -> Unit,
            skipCompleted: Boolean,
        ) {
            analyzeCalls += 1
            skippedFlags += skipCompleted
            val skipped = if (skipCompleted) {
                paths.indices.filter { store.isDone(paths[it], LocalStageProgressStore.STAGE_ANALYZE) }
            } else {
                emptyList()
            }
            var done = skipped.size
            onProgress(
                AnalysisProgress(
                    chapterId,
                    "Analiz ediliyor",
                    (done * 100 / paths.size).coerceIn(0, 100),
                    done,
                    paths.size,
                ),
            )
            paths.forEachIndexed { index, path ->
                if (index in skipped) return@forEachIndexed
                analyzedPages += index + 1
                store.markDone(path, LocalStageProgressStore.STAGE_ANALYZE)
                done += 1
                onProgress(
                    AnalysisProgress(
                        chapterId,
                        "Analiz ediliyor",
                        (done * 100 / paths.size).coerceIn(0, 100),
                        done,
                        paths.size,
                    ),
                )
            }
        }

        override suspend fun analyzePage(
            chapterId: Long?,
            pagePath: String,
            pageIndex: Int,
            pageWidth: Int,
            pageHeight: Int,
        ): PageAnalysisResult = PageAnalysisResult(
            chapterId = chapterId,
            pagePath = pagePath,
            pageIndex = pageIndex,
            detectorName = "sahte",
            durationMs = 1L,
            bubbles = emptyList(),
        )

        override suspend fun clearTranslations(chapterId: Long) = Unit
        override suspend fun clearDetection(chapterId: Long) = Unit

        override suspend fun onCancelled(chapterId: Long) {
            cancelled += chapterId
        }
    }

    private class FakeChapterDao : ChapterDao {
        override fun observeByFolder(folderId: Long): Flow<List<ChapterEntity>> = flowOf(emptyList())
        override suspend fun getByFolder(folderId: Long): List<ChapterEntity> = emptyList()
        override suspend fun getById(id: Long): ChapterEntity? = null
        override suspend fun getBySourceUrl(sourceUrl: String): ChapterEntity? = null
        override suspend fun getByChapterUrl(chapterUrl: String): ChapterEntity? = null
        override fun observeChapterUrlsByManga(mangaUrl: String): Flow<List<String>> = flowOf(emptyList())
        override fun observeByMangaUrl(mangaUrl: String): Flow<List<ChapterEntity>> = flowOf(emptyList())
        override suspend fun insert(chapter: ChapterEntity): Long = chapter.id
        override suspend fun insertAll(chapters: List<ChapterEntity>): List<Long> = chapters.map { it.id }
        override suspend fun update(chapter: ChapterEntity) = Unit
        override suspend fun delete(chapter: ChapterEntity) = Unit
        override suspend fun deleteById(id: Long) = Unit
        override suspend fun deleteByFolder(folderId: Long) = Unit
        override fun observeById(id: Long): Flow<ChapterEntity?> = flowOf(null)
        override suspend fun updateStatus(id: Long, status: String) = Unit
    }

    private class FakeSource(private val paths: List<String>) : PageTranslationSource {
        private val pageInfos = paths.mapIndexed { index, path -> TranslationPageInfo(index, path) }
        private val bubbles = mutableMapOf<String, DetectedBubble>()
        var ensureAnalyzedCalls = 0

        init {
            paths.forEachIndexed { index, path ->
                val id = "b-$index"
                bubbles[id] = DetectedBubble(
                    id = id,
                    chapterId = 1L,
                    pagePath = path,
                    pageIndex = index,
                    box = BubbleBox(10, 20, 110, 120),
                    type = BubbleType.BUBBLE,
                    detectionSource = DetectionSource.ONNX,
                    ocrText = "metin-p${index + 1}",
                )
            }
        }

        override suspend fun page(chapterId: Long, pagePath: String): TranslationPageContext =
            TranslationPageContext(
                chapterId = chapterId,
                pagePath = pagePath,
                pageIndex = pageInfos.firstOrNull { it.path == pagePath }?.index ?: 0,
                pageHash = "hash-${pagePath.hashCode()}",
                chapterTitle = "Bölüm 1",
            )

        override suspend fun transientPage(pagePath: String, pageIndex: Int): TranslationPageContext =
            TranslationPageContext(0L, pagePath, pageIndex, "transient", "")

        override suspend fun pages(chapterId: Long): List<TranslationPageInfo> = pageInfos

        override suspend fun chapter(chapterId: Long): TranslationChapterContext =
            TranslationChapterContext(chapterId, "Bölüm 1", ChapterStatus.RAW, null)

        override suspend fun bubbles(pagePath: String): List<DetectedBubble> =
            bubbles.values.filter { it.pagePath == pagePath }.sortedBy { it.pageIndex }

        override suspend fun bubble(id: String): DetectedBubble? = bubbles[id]

        override suspend fun ensureAnalyzed(chapterId: Long, pagePath: String, pageIndex: Int) {
            ensureAnalyzedCalls += 1
        }

        override suspend fun stitches(chapterId: Long): List<StitchedBubble> = emptyList()

        override suspend fun stitch(groupId: String): StitchedBubble? = null

        override suspend fun saveBubble(bubble: DetectedBubble) {
            bubbles[bubble.id] = bubble
        }

        override suspend fun saveStitch(stitch: StitchedBubble) = Unit

        override suspend fun previousTranslatedLines(
            chapterId: Long,
            pageIndex: Int,
            limit: Int,
        ): List<String> = emptyList()
    }

    private class RecordingTranslator : Translator {
        private val delegate = FakeTranslator()
        var blockOnText: String? = null
        val requestedTexts = mutableListOf<String>()

        override val engineLabel: String get() = delegate.engineLabel
        override val supportsVision: Boolean get() = delegate.supportsVision

        override suspend fun translate(request: TranslationRequest): TranslationResult {
            val texts = request.bubbles.map { it.text }
            requestedTexts += texts
            if (blockOnText != null && texts.any { it == blockOnText }) {
                awaitCancellation()
            }
            return delegate.translate(request)
        }
    }

    private class FakeResolver(private val translator: Translator) : TranslatorResolver {
        override suspend fun resolve(instruction: String?): ResolvedTranslator = ResolvedTranslator(
            translator = translator,
            profile = EngineProfile(
                id = "profile-1",
                name = "Test",
                type = TranslationEngineType.OPENAI,
                model = "test-model",
            ),
        )
    }

    private class RecordingRenderer : TranslationRenderer {
        var bubbleCalls = 0

        override suspend fun renderBubble(
            bubble: DetectedBubble,
            settings: TranslationSettings,
            textOverride: String?,
        ): RenderedPatch {
            bubbleCalls += 1
            return RenderedPatch("bubble:${bubble.id}", bubble.pagePath, bubble.pageIndex, 12f)
        }

        override suspend fun renderStitchParts(
            parts: List<DetectedBubble>,
            texts: List<String>,
            settings: TranslationSettings,
            groupId: String,
        ): List<RenderedPatch> = emptyList()
    }

    private fun buildRunner(
        engine: ChapterAnalysisEngine,
        chapterDao: ChapterDao,
        source: PageTranslationSource,
        translator: Translator,
        renderer: TranslationRenderer,
    ): DefaultChapterTranslationRunner {
        val useCase = TranslatePageUseCase(
            source = source,
            cache = InMemoryTranslationCacheStore(),
            resolver = FakeResolver(translator),
            renderer = renderer,
            traceScope = TraceScope(),
            koharuCleanPageCache = null,
            localStageProgressStore = store,
        )
        return DefaultChapterTranslationRunner(
            engine = engine,
            chapterDao = chapterDao,
            source = source,
            useCase = useCase,
            settingsStore = TranslationSettingsStore(context.translationSettingsDataStore),
            glossaryStore = TranslationGlossaryStore(context.translationGlossaryDataStore),
            localStageProgressStore = store,
        )
    }

    @Test
    fun `uc sayfali bolumde sayfa 1 analizliyken yalniz 2-3 analiz edilir ve 1-3 cevrilir`() =
        runBlocking {
            val paths = createPages(3)
            val db = Room.inMemoryDatabaseBuilder(context, PanelCeviriDatabase::class.java)
                .allowMainThreadQueries()
                .build()
            val cleanCache = KoharuCleanPageCache(context)
            cleanCache.clearAll()
            val koharuRequests = AtomicInteger(0)
            val koharuClient = KoharuBridgeClient(
                OkHttpClient.Builder()
                    .addInterceptor {
                        koharuRequests.incrementAndGet()
                        throw IOException("Koharu bağlantısı kapalı")
                    }
                    .build(),
            )
            try {
                val folderId = db.folderDao().insert(FolderEntity(name = "F", createdAt = 0L))
                val chapterId = db.chapterDao().insert(
                    ChapterEntity(
                        folderId = folderId,
                        title = "Bölüm 1",
                        pageCount = 3,
                        status = ChapterStatus.RAW,
                        createdAt = 0L,
                    ),
                )
                db.pageDao().insertAll(
                    paths.mapIndexed { index, path ->
                        PageEntity(
                            chapterId = chapterId,
                            index = index,
                            originalPath = path,
                            width = 64,
                            height = 96,
                            hash = "combined-hash-$index-${path.hashCode()}",
                        )
                    },
                )
                // Onaylı sayfalar ağır görüntü işlemeden geçmez; sayaç ilerlemesi yine işler.
                paths.forEach { path ->
                    db.pageReviewDao().upsert(
                        PageReviewEntity(
                            pagePath = path,
                            chapterId = chapterId,
                            isApproved = true,
                            updatedAt = 0L,
                        ),
                    )
                }
                store.markDone(paths[0], LocalStageProgressStore.STAGE_ANALYZE)

                val repository = ChapterAnalysisRepository(
                    chapterDao = db.chapterDao(),
                    pageDao = db.pageDao(),
                    bubbleDao = db.detectedBubbleDao(),
                    stitchDao = db.stitchedBubbleDao(),
                    pageReviewDao = db.pageReviewDao(),
                    onnxDetector = OnnxBubbleDetector(context),
                    ocrEngine = MlKitOcrEngine(),
                    sliceProcessor = PageSliceProcessor(),
                    regionExpander = BubbleRegionExpander(),
                    detectionSettings = DetectionSettingsStore(context),
                    translationSettingsStore = TranslationSettingsStore(context.translationSettingsDataStore),
                    database = db,
                    renderPatchDao = db.renderPatchDao(),
                    renderPatchCache = RenderPatchCacheManager(
                        File(context.cacheDir, RenderPatchCacheManager.DIR_NAME),
                    ),
                    translationCacheStore = RoomTranslationCacheStore(db.translationCacheDao()),
                    analysisTrace = AnalysisTrace(
                        context,
                        DetectionSettingsStore(context),
                        TraceScope(),
                    ),
                    koharuBridgeClient = koharuClient,
                    koharuCleanPageCache = cleanCache,
                    localStageProgressStore = store,
                )
                val source = FakeSource(paths)
                val translator = RecordingTranslator()
                val renderer = RecordingRenderer()
                val runner = buildRunner(
                    engine = repository,
                    chapterDao = db.chapterDao(),
                    source = source,
                    translator = translator,
                    renderer = renderer,
                )
                val events = mutableListOf<AnalysisProgress>()

                val summary = runner.analyzeAndTranslateChapter(chapterId) { events += it }

                // Sayfa 1 zaten analizli: ilk sayaç 1/3, yalnız 2 ve 3 işlenir.
                val analyzeEvents = events.filter { it.stage == STAGE_COMBINED_ANALYZE }
                assertEquals(listOf(1, 2, 3, 3), analyzeEvents.map { it.pageIndex })
                assertTrue(analyzeEvents.all { it.stage.startsWith("Algıla + Çevir · Algılanıyor") })
                // Ardından üç sayfa da çevrilir; aynı sayfa için ek yerel analiz çağrılmaz.
                assertEquals(
                    listOf("metin-p1", "metin-p2", "metin-p3"),
                    translator.requestedTexts,
                )
                assertEquals(3, renderer.bubbleCalls)
                assertEquals(0, source.ensureAnalyzedCalls)
                assertTrue(events.any { it.stage == STAGE_COMBINED_TRANSLATE })
                paths.forEach { path ->
                    assertTrue(store.isDone(path, LocalStageProgressStore.STAGE_ANALYZE))
                    assertTrue(store.isDone(path, LocalStageProgressStore.STAGE_TRANSLATE))
                }
                assertEquals(3, summary.totalPages)
                assertEquals(3, summary.translatedPages)
                assertNull(summary.error)
                assertEquals(ChapterStatus.TRANSLATED, db.chapterDao().getById(chapterId)?.status)
                // Yerel algıla + çevir zinciri Koharu köprüsüne hiç istek atmaz.
                assertEquals(0, koharuRequests.get())
            } finally {
                cleanCache.clearAll()
                db.close()
            }
        }

    @Test
    fun `duraklat analiz ve tamamlanan sayfa isaretlerini korur, ayni asamadan devam eder`() =
        runBlocking {
            val paths = createPages(3)
            val engine = FakeEngine(paths, store)
            val source = FakeSource(paths)
            val translator = RecordingTranslator().apply { blockOnText = "metin-p2" }
            val renderer = RecordingRenderer()
            val runner = buildRunner(
                engine = engine,
                chapterDao = FakeChapterDao(),
                source = source,
                translator = translator,
                renderer = renderer,
            )
            val queue = ChapterTranslationQueue(engine, runner)

            assertTrue(queue.enqueue(1L, TranslationQueueMode.ANALYZE_AND_TRANSLATE))
            waitUntil {
                store.isDone(paths[0], LocalStageProgressStore.STAGE_TRANSLATE) &&
                    queue.entries.value[1L]?.active == true
            }
            assertTrue(queue.pause(1L))

            val paused = queue.entries.value[1L]
            assertEquals("Duraklatıldı", paused?.stage)
            assertTrue(paused?.paused == true)
            assertTrue(store.isDone(paths[0], LocalStageProgressStore.STAGE_TRANSLATE))
            assertFalse(store.isDone(paths[1], LocalStageProgressStore.STAGE_TRANSLATE))
            assertFalse(store.isDone(paths[2], LocalStageProgressStore.STAGE_TRANSLATE))
            paths.forEach { path ->
                assertTrue(store.isDone(path, LocalStageProgressStore.STAGE_ANALYZE))
            }

            translator.blockOnText = null
            assertTrue(queue.resume(1L))
            waitUntil { queue.entries.value[1L] == null }

            // Tüm analiz işaretleri durduğu için devam analiz aşamasını açmaz.
            assertEquals(1, engine.analyzeCalls)
            assertEquals(1, translator.requestedTexts.count { it == "metin-p1" })
            paths.forEach { path ->
                assertTrue(store.isDone(path, LocalStageProgressStore.STAGE_ANALYZE))
                assertTrue(store.isDone(path, LocalStageProgressStore.STAGE_TRANSLATE))
            }
        }

    @Test
    fun `iptal tamamlanan sayfa isaretlerini korur ve devam kalanlari cevirir`() =
        runBlocking {
            val paths = createPages(3)
            val engine = FakeEngine(paths, store)
            val source = FakeSource(paths)
            val translator = RecordingTranslator().apply { blockOnText = "metin-p2" }
            val renderer = RecordingRenderer()
            val runner = buildRunner(
                engine = engine,
                chapterDao = FakeChapterDao(),
                source = source,
                translator = translator,
                renderer = renderer,
            )
            val queue = ChapterTranslationQueue(engine, runner)

            assertTrue(queue.enqueue(1L, TranslationQueueMode.ANALYZE_AND_TRANSLATE))
            waitUntil {
                store.isDone(paths[0], LocalStageProgressStore.STAGE_TRANSLATE) &&
                    queue.entries.value[1L]?.active == true
            }
            queue.cancel(1L)

            assertNull(queue.entries.value[1L])
            assertTrue(store.isDone(paths[0], LocalStageProgressStore.STAGE_TRANSLATE))
            assertFalse(store.isDone(paths[1], LocalStageProgressStore.STAGE_TRANSLATE))
            assertFalse(store.isDone(paths[2], LocalStageProgressStore.STAGE_TRANSLATE))
            paths.forEach { path ->
                assertTrue(store.isDone(path, LocalStageProgressStore.STAGE_ANALYZE))
            }

            translator.blockOnText = null
            assertTrue(queue.enqueue(1L, TranslationQueueMode.ANALYZE_AND_TRANSLATE))
            waitUntil { queue.entries.value[1L] == null }

            assertEquals(1, engine.analyzeCalls)
            assertEquals(1, translator.requestedTexts.count { it == "metin-p1" })
            paths.forEach { path ->
                assertTrue(store.isDone(path, LocalStageProgressStore.STAGE_TRANSLATE))
            }
        }
}
