package com.example.panelceviri.data.analysis

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.panelceviri.data.analysis.AnalysisTrace
import com.example.panelceviri.data.analysis.TraceScope
import com.example.panelceviri.data.local.entity.ChapterEntity
import com.example.panelceviri.data.local.entity.DetectedBubbleEntity
import com.example.panelceviri.data.local.entity.FolderEntity
import com.example.panelceviri.data.local.entity.PageReviewEntity
import com.example.panelceviri.data.local.entity.StitchedBubbleEntity
import com.example.panelceviri.data.translation.translationSettingsDataStore
import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.BubbleType
import com.example.panelceviri.domain.analysis.DetectionSource
import com.example.panelceviri.domain.analysis.DetectedBubble
import com.example.panelceviri.domain.model.ChapterStatus
import com.example.panelceviri.data.translation.TranslationSettingsStore
import com.example.panelceviri.data.local.PanelCeviriDatabase
import com.example.panelceviri.data.local.entity.RenderPatchEntity
import com.example.panelceviri.data.render.RenderPatchCacheManager
import com.example.panelceviri.ml.detection.BubbleRegionExpander
import com.example.panelceviri.ml.detection.OnnxBubbleDetector
import com.example.panelceviri.ml.detection.PageSliceProcessor
import com.example.panelceviri.ml.ocr.MlKitOcrEngine
import kotlinx.coroutines.runBlocking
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
 * `clearDetection` / `clearTranslations` transaction testi: baloncuk, dikit ve
 * sayfa onayı silinirken dönüşüm tek halka girer.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ChapterAnalysisRepositoryClearTest {

    private lateinit var db: PanelCeviriDatabase
    private lateinit var repo: ChapterAnalysisRepository
    private lateinit var detectionSettings: DetectionSettingsStore
    private lateinit var cleanCache: com.example.panelceviri.data.render.KoharuCleanPageCache
    private lateinit var store: LocalStageProgressStore

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, PanelCeviriDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        detectionSettings = DetectionSettingsStore(context)
        cleanCache = com.example.panelceviri.data.render.KoharuCleanPageCache(context)
        store = LocalStageProgressStore(context)
        store.clearAll()
        val translationSettingsStore = TranslationSettingsStore(context.translationSettingsDataStore)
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
            translationSettingsStore = translationSettingsStore,
            database = db,
            renderPatchDao = db.renderPatchDao(),
            renderPatchCache = RenderPatchCacheManager(
                java.io.File(context.cacheDir, RenderPatchCacheManager.DIR_NAME),
            ),
            translationCacheStore = com.example.panelceviri.data.translation.RoomTranslationCacheStore(
                db.translationCacheDao(),
            ),
            analysisTrace = AnalysisTrace(context, detectionSettings, TraceScope()),
            koharuBridgeClient = KoharuBridgeClient(okhttp3.OkHttpClient()),
            koharuCleanPageCache = cleanCache,
            localStageProgressStore = store,
        )
    }

    @After
    fun tearDown() {
        store.clearAll()
        db.close()
    }

    private suspend fun seedChapter(status: String): Long {
        val folderId = db.folderDao().insert(FolderEntity(name = "F", createdAt = 0L))
        val chapterId = db.chapterDao().insert(
            ChapterEntity(
                folderId = folderId,
                title = "B1",
                pageCount = 1,
                status = status,
                createdAt = 0L,
            ),
        )
        val bubble = DetectedBubbleEntity.fromDomain(
            DetectedBubble(
                id = "b1",
                chapterId = chapterId,
                pagePath = "p.png",
                pageIndex = 0,
                box = BubbleBox(0, 0, 4, 4),
                type = BubbleType.BUBBLE,
                detectionSource = DetectionSource.ONNX,
            ),
        )
        db.detectedBubbleDao().upsert(bubble)
        db.stitchedBubbleDao().upsert(
            StitchedBubbleEntity(
                groupId = "g1",
                chapterId = chapterId,
                partsJson = "[]",
                combinedOcrText = null,
                ocrRawText = null,
                isApproved = false,
                isManual = false,
            ),
        )
        db.pageReviewDao().upsert(
            PageReviewEntity(
                pagePath = "p.png",
                chapterId = chapterId,
                isApproved = true,
                updatedAt = 0L,
            ),
        )
        return chapterId
    }

    @Test
    fun `clearDetection balonculu dikitleri onayi siler bolumu RAW doner`() = runBlocking {
        val chapterId = seedChapter(ChapterStatus.ANALYZED)
        repo.clearDetection(chapterId)

        val chapter = db.chapterDao().getById(chapterId)
        assertEquals(ChapterStatus.RAW, chapter?.status)

        assertTrue(db.detectedBubbleDao().getByChapter(chapterId).isEmpty())
        assertTrue(db.stitchedBubbleDao().getByChapter(chapterId).isEmpty())
        assertTrue(db.pageReviewDao().getByChapter(chapterId).isEmpty())
    }

    @Test
    fun `clearTranslations ve clearDetection bolum sayfalarinin ceviri onbellegini siler`() = runBlocking {
        val chapterId = seedChapter(ChapterStatus.TRANSLATED)
        db.pageDao().insertAll(
            listOf(
            com.example.panelceviri.data.local.entity.PageEntity(
                chapterId = chapterId,
                index = 1,
                originalPath = "p.png",
                width = 4,
                height = 4,
                hash = "sayfa-hash-1",
            ),
            ),
        )
        val cacheStore = com.example.panelceviri.data.translation.RoomTranslationCacheStore(
            db.translationCacheDao(),
        )
        cacheStore.put("k-bolum", "sayfa-hash-1", "tr", "m", mapOf("b1" to "eski"))
        cacheStore.put("k-diger", "baska-hash", "tr", "m", mapOf("b1" to "diger"))

        repo.clearTranslations(chapterId)

        assertEquals(null, cacheStore.get("k-bolum"))
        assertEquals("diger", cacheStore.get("k-diger")?.translations?.get("b1"))

        cacheStore.put("k-bolum2", "sayfa-hash-1", "tr", "m", mapOf("b1" to "eski2"))
        repo.clearDetection(chapterId)
        assertEquals(null, cacheStore.get("k-bolum2"))
    }

    @Test
    fun `clearTranslations ozellestiriyor bolumu ANALYZED yapar`() = runBlocking {
        val chapterId = seedChapter(ChapterStatus.TRANSLATED)
        repo.clearTranslations(chapterId)

        val chapter = db.chapterDao().getById(chapterId)
        assertEquals(ChapterStatus.ANALYZED, chapter?.status)

        val bubbles = db.detectedBubbleDao().getByChapter(chapterId)
        assertEquals(1, bubbles.size)
    }

    private suspend fun seedPatch(chapterId: Long): java.io.File {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dir = java.io.File(context.cacheDir, RenderPatchCacheManager.DIR_NAME)
        dir.mkdirs()
        val file = java.io.File(dir, "patch-$chapterId.webp").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        db.renderPatchDao().upsert(
            RenderPatchEntity(
                patchKey = "bubble:b1",
                chapterId = chapterId,
                pagePath = "p.png",
                pageIndex = 0,
                left = 0, top = 0, right = 4, bottom = 4,
                innerLeft = 0, innerTop = 0, innerRight = 4, innerBottom = 4,
                patchFilePath = file.absolutePath,
                inputHash = "hash-$chapterId",
                fontSizeSp = 12f,
                isOverflow = false,
                cleanMethod = "AUTO",
                updatedAt = 0L,
            ),
        )
        return file
    }

    @Test
    fun `clearTranslations render satirlarini ve webp dosyalarini siler kutulari korur`() = runBlocking {
        val chapterId = seedChapter(ChapterStatus.TRANSLATED)
        val patchFile = seedPatch(chapterId)

        repo.clearTranslations(chapterId)

        assertEquals(ChapterStatus.ANALYZED, db.chapterDao().getById(chapterId)?.status)
        assertTrue(db.renderPatchDao().getByChapter(chapterId).isEmpty())
        assertTrue(!patchFile.exists())
        assertEquals(1, db.detectedBubbleDao().getByChapter(chapterId).size)
    }

    @Test
    fun `clearDetection render satirlarini ve webp dosyalarini siler bolumu RAW yapar`() = runBlocking {
        val chapterId = seedChapter(ChapterStatus.ANALYZED)
        val patchFile = seedPatch(chapterId)

        repo.clearDetection(chapterId)

        assertEquals(ChapterStatus.RAW, db.chapterDao().getById(chapterId)?.status)
        assertTrue(db.renderPatchDao().getByChapter(chapterId).isEmpty())
        assertTrue(!patchFile.exists())
        assertTrue(db.detectedBubbleDao().getByChapter(chapterId).isEmpty())
    }

    @Test
    fun `clearTranslations analyze isaretini korur clearDetection ikisini de siler`() = runBlocking {
        val seed = seedTwoPages(ChapterStatus.TRANSLATED, translated = true)
        store.markDone(seed.page1, LocalStageProgressStore.STAGE_ANALYZE)
        store.markDone(seed.page1, LocalStageProgressStore.STAGE_TRANSLATE)
        store.markDone(seed.page2, LocalStageProgressStore.STAGE_ANALYZE)

        repo.clearTranslations(seed.chapterId)

        assertTrue(store.isDone(seed.page1, LocalStageProgressStore.STAGE_ANALYZE))
        assertFalse(store.isDone(seed.page1, LocalStageProgressStore.STAGE_TRANSLATE))
        assertTrue(store.isDone(seed.page2, LocalStageProgressStore.STAGE_ANALYZE))

        store.markDone(seed.page1, LocalStageProgressStore.STAGE_TRANSLATE)
        repo.clearDetection(seed.chapterId)

        assertFalse(store.isDone(seed.page1, LocalStageProgressStore.STAGE_ANALYZE))
        assertFalse(store.isDone(seed.page1, LocalStageProgressStore.STAGE_TRANSLATE))
        assertFalse(store.isDone(seed.page2, LocalStageProgressStore.STAGE_ANALYZE))
    }

    private data class TwoPageSeed(
        val chapterId: Long,
        val page1: String,
        val page2: String,
    )

    private suspend fun seedTwoPages(status: String, translated: Boolean): TwoPageSeed {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val folderId = db.folderDao().insert(FolderEntity(name = "F2", createdAt = 0L))
        val chapterId = db.chapterDao().insert(
            ChapterEntity(
                folderId = folderId,
                title = "B2",
                pageCount = 2,
                status = status,
                createdAt = 0L,
            ),
        )
        val stamp = System.nanoTime()
        val page1 = java.io.File(context.cacheDir, "koharu-page1-$stamp.png")
            .apply { writeBytes(byteArrayOf(1, 2, 3)) }.absolutePath
        val page2 = java.io.File(context.cacheDir, "koharu-page2-$stamp.png")
            .apply { writeBytes(byteArrayOf(1, 2, 3)) }.absolutePath
        db.pageDao().insertAll(
            listOf(
                com.example.panelceviri.data.local.entity.PageEntity(
                    chapterId = chapterId,
                    index = 0,
                    originalPath = page1,
                    width = 4,
                    height = 4,
                    hash = "two-hash-1-$stamp",
                ),
                com.example.panelceviri.data.local.entity.PageEntity(
                    chapterId = chapterId,
                    index = 1,
                    originalPath = page2,
                    width = 4,
                    height = 4,
                    hash = "two-hash-2-$stamp",
                ),
            ),
        )
        for ((index, pagePath) in listOf(page1, page2).withIndex()) {
            db.detectedBubbleDao().upsert(
                DetectedBubbleEntity.fromDomain(
                    DetectedBubble(
                        id = "b-$index",
                        chapterId = chapterId,
                        pagePath = pagePath,
                        pageIndex = index,
                        box = BubbleBox(0, 0, 4, 4),
                        type = BubbleType.BUBBLE,
                        detectionSource = DetectionSource.ONNX,
                        ocrText = "OCR-$index",
                        translatedText = if (translated) "TR-$index" else null,
                    ),
                ),
            )
            db.pageReviewDao().upsert(
                PageReviewEntity(
                    pagePath = pagePath,
                    chapterId = chapterId,
                    isApproved = true,
                    updatedAt = 0L,
                ),
            )
            cleanCache.put(pagePath, byteArrayOf(1, 2, 3))
            cleanCache.putFullRendered(pagePath, byteArrayOf(4, 5, 6))
        }
        return TwoPageSeed(chapterId, page1, page2)
    }

    @Test
    fun `clearKoharuDetection tek sayfayi temizler diger sayfayi korur`() = runBlocking {
        val seed = seedTwoPages(ChapterStatus.ANALYZED, translated = true)
        assertTrue(cleanCache.get(seed.page1) != null)
        assertTrue(cleanCache.getFullRendered(seed.page1) != null)

        val result = repo.clearKoharuDetection(seed.chapterId, 0)

        assertTrue(result.message.contains("Sayfa 1"))
        assertEquals(1, result.processedPages)
        assertTrue(db.detectedBubbleDao().getByPage(seed.page1).isEmpty())
        assertEquals(1, db.detectedBubbleDao().getByPage(seed.page2).size)
        assertTrue(db.pageReviewDao().getByChapter(seed.chapterId).none { it.pagePath == seed.page1 })
        assertTrue(db.pageReviewDao().getByChapter(seed.chapterId).any { it.pagePath == seed.page2 })
        assertEquals(null, cleanCache.get(seed.page1))
        assertEquals(null, cleanCache.getFullRendered(seed.page1))
        assertTrue(cleanCache.get(seed.page2) != null)
        assertTrue(cleanCache.getFullRendered(seed.page2) != null)
        assertEquals(ChapterStatus.ANALYZED, db.chapterDao().getById(seed.chapterId)?.status)
    }

    @Test
    fun `clearKoharuTranslations tek sayfada ceviri siler algilama ve temiz onbellegi korur`() =
        runBlocking {
            val seed = seedTwoPages(ChapterStatus.TRANSLATED, translated = true)
            val result = repo.clearKoharuTranslations(seed.chapterId, 0)

            assertTrue(result.message.contains("Sayfa 1"))
            val page1Bubbles = db.detectedBubbleDao().getByPage(seed.page1)
            assertEquals(1, page1Bubbles.size)
            assertEquals("OCR-0", page1Bubbles[0].ocrText)
            assertEquals(null, page1Bubbles[0].translatedText)
            val page2Bubbles = db.detectedBubbleDao().getByPage(seed.page2)
            assertEquals("TR-1", page2Bubbles[0].translatedText)
            assertEquals(null, cleanCache.getFullRendered(seed.page1))
            assertTrue(cleanCache.get(seed.page1) != null)
            assertTrue(cleanCache.get(seed.page2) != null)
            assertTrue(cleanCache.getFullRendered(seed.page2) != null)
            assertEquals(ChapterStatus.TRANSLATED, db.chapterDao().getById(seed.chapterId)?.status)
        }

    @Test
    fun `runKoharuPipeline kopru kapaliyken net turkce hata doner`() = runBlocking {
        detectionSettings.setKoharuBridgeEnabled(false)
        val result = repo.runKoharuPipeline(1L, null, setOf("detect", "recognize"))

        assertTrue(result.isError)
        assertTrue(result.message.contains("Koharu köprüsü kapalı"))
    }

    @Test
    fun `runKoharuPipeline inpaint translate kayitli blok yoksa bilgi doner`() = runBlocking {
        detectionSettings.setKoharuBridgeEnabled(true)
        val seed = seedTwoPages(ChapterStatus.ANALYZED, translated = false)
        db.detectedBubbleDao().deleteByChapter(seed.chapterId)

        val result = repo.runKoharuPipeline(seed.chapterId, null, setOf("inpaint", "translate"))

        assertEquals(false, result.isError)
        assertTrue(result.message.contains("kayıtlı algılama/OCR bloğu yok"))
    }
}
