package com.example.panelceviri.data.analysis

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.panelceviri.data.local.PanelCeviriDatabase
import com.example.panelceviri.data.local.entity.ChapterEntity
import com.example.panelceviri.data.local.entity.FolderEntity
import com.example.panelceviri.data.local.entity.PageEntity
import com.example.panelceviri.data.local.entity.PageReviewEntity
import com.example.panelceviri.data.render.KoharuCleanPageCache
import com.example.panelceviri.data.render.RenderPatchCacheManager
import com.example.panelceviri.data.translation.RoomTranslationCacheStore
import com.example.panelceviri.data.translation.TranslationSettingsStore
import com.example.panelceviri.data.translation.translationSettingsDataStore
import com.example.panelceviri.domain.analysis.AnalysisProgress
import com.example.panelceviri.domain.model.ChapterStatus
import com.example.panelceviri.ml.detection.BubbleRegionExpander
import com.example.panelceviri.ml.detection.OnnxBubbleDetector
import com.example.panelceviri.ml.detection.PageSliceProcessor
import com.example.panelceviri.ml.ocr.MlKitOcrEngine
import java.io.File
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Normal "Baloncukları tara (OCR)" kalıcı işaretçilerle kaldığı yerden devam
 * eder: işaretli sayfalar atlanır, sayaç atlananlarla birlikte X/total'dan
 * başlar, 0 baloncuklu biten sayfalar da işaretlenir.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ChapterAnalysisResumeTest {

    private lateinit var context: Context
    private lateinit var db: PanelCeviriDatabase
    private lateinit var detectionSettings: DetectionSettingsStore
    private lateinit var cleanCache: KoharuCleanPageCache
    private lateinit var store: LocalStageProgressStore
    private lateinit var repo: ChapterAnalysisRepository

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
        cleanCache.clearAll()
        store.clearAll()
        db.close()
    }

    private suspend fun seedFivePages(approveFrom: Int = 2): Pair<Long, List<String>> {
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
            File(context.cacheDir, "resume-normal-$index-$stamp.png")
                .apply { writeBytes(byteArrayOf(1, 2, 3, index.toByte())) }
                .absolutePath
        }
        db.pageDao().insertAll(
            paths.mapIndexed { index, path ->
                PageEntity(
                    chapterId = chapterId,
                    index = index,
                    originalPath = path,
                    width = 64,
                    height = 96,
                    hash = "resume-normal-hash-$index-$stamp",
                )
            },
        )
        for (index in approveFrom..4) {
            db.pageReviewDao().upsert(
                PageReviewEntity(
                    pagePath = paths[index],
                    chapterId = chapterId,
                    isApproved = true,
                    updatedAt = 0L,
                ),
            )
        }
        return chapterId to paths
    }

    @Test
    fun `ilk iki sayfa isaretliyken analiz 2-5ten baslar ve yalniz kalanlari isler`() = runBlocking {
        val (chapterId, paths) = seedFivePages()
        store.markDone(paths[0], LocalStageProgressStore.STAGE_ANALYZE)
        store.markDone(paths[1], LocalStageProgressStore.STAGE_ANALYZE)
        // Koharu 1-2 sayfayı algılama + OCR + çeviriyle bitirmiş olsa da
        // yerel analiz bunları yeniden işlemez.
        store.markDone(paths[0], LocalStageProgressStore.STAGE_TRANSLATE)
        store.markDone(paths[1], LocalStageProgressStore.STAGE_TRANSLATE)
        // Atlanacak sayfaların Koharu önbelleği varsa dokunulmamalı.
        assertNotNull(cleanCache.put(paths[0], byteArrayOf(1, 2)))
        assertNotNull(cleanCache.put(paths[1], byteArrayOf(3, 4)))

        val progress = mutableListOf<AnalysisProgress>()
        repo.analyzeChapter(chapterId) { progress += it }

        // İlk olay 0/5 değil 2/5 (yüzde 40) olmalı; sonra yalnız 3, 4, 5 işlenir.
        assertEquals(2, progress.first().pageIndex)
        assertEquals(5, progress.first().pageCount)
        assertEquals(40, progress.first().percent)
        assertEquals(listOf(2, 3, 4, 5, 5), progress.map { it.pageIndex })
        assertEquals(5, progress.last().pageCount)

        // Atlanan sayfalar analiz edilmedi: önbellekleri yerinde.
        assertNotNull(cleanCache.get(paths[0]))
        assertNotNull(cleanCache.get(paths[1]))

        // 0 baloncuklu biten sayfalar dahil tümü işaretlendi.
        paths.forEach { path ->
            assertTrue(store.isDone(path, LocalStageProgressStore.STAGE_ANALYZE))
        }
        assertEquals(5 to 5, repo.getStageProgressSummary(chapterId, LocalStageProgressStore.STAGE_ANALYZE))
    }

    @Test
    fun `clearTranslations ve clearDetection kalici isaretcileri temizler`() = runBlocking {
        val (chapterId, paths) = seedFivePages(approveFrom = 5)
        val path = paths[0]
        store.markDone(path, LocalStageProgressStore.STAGE_ANALYZE)
        store.markDone(path, LocalStageProgressStore.STAGE_TRANSLATE)

        repo.clearTranslations(chapterId)
        assertTrue(store.isDone(path, LocalStageProgressStore.STAGE_ANALYZE))
        assertFalse(store.isDone(path, LocalStageProgressStore.STAGE_TRANSLATE))

        repo.clearDetection(chapterId)
        assertFalse(store.isDone(path, LocalStageProgressStore.STAGE_ANALYZE))
        assertFalse(store.isDone(path, LocalStageProgressStore.STAGE_TRANSLATE))
    }
}
