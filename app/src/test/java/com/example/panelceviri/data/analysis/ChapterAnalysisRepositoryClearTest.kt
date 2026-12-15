package com.example.panelceviri.data.analysis

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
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

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, PanelCeviriDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val detectionSettings = DetectionSettingsStore(context)
        val translationSettingsStore = TranslationSettingsStore(context.translationSettingsDataStore)
        repo = ChapterAnalysisRepository(
            chapterDao = db.chapterDao(),
            pageDao = db.pageDao(),
            bubbleDao = db.detectedBubbleDao(),
            stitchDao = db.stitchedBubbleDao(),
            pageReviewDao = db.pageReviewDao(),
            onnxDetector = OnnxBubbleDetector(
                context,
                com.example.panelceviri.data.model.ModelStore(context),
            ),
            asconDetector = com.example.panelceviri.ml.detection.ascon.AsconBubbleDetector(
                context,
                com.example.panelceviri.data.model.ModelStore(context),
            ),
            ocrEngine = MlKitOcrEngine(),
            paddleOcr = com.example.panelceviri.ml.ocr.paddle.PaddleOcrEngine(
                com.example.panelceviri.data.model.ModelStore(context),
            ),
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
        )
    }

    @After
    fun tearDown() {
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
}
