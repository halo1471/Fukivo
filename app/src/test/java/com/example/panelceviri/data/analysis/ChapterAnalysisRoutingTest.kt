package com.example.panelceviri.data.analysis

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.panelceviri.data.local.PanelCeviriDatabase
import com.example.panelceviri.data.local.entity.ChapterEntity
import com.example.panelceviri.data.local.entity.FolderEntity
import com.example.panelceviri.data.local.entity.PageEntity
import com.example.panelceviri.data.render.KoharuCleanPageCache
import com.example.panelceviri.data.render.RenderPatchCacheManager
import com.example.panelceviri.data.translation.RoomTranslationCacheStore
import com.example.panelceviri.data.translation.TranslationSettingsStore
import com.example.panelceviri.data.translation.translationSettingsDataStore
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Normal "Algıla/Çevir" telefon içi motorda kalır; Koharu köprüsüne yalnız
 * runKoharuPipeline gider. Normal tarama eski Koharu önbelleğini temizler.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ChapterAnalysisRoutingTest {

    private lateinit var context: Context
    private lateinit var db: PanelCeviriDatabase
    private lateinit var detectionSettings: DetectionSettingsStore
    private lateinit var cleanCache: KoharuCleanPageCache
    private lateinit var repo: ChapterAnalysisRepository
    private lateinit var server: MiniHttpServer
    private val processRequests = AtomicInteger(0)

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, PanelCeviriDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        detectionSettings = DetectionSettingsStore(context)
        cleanCache = KoharuCleanPageCache(context)
        cleanCache.clearAll()
        processRequests.set(0)
        server = MiniHttpServer { request ->
            if (request.path == "/process_page") {
                processRequests.incrementAndGet()
                MiniResponse(
                    200,
                    "application/json",
                    """{"ok":true,"width":64,"height":96,"duration_ms":1,""" +
                        """"bubbles":[{"left":0,"top":0,"right":64,"bottom":96,"text":"KOHARU","is_sfx":false}]}""",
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
        db.close()
    }

    private fun createPagePng(): File {
        val file = File(context.cacheDir, "routing-${System.nanoTime()}.png")
        val bitmap = Bitmap.createBitmap(64, 96, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.WHITE)
        file.outputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        return file
    }

    private suspend fun seedChapter(page: File): Long {
        val folderId = db.folderDao().insert(FolderEntity(name = "F", createdAt = 0L))
        val chapterId = db.chapterDao().insert(
            ChapterEntity(
                folderId = folderId,
                title = "B",
                pageCount = 1,
                status = ChapterStatus.RAW,
                createdAt = 0L,
            ),
        )
        db.pageDao().insertAll(
            listOf(
                PageEntity(
                    chapterId = chapterId,
                    index = 0,
                    originalPath = page.absolutePath,
                    width = 64,
                    height = 96,
                    hash = "routing-hash-${page.name}",
                ),
            ),
        )
        return chapterId
    }

    @Test
    fun `koharu acikken normal tarama kopruye istek atmaz ve eski onbellegi siler`() = runBlocking {
        val page = createPagePng()
        assertNotNull(cleanCache.put(page.absolutePath, byteArrayOf(1, 2)))
        assertNotNull(cleanCache.putFullRendered(page.absolutePath, byteArrayOf(3, 4)))

        // Yerel dedektör Robolectric'te ML Kit'i çalıştıramazsa exception atabilir;
        // önemli olan köprüye istek gitmemesi ve önbelleğin silinmesi.
        val result = runCatching {
            repo.analyzePage(
                chapterId = null,
                pagePath = page.absolutePath,
                pageIndex = 0,
                pageWidth = 64,
                pageHeight = 96,
            )
        }.getOrNull()

        assertEquals("Koharu köprüsü normal taramada çağrılmamalı", 0, processRequests.get())
        assertNull(cleanCache.get(page.absolutePath))
        assertNull(cleanCache.getFullRendered(page.absolutePath))
        // Robolectric'te ML Kit yedeği çalışamayıp exception atabilir; önbellek
        // temizliği yerel hattın başladığını, 0 istek köprüye gidilmediğini kanıtlar.
        result?.let { assertFalse(it.detectorName.contains("Koharu")) }
        Unit
    }

    @Test
    fun `koharu hatti yalniz runKoharuPipeline ile kopruye gider`() = runBlocking {
        val page = createPagePng()
        val chapterId = seedChapter(page)

        val result = repo.runKoharuPipeline(
            chapterId = chapterId,
            pageIndex = 0,
            stages = setOf("detect", "recognize"),
        )

        assertTrue("Koharu köprüsü çağrılmalı", processRequests.get() > 0)
        assertFalse(result.isError)
        assertEquals(1, result.processedPages)
        assertEquals(listOf("KOHARU"), db.detectedBubbleDao().getByPage(page.absolutePath).map { it.ocrText })
    }
}
