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
            onnxDetector = OnnxBubbleDetector(context),
            ocrEngine = MlKitOcrEngine(),
            sliceProcessor = PageSliceProcessor(),
            regionExpander = BubbleRegionExpander(),
            detectionSettings = detectionSettings,
            translationSettingsStore = translationSettingsStore,
            database = db,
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
    fun `clearTranslations ozellestiriyor bolumu ANALYZED yapar`() = runBlocking {
        val chapterId = seedChapter(ChapterStatus.TRANSLATED)
        repo.clearTranslations(chapterId)

        val chapter = db.chapterDao().getById(chapterId)
        assertEquals(ChapterStatus.ANALYZED, chapter?.status)

        val bubbles = db.detectedBubbleDao().getByChapter(chapterId)
        assertEquals(1, bubbles.size)
    }
}
