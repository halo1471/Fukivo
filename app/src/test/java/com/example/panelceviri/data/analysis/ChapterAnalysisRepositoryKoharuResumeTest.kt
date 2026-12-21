package com.example.panelceviri.data.analysis

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.panelceviri.data.local.PanelCeviriDatabase
import com.example.panelceviri.data.local.entity.ChapterEntity
import com.example.panelceviri.data.local.entity.DetectedBubbleEntity
import com.example.panelceviri.data.local.entity.FolderEntity
import com.example.panelceviri.data.local.entity.PageEntity
import com.example.panelceviri.data.render.KoharuCleanPageCache
import com.example.panelceviri.data.render.RenderPatchCacheManager
import com.example.panelceviri.data.translation.RoomTranslationCacheStore
import com.example.panelceviri.data.translation.TranslationSettingsStore
import com.example.panelceviri.data.translation.translationSettingsDataStore
import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.BubbleType
import com.example.panelceviri.domain.analysis.DetectedBubble
import com.example.panelceviri.domain.analysis.DetectionSource
import com.example.panelceviri.domain.model.ChapterStatus
import com.example.panelceviri.ml.detection.BubbleRegionExpander
import com.example.panelceviri.ml.detection.OnnxBubbleDetector
import com.example.panelceviri.ml.detection.PageSliceProcessor
import com.example.panelceviri.ml.ocr.MlKitOcrEngine
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Koharu işlem hattı "kaldığı yerden devam et": tamamlanan sayfalar atlanır,
 * `skipCompleted=false` tüm bölümü baştan çalıştırır, 0 baloncuklu biten
 * sayfalar da tekrar gönderilmez.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ChapterAnalysisRepositoryKoharuResumeTest {

    private lateinit var context: Context
    private lateinit var db: PanelCeviriDatabase
    private lateinit var detectionSettings: DetectionSettingsStore
    private lateinit var cleanCache: KoharuCleanPageCache
    private lateinit var store: LocalStageProgressStore
    private lateinit var repo: ChapterAnalysisRepository
    private lateinit var server: MiniHttpServer
    private val processRequests = AtomicInteger(0)

    @Volatile
    private var lastRequest: MiniRequest? = null

    @Volatile
    private var emptyBubbles = false

    @Volatile
    private var includeRendered = true

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, PanelCeviriDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        detectionSettings = DetectionSettingsStore(context)
        cleanCache = KoharuCleanPageCache(context)
        cleanCache.clearAll()
        store = LocalStageProgressStore(context)
        store.clearAll()
        processRequests.set(0)
        lastRequest = null
        emptyBubbles = false
        includeRendered = true
        server = MiniHttpServer { request ->
            if (request.path == "/process_page") {
                lastRequest = request
                processRequests.incrementAndGet()
                val bubbles = if (emptyBubbles) {
                    "[]"
                } else {
                    """[{"left":0,"top":0,"right":4,"bottom":4,"text":"NEW","is_sfx":false}]"""
                }
                val rendered = if (includeRendered) {
                    ""","is_full_rendered":true,"rendered_image_base64":"AQID""""
                } else {
                    ""
                }
                MiniResponse(
                    200,
                    "application/json",
                    """{"ok":true,"width":4,"height":4,"duration_ms":1,"bubbles":$bubbles$rendered}""",
                )
            } else {
                MiniResponse(404, "application/json", """{"ok":false}""")
            }
        }
        runBlocking {
            detectionSettings.setKoharuBridgeEnabled(true)
            detectionSettings.setKoharuBridgeUrl("http://127.0.0.1:${server.port}")
        }
        repo = ChapterAnalysisRepository(
            chapterDao = db.chapterDao(),
            pageDao = db.pageDao(),
            bubbleDao = db.detectedBubbleDao(),
            stitchDao = db.stitchedBubbleDao(),
            pageReviewDao = db.pageReviewDao(),
            onnxDetector = OnnxBubbleDetector(context),
            ocrEngine = MlKitOcrEngine(),
            sliceProcessor = PageSliceProcessor(),
            regionExpander = BubbleRegionExpander(),
            detectionSettings = detectionSettings,
            translationSettingsStore = TranslationSettingsStore(context.translationSettingsDataStore),
            database = db,
            renderPatchDao = db.renderPatchDao(),
            renderPatchCache = RenderPatchCacheManager(
                File(context.cacheDir, RenderPatchCacheManager.DIR_NAME),
            ),
            translationCacheStore = RoomTranslationCacheStore(db.translationCacheDao()),
            analysisTrace = AnalysisTrace(context, detectionSettings, TraceScope()),
            koharuBridgeClient = KoharuBridgeClient(OkHttpClient()),
            koharuCleanPageCache = cleanCache,
            localStageProgressStore = store,
        )
    }

    @After
    fun tearDown() {
        runBlocking {
            detectionSettings.setKoharuBridgeEnabled(false)
            detectionSettings.setKoharuBridgeUrl(DetectionSettingsStore.KOHARU_DEFAULT_URL)
        }
        server.close()
        cleanCache.clearAll()
        store.clearAll()
        db.close()
    }

    private suspend fun seedFivePages(): Pair<Long, List<String>> {
        val folderId = db.folderDao().insert(FolderEntity(name = "F", createdAt = 0L))
        val chapterId = db.chapterDao().insert(
            ChapterEntity(
                folderId = folderId,
                title = "B",
                pageCount = 5,
                status = ChapterStatus.RAW,
                createdAt = 0L,
            ),
        )
        val stamp = System.nanoTime()
        val paths = (0..4).map { index ->
            File(context.cacheDir, "resume-page$index-$stamp.png")
                .apply { writeBytes(byteArrayOf(1, 2, 3)) }
                .absolutePath
        }
        db.pageDao().insertAll(
            paths.mapIndexed { index, path ->
                PageEntity(
                    chapterId = chapterId,
                    index = index,
                    originalPath = path,
                    width = 4,
                    height = 4,
                    hash = "resume-hash-$index-$stamp",
                )
            },
        )
        return chapterId to paths
    }

    private val fullStages = setOf("detect", "recognize", "inpaint", "translate")

    @Test
    fun `ilk iki sayfa isaretliyken devam yalniz kalan uc sayfayi gonderir`() = runBlocking {
        val (chapterId, paths) = seedFivePages()
        cleanCache.markStageDone(paths[0], KoharuCleanPageCache.STAGE_FULL)
        cleanCache.markStageDone(paths[1], KoharuCleanPageCache.STAGE_FULL)

        assertEquals(
            2 to 5,
            repo.getKoharuCompletionSummary(chapterId, KoharuCleanPageCache.STAGE_FULL),
        )

        val result = repo.runKoharuPipeline(
            chapterId = chapterId,
            pageIndex = null,
            stages = fullStages,
            skipCompleted = true,
        )

        assertFalse(result.isError)
        assertEquals(3, result.processedPages)
        assertEquals("Yalnız 3, 4, 5. sayfalar gönderilmeli", 3, processRequests.get())
        assertEquals(5 to 5, repo.getKoharuCompletionSummary(chapterId, KoharuCleanPageCache.STAGE_FULL))

        // Tüm sayfalar tamamlandıktan sonra tekrar devam: köprüye istek gitmez.
        val second = repo.runKoharuPipeline(
            chapterId = chapterId,
            pageIndex = null,
            stages = fullStages,
            skipCompleted = true,
        )
        assertEquals(3, processRequests.get())
        assertEquals(0, second.processedPages)
        assertTrue(second.message.contains("5/5"))
    }

    @Test
    fun `skipCompleted false tum bes sayfayi basindan gonderir`() = runBlocking {
        val (chapterId, paths) = seedFivePages()
        cleanCache.markStageDone(paths[0], KoharuCleanPageCache.STAGE_FULL)
        cleanCache.markStageDone(paths[1], KoharuCleanPageCache.STAGE_FULL)

        val result = repo.runKoharuPipeline(
            chapterId = chapterId,
            pageIndex = null,
            stages = fullStages,
            skipCompleted = false,
        )

        assertFalse(result.isError)
        assertEquals(5, result.processedPages)
        assertEquals(5, processRequests.get())
    }

    @Test
    fun `sifir baloncuklu biten sayfalar tekrar gonderilmez`() = runBlocking {
        emptyBubbles = true
        includeRendered = false
        val (chapterId, _) = seedFivePages()

        val first = repo.runKoharuPipeline(
            chapterId = chapterId,
            pageIndex = null,
            stages = fullStages,
            skipCompleted = true,
        )
        assertEquals(5, first.processedPages)
        assertEquals(5, processRequests.get())
        assertEquals(5 to 5, repo.getKoharuCompletionSummary(chapterId, KoharuCleanPageCache.STAGE_FULL))

        val second = repo.runKoharuPipeline(
            chapterId = chapterId,
            pageIndex = null,
            stages = fullStages,
            skipCompleted = true,
        )
        assertEquals("0 baloncuklu sayfalar tekrar gönderilmemeli", 5, processRequests.get())
        assertEquals(0, second.processedPages)
    }

    @Test
    fun `tek sayfa modu isaretli olsa da secili sayfayi calistirir`() = runBlocking {
        val (chapterId, paths) = seedFivePages()
        cleanCache.markStageDone(paths[2], KoharuCleanPageCache.STAGE_FULL)

        val result = repo.runKoharuPipeline(
            chapterId = chapterId,
            pageIndex = 2,
            stages = fullStages,
            skipCompleted = true,
        )

        assertFalse(result.isError)
        assertEquals(1, result.processedPages)
        assertEquals(1, processRequests.get())
    }

    @Test
    fun `analyze isaretli sayfada doldurma ceviri mevcut bloklari koharuya gonderir`() = runBlocking {
        val (chapterId, paths) = seedFivePages()
        db.detectedBubbleDao().upsert(
            DetectedBubbleEntity.fromDomain(
                DetectedBubble(
                    id = "k-bubble",
                    chapterId = chapterId,
                    pagePath = paths[0],
                    pageIndex = 0,
                    box = BubbleBox(10, 12, 40, 44),
                    type = BubbleType.BUBBLE,
                    detectionSource = DetectionSource.ONNX,
                    ocrText = "MERHABA DUNYA",
                ),
            ),
        )
        // Telefonda analyze bitmiş sayfa: Koharu yalnız doldurma + çeviri yapar.
        store.markDone(paths[0], LocalStageProgressStore.STAGE_ANALYZE)

        val result = repo.runKoharuPipeline(
            chapterId = chapterId,
            pageIndex = 0,
            stages = setOf("inpaint", "translate"),
            skipCompleted = true,
        )

        assertFalse(result.isError)
        val request = lastRequest!!
        assertTrue(request.query.contains("stages=inpaint,translate"))
        val blocksJson = String(
            java.util.Base64.getDecoder().decode(request.headers["x-bridge-blocks"]!!),
            Charsets.UTF_8,
        )
        assertTrue(blocksJson, blocksJson.contains("MERHABA DUNYA"))
        assertTrue(blocksJson, blocksJson.contains("\"left\":10"))
        assertTrue(blocksJson, blocksJson.contains("\"right\":40"))
    }

    @Test
    fun `bastan baslat ortak analyze ve translate isaretlerini yok sayar`() = runBlocking {
        val (chapterId, paths) = seedFivePages()
        paths.forEach { path ->
            store.markDone(path, LocalStageProgressStore.STAGE_ANALYZE)
            store.markDone(path, LocalStageProgressStore.STAGE_TRANSLATE)
        }

        val result = repo.runKoharuPipeline(
            chapterId = chapterId,
            pageIndex = null,
            stages = fullStages,
            skipCompleted = false,
        )

        assertFalse(result.isError)
        assertEquals(5, result.processedPages)
        assertEquals(5, processRequests.get())
    }

    @Test
    fun `asama kumeleri kalici anahtarlara eslenir`() {
        assertEquals(
            KoharuCleanPageCache.STAGE_FULL,
            koharuStageKey(setOf("detect", "recognize", "inpaint", "translate")),
        )
        assertEquals(
            KoharuCleanPageCache.STAGE_DETECT_OCR,
            koharuStageKey(setOf("detect", "recognize")),
        )
        assertEquals(
            KoharuCleanPageCache.STAGE_INPAINT_TRANSLATE,
            koharuStageKey(setOf("inpaint", "translate")),
        )
        assertEquals(null, koharuStageKey(setOf("detect")))
        assertEquals(null, koharuStageKey(emptySet()))
    }
}
