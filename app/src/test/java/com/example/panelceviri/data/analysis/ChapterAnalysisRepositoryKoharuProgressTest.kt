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
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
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
 * `runKoharuPipeline`: canlı ilerleme sırası ve iptal güvenliği.
 * İptalde tamamlanmış sayfaların DB kayıtları korunur; yarım sayfa yazılmaz.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ChapterAnalysisRepositoryKoharuProgressTest {

    private lateinit var db: PanelCeviriDatabase
    private lateinit var repo: ChapterAnalysisRepository
    private lateinit var detectionSettings: DetectionSettingsStore
    private lateinit var server: MiniHttpServer
    private lateinit var cleanCache: KoharuCleanPageCache

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, PanelCeviriDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        detectionSettings = DetectionSettingsStore(context)
        cleanCache = KoharuCleanPageCache(context)
        cleanCache.clearAll()
        server = MiniHttpServer { request ->
            when (request.path) {
                "/process_page" -> MiniResponse(
                    200,
                    "application/json",
                    """{"ok":true,"width":4,"height":4,"duration_ms":1,""" +
                        """"bubbles":[{"left":0,"top":0,"right":4,"bottom":4,"text":"NEW","is_sfx":false}]}""",
                )
                else -> MiniResponse(404, "application/json", """{"ok":false}""")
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
        )
    }

    @After
    fun tearDown() {
        // Ayar deposu testler arasında paylaşılır: varsayılana döndür.
        runBlocking {
            detectionSettings.setKoharuBridgeEnabled(false)
            detectionSettings.setKoharuBridgeUrl(DetectionSettingsStore.KOHARU_DEFAULT_URL)
        }
        server.close()
        cleanCache.clearAll()
        db.close()
    }

    private suspend fun seedTwoPages(): Pair<Long, List<String>> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val folderId = db.folderDao().insert(FolderEntity(name = "F", createdAt = 0L))
        val chapterId = db.chapterDao().insert(
            ChapterEntity(
                folderId = folderId,
                title = "B",
                pageCount = 2,
                status = ChapterStatus.RAW,
                createdAt = 0L,
            ),
        )
        val stamp = System.nanoTime()
        val paths = (0..1).map { index ->
            File(context.cacheDir, "progress-page$index-$stamp.png")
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
                    hash = "progress-hash-$index-$stamp",
                )
            },
        )
        paths.forEachIndexed { index, path ->
            db.detectedBubbleDao().upsert(
                DetectedBubbleEntity.fromDomain(
                    DetectedBubble(
                        id = "old-$index",
                        chapterId = chapterId,
                        pagePath = path,
                        pageIndex = index,
                        box = BubbleBox(0, 0, 4, 4),
                        type = BubbleType.BUBBLE,
                        detectionSource = DetectionSource.ONNX,
                        ocrText = "OLD-$index",
                    ),
                ),
            )
        }
        return chapterId to paths
    }

    @Test
    fun `iptal tamamlanan sayfayi korur yarim sayfayi yazmaz ve ilerleme sirali gelir`() =
        runBlocking {
            val (chapterId, paths) = seedTwoPages()
            val events = mutableListOf<KoharuProgress>()
            var job: Job? = null
            job = launch {
                repo.runKoharuPipeline(
                    chapterId = chapterId,
                    pageIndex = null,
                    stages = setOf("detect", "recognize"),
                ) { progress ->
                    events += progress
                    // İlk sayfa tamamlanınca iptal: ikinci sayfa hiç işlenmez.
                    if (progress.completedCount == 1) job?.cancel()
                }
            }
            job.join()

            assertTrue("iş iptal edilmeliydi", job.isCancelled)
            assertEquals(listOf(0, 1, 1), events.map { it.completedCount })
            assertTrue(events.all { it.totalCount == 2 })
            assertEquals(1, events.first().currentPageNumber)
            assertTrue("son olay iptal işareti taşır", events.last().isCancelling)
            assertFalse(events.dropLast(1).any { it.isCancelling })

            // Sayfa 1 yeni sonuçla yazıldı, sayfa 2 dokunulmadan kaldı.
            assertEquals(listOf("NEW"), db.detectedBubbleDao().getByPage(paths[0]).map { it.ocrText })
            assertEquals(listOf("OLD-1"), db.detectedBubbleDao().getByPage(paths[1]).map { it.ocrText })
            // Bölüm durumu iptalde değişmez (son durum güncellemesi çalışmadı).
            assertEquals(ChapterStatus.RAW, db.chapterDao().getById(chapterId)?.status)

            // İptal `.done` işaretini korur: yalnız tamamlanan sayfa işaretli.
            assertTrue(cleanCache.isStageDone(paths[0], KoharuCleanPageCache.STAGE_DETECT_OCR))
            assertFalse(cleanCache.isStageDone(paths[1], KoharuCleanPageCache.STAGE_DETECT_OCR))

            // Devam: ilk progress tamamlanmış sayfayı X/Y olarak bildirir,
            // yalnız kalan sayfa köprüye gönderilir.
            val resumedEvents = mutableListOf<KoharuProgress>()
            val resumed = repo.runKoharuPipeline(
                chapterId = chapterId,
                pageIndex = null,
                stages = setOf("detect", "recognize"),
                skipCompleted = true,
            ) { resumedEvents += it }
            assertEquals(1, resumed.processedPages)
            assertEquals(1, resumedEvents.first().completedCount)
            assertEquals(2, resumedEvents.first().totalCount)
            assertTrue(cleanCache.isStageDone(paths[1], KoharuCleanPageCache.STAGE_DETECT_OCR))
        }

    @Test
    fun `islem etiketi asamalara gore secilir`() {
        assertEquals("Koharu · Tüm Hat", koharuOperationLabel(setOf("detect", "recognize", "inpaint", "translate")))
        assertEquals("Doldurma + Çeviri", koharuOperationLabel(setOf("inpaint", "translate")))
        assertEquals("Algılama + OCR", koharuOperationLabel(setOf("detect", "recognize")))
        assertEquals("Koharu", koharuOperationLabel(emptySet()))
    }
}
