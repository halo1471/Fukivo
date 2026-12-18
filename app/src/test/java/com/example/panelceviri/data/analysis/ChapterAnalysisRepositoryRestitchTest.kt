package com.example.panelceviri.data.analysis

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.panelceviri.data.local.PanelCeviriDatabase
import com.example.panelceviri.data.local.entity.ChapterEntity
import com.example.panelceviri.data.local.entity.FolderEntity
import com.example.panelceviri.data.local.entity.PageEntity
import com.example.panelceviri.data.render.RenderPatchCacheManager
import com.example.panelceviri.data.translation.TranslationSettingsStore
import com.example.panelceviri.data.translation.translationSettingsDataStore
import com.example.panelceviri.domain.model.ChapterStatus
import com.example.panelceviri.ml.detection.BubbleRegionExpander
import com.example.panelceviri.ml.detection.OnnxBubbleDetector
import com.example.panelceviri.ml.detection.PageSliceProcessor
import com.example.panelceviri.ml.ocr.MlKitOcrEngine
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * FAZ C2: `restitchChapter` gerçek dosya sistemi garantisi - kaydedilen her
 * `PageEntity.originalPath` diskte var ve açılabilir; ikinci çalıştırma yeni
 * dosyaları silmez (ENOENT regresyonu).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChapterAnalysisRepositoryRestitchTest {

    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var db: PanelCeviriDatabase
    private lateinit var repo: ChapterAnalysisRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, PanelCeviriDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val detectionSettings = DetectionSettingsStore(context)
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
            translationCacheStore = com.example.panelceviri.data.translation.RoomTranslationCacheStore(
                db.translationCacheDao(),
            ),
            analysisTrace = AnalysisTrace(context, detectionSettings, TraceScope()),
            koharuBridgeClient = KoharuBridgeClient(okhttp3.OkHttpClient()),
            koharuCleanPageCache = com.example.panelceviri.data.render.KoharuCleanPageCache(context),
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun writePage(file: File, bubbleAt: Int) {
        val bitmap = Bitmap.createBitmap(200, 2000, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(Color.WHITE)
            Canvas(bitmap).apply {
                drawRect(20f, bubbleAt.toFloat(), 180f, (bubbleAt + 200).toFloat(), Paint().apply {
                    color = Color.BLACK
                })
                drawCircle(100f, bubbleAt + 100f, 60f, Paint().apply { color = Color.WHITE })
            }
            file.outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
        } finally {
            bitmap.recycle()
        }
    }

    private suspend fun seedChapter(directory: File): Long {
        val folderId = db.folderDao().insert(FolderEntity(name = "F", createdAt = 0L))
        val chapterId = db.chapterDao().insert(
            ChapterEntity(
                folderId = folderId,
                title = "C",
                pageCount = 3,
                status = ChapterStatus.RAW,
                createdAt = 0L,
            ),
        )
        val pages = (1..3).map { index ->
            val file = File(directory, "raw-%04d.png".format(index))
            writePage(file, bubbleAt = 300 * index)
            PageEntity(
                chapterId = chapterId,
                index = index,
                originalPath = file.absolutePath,
                width = 200,
                height = 2000,
                hash = "old$index",
            )
        }
        db.pageDao().insertAll(pages)
        return chapterId
    }

    private suspend fun assertAllPagesOnDisk(chapterId: Long) {
        val pages = db.pageDao().getByChapter(chapterId)
        assertTrue("sayfa kaydı olmalı", pages.isNotEmpty())
        for (page in pages) {
            val file = File(page.originalPath)
            assertTrue("diskte olmalı: ${file.absolutePath}", file.isFile && file.length() > 0)
            assertTrue(
                "açılabilmeli: ${file.absolutePath}",
                BitmapFactory.decodeFile(file.absolutePath) != null,
            )
        }
    }

    @Test
    fun `restitchChapter sonrasi sayfalar diskte ve ikinci kosu onlari silmez`() = runBlocking {
        val directory = temp.newFolder("chapter")
        val chapterId = seedChapter(directory)

        val first = repo.restitchChapter(chapterId)
        assertTrue("ilk dilimleme çalışmalı: $first", first > 0)
        assertAllPagesOnDisk(chapterId)
        for (index in 1..3) {
            assertTrue(
                "eski sayfa silinmeli: raw-$index",
                !File(directory, "raw-%04d.png".format(index)).exists(),
            )
        }

        // Regresyon: ikinci koşuda eski smart-*.png adlarıyla çakışsa bile yeni dosyalar silinmez.
        val second = repo.restitchChapter(chapterId)
        assertTrue("ikinci dilimleme çalışmalı: $second", second > 0)
        assertAllPagesOnDisk(chapterId)
    }
}
