package com.example.panelceviri

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.panelceviri.data.analysis.AnalysisTrace
import com.example.panelceviri.data.analysis.ChapterAnalysisRepository
import com.example.panelceviri.data.analysis.DetectionSettingsStore
import com.example.panelceviri.data.analysis.TraceScope
import com.example.panelceviri.data.local.PanelCeviriDatabase
import com.example.panelceviri.data.local.entity.ChapterEntity
import com.example.panelceviri.data.local.entity.FolderEntity
import com.example.panelceviri.data.local.entity.PageEntity
import com.example.panelceviri.data.render.GeneratedPatch
import com.example.panelceviri.data.render.RenderPatchCacheManager
import com.example.panelceviri.data.render.RenderPatchGenerator
import com.example.panelceviri.data.translation.PageTranslationSource
import com.example.panelceviri.data.translation.ResolvedTranslator
import com.example.panelceviri.data.translation.RenderedPatch
import com.example.panelceviri.data.translation.RoomPageTranslationSource
import com.example.panelceviri.data.translation.RoomTranslationCacheStore
import com.example.panelceviri.data.translation.TranslatePageUseCase
import com.example.panelceviri.data.translation.TranslationRenderer
import com.example.panelceviri.data.translation.TranslatorResolver
import com.example.panelceviri.domain.analysis.BubbleType
import com.example.panelceviri.domain.analysis.DetectedBubble
import com.example.panelceviri.domain.analysis.StitchedBubble
import com.example.panelceviri.domain.model.ChapterStatus
import com.example.panelceviri.domain.translation.EngineProfile
import com.example.panelceviri.domain.translation.TranslationBubbleResult
import com.example.panelceviri.domain.translation.TranslationEngineType
import com.example.panelceviri.domain.translation.TranslationRequest
import com.example.panelceviri.domain.translation.TranslationResult
import com.example.panelceviri.domain.translation.TranslationSettings
import com.example.panelceviri.domain.translation.Translator
import com.example.panelceviri.ml.detection.BubbleRegionExpander
import com.example.panelceviri.ml.detection.OnnxBubbleDetector
import com.example.panelceviri.ml.detection.PageSliceProcessor
import com.example.panelceviri.ml.ocr.DelegatingOcrEngine
import com.example.panelceviri.ml.ocr.MlKitOcrEngine
import com.example.panelceviri.ml.ocr.OcrEngine
import com.example.panelceviri.ml.ocr.OcrResult
import com.example.panelceviri.ml.ocr.OcrRoute
import com.example.panelceviri.ml.ocr.PaddleOcrEngine
import com.example.panelceviri.domain.analysis.SourceLang
import com.example.panelceviri.ml.render.DbNetTextMasker
import com.example.panelceviri.ml.render.LamaInpaintEngine
import com.example.panelceviri.ml.render.OpenCvInpainter
import com.example.panelceviri.ml.typeset.AndroidTypesetter
import java.io.File
import java.util.zip.ZipInputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

/**
 * ADIM 2: Chapter 27.cbz üzerinden gerçek üretim hattıyla tanılama replay'i.
 *
 * - Gerçek ONNX dedektörü, ML Kit OCR, OpenCV/InpaintPixelCore, ChapterAnalysisRepository,
 *   TranslatePageUseCase, TypesetLayoutEngine ve RenderPatchGenerator çalışır.
 * - Ağ yok: EchoFakeTranslator deterministik `[TR] <metin>` döndürür.
 * - Kullanıcının kütüphanesi/DataStore'u değişmez: bellek içi Room + geçici dosyalar.
 * - detailedPages: trace.jsonl tüm sayfalar için; ağır PNG'ler yalnız seçili sayfalarda.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class DiagnosticReplayTest {

    private lateinit var context: Context
    private lateinit var db: PanelCeviriDatabase
    private lateinit var detectionSettings: DetectionSettingsStore
    private lateinit var traceScope: TraceScope
    private lateinit var analysisTrace: AnalysisTrace
    private lateinit var repository: ChapterAnalysisRepository
    private lateinit var translateUseCase: TranslatePageUseCase
    private lateinit var recordingRenderer: RecordingRenderer
    private lateinit var echoTranslator: EchoFakeTranslator
    private var chapterId: Long = 0L
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val detailedPages = setOf(2, 3, 4, 5, 6, 13, 14, 17, 18, 26, 29, 30, 34, 52, 59, 60)
    private val focusPages = setOf(4, 5, 6, 13, 14, 18, 26, 29, 52, 59, 60)

    /** ADIM 4B: PaddleOCR odak sayfaları (AI Studio listesi). */
    private val paddleFocusPages = setOf(4, 5, 6, 13, 14, 18, 29, 52, 59, 60)

    private lateinit var delegatingOcr: DelegatingOcrEngine
    private lateinit var recordingOcr: RecordingOcrEngine
    private lateinit var baberuEngine: com.example.panelceviri.ml.ocr.BaberuOcrEngine

    @Before
    fun setUp() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, PanelCeviriDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val dataStore = PreferenceDataStoreFactory.create(scope = scope) {
            File(context.filesDir, "diagnostic_settings.preferences_pb")
        }
        detectionSettings = DetectionSettingsStore(context)
        traceScope = TraceScope()
        analysisTrace = AnalysisTrace(context, detectionSettings, traceScope)
        val sliceProcessor = PageSliceProcessor()
        val patchCache = RenderPatchCacheManager(File(context.cacheDir, RenderPatchCacheManager.DIR_NAME))
        val mlKit = MlKitOcrEngine()
        val paddle = PaddleOcrEngine(context, mlKit)
        baberuEngine = com.example.panelceviri.ml.ocr.BaberuOcrEngine(
            com.example.panelceviri.data.render.AiModelManager(context, okhttp3.OkHttpClient()),
            mlKit,
        )
        delegatingOcr = DelegatingOcrEngine(detectionSettings, paddle, baberuEngine, mlKit)
        recordingOcr = RecordingOcrEngine(delegatingOcr, traceScope)
        repository = ChapterAnalysisRepository(
            chapterDao = db.chapterDao(),
            pageDao = db.pageDao(),
            bubbleDao = db.detectedBubbleDao(),
            stitchDao = db.stitchedBubbleDao(),
            pageReviewDao = db.pageReviewDao(),
            onnxDetector = OnnxBubbleDetector(context),
            ocrEngine = recordingOcr,
            sliceProcessor = sliceProcessor,
            regionExpander = BubbleRegionExpander(),
            detectionSettings = detectionSettings,
            translationSettingsStore = com.example.panelceviri.data.translation.TranslationSettingsStore(dataStore),
            database = db,
            renderPatchDao = db.renderPatchDao(),
            renderPatchCache = patchCache,
            translationCacheStore = RoomTranslationCacheStore(db.translationCacheDao()),
            analysisTrace = analysisTrace,
            koharuBridgeClient = com.example.panelceviri.data.analysis.KoharuBridgeClient(
                okhttp3.OkHttpClient(),
            ),
            koharuCleanPageCache = com.example.panelceviri.data.render.KoharuCleanPageCache(context),
        )
        val generator = RenderPatchGenerator(
            inpainter = OpenCvInpainter(
                detectionSettings = detectionSettings,
                lamaInpaintEngine = LamaInpaintEngine(
                    com.example.panelceviri.data.render.AiModelManager(context, okhttp3.OkHttpClient()),
                ),
                dbNetTextMasker = DbNetTextMasker(context),
                traceScope = traceScope,
                koharuCleanPageCache = com.example.panelceviri.data.render.KoharuCleanPageCache(context),
            ),
            typesetter = AndroidTypesetter(context),
            cacheManager = patchCache,
            patchDao = db.renderPatchDao(),
            traceScope = traceScope,
        )
        recordingRenderer = RecordingRenderer(generator)
        echoTranslator = EchoFakeTranslator(traceScope)
        val source: PageTranslationSource = RoomPageTranslationSource(
            chapterDao = db.chapterDao(),
            pageDao = db.pageDao(),
            bubbleDao = db.detectedBubbleDao(),
            stitchDao = db.stitchedBubbleDao(),
            analysisRepository = repository,
        )
        translateUseCase = TranslatePageUseCase(
            source = source,
            cache = RoomTranslationCacheStore(db.translationCacheDao()),
            resolver = object : TranslatorResolver {
                override suspend fun resolve(instruction: String?): ResolvedTranslator =
                    ResolvedTranslator(
                        translator = echoTranslator,
                        profile = EngineProfile(
                            id = "echo-fake",
                            name = "Echo Fake",
                            type = TranslationEngineType.OPENAI,
                            supportsVision = false,
                        ),
                    )
            },
            renderer = recordingRenderer,
            traceScope = traceScope,
        )
        chapterId = prepareChapter()
    }

    @After
    fun tearDown() {
        if (::db.isInitialized) db.close()
    }

    // ------------------------------------------------------------------ veri

    private suspend fun prepareChapter(): Long {
        val cbz = File(context.filesDir, "diagnostic_inputs/chapter27.cbz").takeIf { it.isFile }
            ?: File(context.getExternalFilesDir(null), "diagnostic_inputs/chapter27.cbz")
        assertTrue("CBZ bulunamadı: ${cbz.absolutePath}", cbz.isFile)
        val outDir = File(context.filesDir, "diagnostic_extracted")
        outDir.deleteRecursively()
        outDir.mkdirs()
        ZipInputStream(cbz.inputStream().buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) continue
                if (!entry.name.matches(Regex(".*\\.(png|jpg|jpeg|webp)$", RegexOption.IGNORE_CASE))) continue
                File(outDir, entry.name).outputStream().use { zip.copyTo(it) }
            }
        }
        val pages = outDir.listFiles()?.sortedBy { it.name }.orEmpty()
        assertTrue("CBZ içinde görsel yok", pages.isNotEmpty())
        val folderId = db.folderDao().insert(FolderEntity(name = "diagnostic", createdAt = 0L))
        val createdChapterId = db.chapterDao().insert(
            ChapterEntity(
                folderId = folderId,
                title = "Chapter 27 diagnostic",
                pageCount = pages.size,
                status = ChapterStatus.RAW,
                createdAt = 0L,
            ),
        )
        val entities = pages.mapIndexed { index, file ->
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, options)
            PageEntity(
                chapterId = createdChapterId,
                index = index,
                originalPath = file.absolutePath,
                width = options.outWidth,
                height = options.outHeight,
                hash = file.name,
            )
        }
        db.pageDao().insertAll(entities)
        return createdChapterId
    }

    // ------------------------------------------------------------------ Test 3 (ADIM 3A odak)

    /**
     * Hızlı odak replay: yalnız verilen sayfalar analiz + çeviri edilir.
     * Kanıt karşılaştırması için aynı trace biçimi (overlay/rendered PNG dahil) üretilir.
     */
    private suspend fun quickReplay(
        runPrefix: String,
        pagesToReplay: Set<Int>,
        settings: TranslationSettings = TranslationSettings.DEFAULTS,
        forceCleanMethod: com.example.panelceviri.domain.render.CleanMethod? = null,
        targetChapterId: Long = chapterId,
    ) {
        val runId = "$runPrefix-" + System.currentTimeMillis()
        val traceRoot = File(context.filesDir, "debug_trace")
        analysisTrace.withTraceEnabled(
            runId = runId,
            batchId = runPrefix,
            detailedPages = pagesToReplay,
            rootDir = traceRoot,
        ) { session ->
            val pages = db.pageDao().getByChapter(targetChapterId).sortedBy { it.index }
            for (pageNumber in pagesToReplay.sorted()) {
                val page = pages.firstOrNull { it.index == pageNumber - 1 } ?: continue
                repository.analyzePage(targetChapterId, page.originalPath, page.index, page.width, page.height)
            }
            if (forceCleanMethod != null) {
                for (pageNumber in pagesToReplay.sorted()) {
                    val page = pages.firstOrNull { it.index == pageNumber - 1 } ?: continue
                    db.detectedBubbleDao().getByPage(page.originalPath).forEach { entity ->
                        val bubble = entity.toDomain()
                        repository.saveBubble(bubble.copy(manualCleanMethod = forceCleanMethod))
                    }
                    val after = db.detectedBubbleDao().getByPage(page.originalPath).map {
                        it.id.take(12) to it.manualCleanMethod
                    }
                    session.event(
                        0,
                        "forced_clean_update",
                        fields = mapOf(
                            "page" to pageNumber,
                            "requested" to forceCleanMethod.name,
                            "bubbles" to after,
                        ),
                    )
                }
            }
            for (pageNumber in pagesToReplay.sorted()) {
                val page = pages.firstOrNull { it.index == pageNumber - 1 } ?: continue
                translateUseCase.translatePage(
                    chapterId = targetChapterId,
                    pagePath = page.originalPath,
                    settings = settings,
                    pageIndexHint = page.index,
                )
                writeOverlayPng(session, page.index, page.originalPath)
                writeRenderedPng(session, page.index, page.originalPath)
            }
            session.event(0, "quick_replay_end", fields = mapOf("pages" to pagesToReplay))
        }
        assertTrue(File(traceRoot, runId).isDirectory)
        assertTrue(File(traceRoot, "$runId.zip").isFile)
    }

    @Test
    fun replayFocusPages() = runBlocking { quickReplay("run-adim3a", focusPages) }

    /** ADIM 3B: yalnız Sayfa 5 ve 18 (ONNX_TEXT BUBBLE, wall=0 kanıtlı). */
    @Test
    fun replayInpaintPages() = runBlocking { quickReplay("run-adim3b", setOf(5, 18)) }

    /** ADIM 3C: Sayfa 5, 18, 19 (p19 mask=0 sızıntı bug'ı). */
    @Test
    fun replayAdim3cPages() = runBlocking { quickReplay("run-adim3c", setOf(5, 18, 19)) }

    /**
     * ADIM 4B: PaddleOCR (ONNX) odak replay'i + motor/süre kaydı.
     * Varsayılan ayar PADDLE_ONNX ve modeller asset'te olduğu için OCR yolu
     * gerçekten Paddle olmalı; sessiz ML Kit düşüşü olmamalı.
     */
    @Test
    fun replayPaddleFocusPages() = runBlocking {
        assertTrue("Paddle modelleri asset'te bulunamadı", paddleAvailable())
        recordingOcr.records.clear()
        quickReplay("run-adim4b", paddleFocusPages)
        val records = recordingOcr.records.toList()
        assertTrue("Hiç OCR çağrısı kaydedilmedi", records.isNotEmpty())
        val routes = records.groupingBy { it.route?.name ?: "OVERRIDE" }.eachCount()
        assertEquals("OCR yönlendirmesi Paddle olmalı: $routes", 1, routes.size)
        assertTrue("Paddle yolu beklenirdi: $routes", routes.containsKey(OcrRoute.PADDLE.name))
        val engines = records.groupingBy { it.engine ?: "?" }.eachCount()
        val averageMs = records.map { it.durationMs }.average()
        println(
            "ADIM4B OCR kayit=${records.size} ortalamaMs=%.1f motorlar=%s".format(averageMs, engines),
        )
    }

    private fun paddleAvailable(): Boolean = runCatching {
        context.assets.open(PaddleOcrEngine.DET_ASSET).close()
        context.assets.open(PaddleOcrEngine.REC_ASSET).close()
        true
    }.getOrDefault(false)

    /** ADIM 4B hata ayıklama: Paddle hattını 2 sayfada hızlı dene. */
    @Test
    fun replayPaddleSmoke() = runBlocking { quickReplay("run-adim4b-smoke", setOf(4, 29)) }

    /** ADIM 4C final: varsayılan ML_KIT ile temizlenen sayfalar (4, 5, 13, 14, 18). */
    @Test
    fun replayFinalPages() = runBlocking { quickReplay("run-final", setOf(4, 5, 13, 14, 18)) }

    /** FAZ A2: S5, S6, S18, S52 (translateFreeText) canlı doğrulama. */
    @Test
    fun replayFazA2Pages() = runBlocking {
        quickReplay(
            runPrefix = "run-faz-a2",
            pagesToReplay = setOf(5, 6, 18, 52),
            settings = TranslationSettings.DEFAULTS.copy(translateFreeText = true),
        )
    }

    /** FAZ A3: S4, S5, S6, S18, S52 — LaMa 0..1 + deoverlap clip eşitleme + SOLID/LaMa yönlendirme. */
    @Test
    fun replayFazA3Pages() = runBlocking {
        detectionSettings.setAiInpaintEnabled(true)
        quickReplay(
            runPrefix = "run-faz-a3",
            pagesToReplay = setOf(4, 5, 6, 18, 52),
            settings = TranslationSettings.DEFAULTS.copy(translateFreeText = true),
        )
    }

    /** FAZ B1: ML Kit vs Baberu OCR canlı A/B (9 odak sayfası, gerçek üretim hattı). */
    @Test
    fun replayBaberuFocusPages() = runBlocking {
        assertTrue("Baberu modeli cihazda hazır değil", baberuEngine.isAvailable())
        detectionSettings.setOcrEngineMode(DelegatingOcrEngine.MODE_BABERU)
        try {
            recordingOcr.records.clear()
            quickReplay(
                runPrefix = "run-faz-b1",
                pagesToReplay = setOf(4, 5, 6, 13, 14, 18, 29, 52, 60),
                settings = TranslationSettings.DEFAULTS.copy(translateFreeText = true),
            )
            val records = recordingOcr.records.toList()
            assertTrue("Hiç OCR çağrısı kaydedilmedi", records.isNotEmpty())
            val routes = records.groupingBy { it.route?.name ?: "OVERRIDE" }.eachCount()
            assertTrue("Baberu yolu beklenirdi: $routes", routes.containsKey(OcrRoute.BABERU.name))
            val engines = records.groupingBy { it.engine ?: "?" }.eachCount()
            val averageMs = records.map { it.durationMs }.average()
            val maxMs = records.maxOf { it.durationMs }
            println(
                "FAZ B1 OCR kayit=${records.size} ortalamaMs=%.1f maksMs=%d motorlar=%s".format(
                    averageMs, maxMs, engines,
                ),
            )
        } finally {
            detectionSettings.setOcrEngineMode(DelegatingOcrEngine.MODE_ML_KIT)
        }
    }

    /** FAZ B1 A/B tabanı: aynı 9 sayfa ML Kit ile (Baberu ile yan yana kıyas). */
    @Test
    fun replayMlKitFocusPages() = runBlocking {
        recordingOcr.records.clear()
        quickReplay(
            runPrefix = "run-faz-b1-mlkit",
            pagesToReplay = setOf(4, 5, 6, 13, 14, 18, 29, 52, 60),
            settings = TranslationSettings.DEFAULTS.copy(translateFreeText = true),
        )
        val records = recordingOcr.records.toList()
        assertTrue("Hiç OCR çağrısı kaydedilmedi", records.isNotEmpty())
        val engines = records.groupingBy { it.engine ?: "?" }.eachCount()
        println(
            "FAZ B1 ML Kit kayit=${records.size} ortalamaMs=%.1f motorlar=%s".format(
                records.map { it.durationMs }.average(), engines,
            ),
        )
    }

    /** FAZ B2: Baberu güvenlik ağı + LaMa radius 7 + ince kutu puntosu canlı doğrulaması. */
    @Test
    fun replayFazB2Pages() = runBlocking {
        assertTrue("Baberu modeli cihazda hazır değil", baberuEngine.isAvailable())
        detectionSettings.setOcrEngineMode(
            com.example.panelceviri.data.analysis.DetectionSettingsStore.DEFAULT_OCR_MODE,
        )
        detectionSettings.setAiInpaintEnabled(true)
        recordingOcr.records.clear()
        quickReplay(
            runPrefix = "run-faz-b2",
            pagesToReplay = setOf(4, 5, 6, 13, 18, 29, 52, 60),
            settings = TranslationSettings.DEFAULTS.copy(translateFreeText = true),
        )
        val records = recordingOcr.records.toList()
        assertTrue("Hiç OCR çağrısı kaydedilmedi", records.isNotEmpty())
        val routes = records.groupingBy { it.route?.name ?: "OVERRIDE" }.eachCount()
        assertTrue("Baberu yolu beklenirdi: $routes", routes.containsKey(OcrRoute.BABERU.name))
        val engines = records.groupingBy { it.engine ?: "?" }.eachCount()
        println(
            "FAZ B2 OCR kayit=${records.size} motorlar=$engines ortalamaMs=%.1f".format(
                records.map { it.durationMs }.average(),
            ),
        )
    }

    /** FAZ C: Chapter 27'yi akıllı dilimle, yeni güvenli sayfaları analiz edip dikiş sayısını ölç. */
    @Test
    fun replaySmartStitchFullChapter27(): Unit = runBlocking {
        val pages = db.pageDao().getByChapter(chapterId).sortedBy { it.index }
        assertEquals(77, pages.size)
        val dimensions = pages.map { it.width to it.height }
        println(
            "FAZ C boyutlar: ${dimensions.groupingBy { it }.eachCount()} " +
                "toplamY=${dimensions.sumOf { it.second }}",
        )
        assertTrue(
            "Chapter 27 webtoon olmalı: ${dimensions.groupingBy { it }.eachCount()} " +
                "toplamY=${dimensions.sumOf { it.second }}",
            com.example.panelceviri.ml.stitch.WebtoonSmartStitcher.isWebtoonSeries(dimensions),
        )
        val outputDir = File(context.filesDir, "diagnostic_smart_stitch")
        outputDir.deleteRecursively()
        val started = System.currentTimeMillis()
        val result = com.example.panelceviri.ml.stitch.WebtoonSmartStitcher.restitchFiles(
            pages.map { File(it.originalPath) },
            outputDir,
        )
        val elapsed = System.currentTimeMillis() - started
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val sourceHeight = dimensions.sumOf { it.second }
        val sliceDimensions = result.outputFiles.map { file ->
            BitmapFactory.decodeFile(file.absolutePath, options)
            options.outWidth to options.outHeight
        }
        val sliceHeight = sliceDimensions.sumOf { it.second }
        assertTrue(
            "toplam yükseklik korunmalı: kaynak=$sourceHeight dilim=$sliceHeight",
            kotlin.math.abs(sliceHeight - sourceHeight) <= 2,
        )
        // Baskın genişlik: afiş 789x300 korunur, webtoon dilimleri 1280 px kalır.
        val banner = sliceDimensions.firstOrNull { it.first != 1280 }
        val webtoonSlices = sliceDimensions.count { it.first == 1280 }
        assertEquals(789 to 300, banner)
        assertTrue("webtoon dilimi olmalı", webtoonSlices > 0)
        assertTrue(
            "afiş dışında tüm dilimler 1280 px olmalı: ${sliceDimensions.groupBy { it.first }.mapValues { it.value.size }}",
            webtoonSlices + 1 == sliceDimensions.size,
        )

        val newChapterId = registerChapter("Smart Chapter 27", result.outputFiles)
        detectionSettings.setOcrEngineMode(DelegatingOcrEngine.MODE_ML_KIT)
        repository.analyzeChapter(newChapterId) { }
        val stitches = db.stitchedBubbleDao().getByChapter(newChapterId)
        val crossPageStitches = stitches.count { entity ->
            repository.decodeStitchParts(entity).map { it.pageIndex }.distinct().size > 1
        }
        val bubblesAfter = db.detectedBubbleDao().getByChapter(newChapterId).size
        File(context.filesDir, "faz_c_result.txt").writeText(
            "sourcePages=${pages.size}\nslices=${result.outputFiles.size}\n" +
                "restitchMs=$elapsed\nsourceHeight=$sourceHeight\nsliceHeight=$sliceHeight\n" +
                "emergencyCuts=${result.emergencyCuts}\n" +
                "banner=$banner\nwebtoonSlices=$webtoonSlices\n" +
                "widths=${sliceDimensions.groupBy { it.first }.mapValues { it.value.size }}\n" +
                "bubblesAfter=$bubblesAfter\nstitchesAfter=${stitches.size}\n" +
                "crossPageStitches=$crossPageStitches\n",
        )
    }

    /** FAZ C: dilimlenmiş sayfalarda Baberu + LaMa radius 7 + ince şerit elips doğrulaması. */
    @Test
    fun replaySmartStitchCriticalRender(): Unit = runBlocking {
        detectionSettings.setOcrEngineMode(
            com.example.panelceviri.data.analysis.DetectionSettingsStore.DEFAULT_OCR_MODE,
        )
        detectionSettings.setAiInpaintEnabled(true)
        val pages = db.pageDao().getByChapter(chapterId).sortedBy { it.index }
        val outputDir = File(context.filesDir, "diagnostic_smart_stitch_render")
        outputDir.deleteRecursively()
        val result = com.example.panelceviri.ml.stitch.WebtoonSmartStitcher.restitchFiles(
            pages.map { File(it.originalPath) },
            outputDir,
        )

        // İlginç orijinal sayfaların global y'sini dilim indeksine çevir.
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val sliceHeights = result.outputFiles.map { file ->
            BitmapFactory.decodeFile(file.absolutePath, options)
            options.outHeight
        }
        val sliceStarts = IntArray(sliceHeights.size)
        var cursor = 0
        for (i in sliceHeights.indices) {
            sliceStarts[i] = cursor
            cursor += sliceHeights[i]
        }
        val interesting = mutableSetOf<Int>()
        var pageTop = 0
        for (pageNumber in listOf(4, 6, 18, 52)) {
            val page = pages.first { it.index == pageNumber - 1 }
            val middle = pageTop + page.height / 2
            val sliceIndex = sliceStarts.indexOfLast { it <= middle }
            interesting += sliceIndex + 1
            pageTop += page.height
        }
        println("FAZ C render örnek dilimleri: $interesting / ${result.outputFiles.size}")

        val newChapterId = registerChapter("Smart Render Samples", result.outputFiles)
        quickReplay(
            runPrefix = "run-faz-c-render",
            pagesToReplay = interesting,
            settings = TranslationSettings.DEFAULTS.copy(translateFreeText = true),
            targetChapterId = newChapterId,
        )
        // SO SWEET ince elips kutu: orijinal sayfa 6 doğrudan (C.3 doğrulaması).
        quickReplay(
            runPrefix = "run-faz-c-ellipse",
            pagesToReplay = setOf(6),
            settings = TranslationSettings.DEFAULTS.copy(translateFreeText = true),
        )
    }

    /** Sprint 2: ikinci seri koyu baloncuk canlı kanıtı (kütüphaneye dokunmadan salt-okuma). */
    @Test
    fun replayDarkBubblePages(): Unit = runBlocking {
        val darkDir = File(context.filesDir, "diagnostic_inputs/dark_series")
        val files = darkDir.listFiles().orEmpty().filter { it.isFile }.sortedBy { it.name }
        assertEquals(3, files.size)
        val darkChapterId = registerChapter("Dark series", files)
        quickReplay(
            runPrefix = "run-sprint2-dark",
            pagesToReplay = setOf(1, 2, 3),
            settings = TranslationSettings.DEFAULTS.copy(translateFreeText = true),
            targetChapterId = darkChapterId,
        )
        val lines = mutableListOf<String>()
        for (page in db.pageDao().getByChapter(darkChapterId).sortedBy { it.index }) {
            val bubbles = db.detectedBubbleDao().getByPage(page.originalPath)
            val kept = bubbles.filter { !it.isIgnored && !it.ocrText.isNullOrBlank() }
            lines += "page=${page.index + 1} total=${bubbles.size} kept=${kept.size}"
            kept.forEach { lines += "   ${it.id.take(10)} ${it.ocrText?.replace("\n", " ")}" }
        }
        File(context.filesDir, "sprint2_dark_result.txt").writeText(lines.joinToString("\n"))
        val page1 = db.pageDao().getByChapter(darkChapterId).first { it.index == 0 }
        assertTrue(
            "Sayfa 1 koyu kutularda okunan baloncuk olmalı",
            db.detectedBubbleDao().getByPage(page1.originalPath).any { !it.isIgnored && !it.ocrText.isNullOrBlank() },
        )
        for (pageIndex in listOf(1, 2)) {
            val page = db.pageDao().getByChapter(darkChapterId).first { it.index == pageIndex }
            assertTrue(
                "Sayfa ${pageIndex + 1} siyah altigen + kirmizi yazi okunmali",
                db.detectedBubbleDao().getByPage(page.originalPath).any { !it.isIgnored && !it.ocrText.isNullOrBlank() },
            )
        }
    }

    private suspend fun registerChapter(title: String, files: List<File>): Long {
        val folderId = db.folderDao().insert(FolderEntity(name = title, createdAt = 0L))
        val newChapterId = db.chapterDao().insert(
            ChapterEntity(
                folderId = folderId,
                title = title,
                pageCount = files.size,
                status = ChapterStatus.RAW,
                createdAt = 0L,
            ),
        )
        val entities = files.mapIndexed { index, file ->
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, options)
            PageEntity(
                chapterId = newChapterId,
                index = index,
                originalPath = file.absolutePath,
                width = options.outWidth,
                height = options.outHeight,
                hash = file.name,
            )
        }
        db.pageDao().insertAll(entities)
        return newChapterId
    }

    /** Sprint 3: BATTERY_SAVER hız ölçümü (aynı 9 odak sayfa; BABERU ayarına rağmen ML Kit + LaMa'sız). */
    @Test
    fun replayBatterySaverFocusPages(): Unit = runBlocking {
        detectionSettings.setPerformanceMode(
            com.example.panelceviri.data.analysis.DetectionSettingsStore.PERFORMANCE_BATTERY_SAVER,
        )
        detectionSettings.setOcrEngineMode(DelegatingOcrEngine.MODE_BABERU)
        try {
            val started = System.currentTimeMillis()
            quickReplay(
                runPrefix = "run-sprint3-battery",
                pagesToReplay = setOf(4, 5, 6, 13, 14, 18, 29, 52, 60),
                settings = TranslationSettings.DEFAULTS.copy(translateFreeText = true),
            )
            File(context.filesDir, "sprint3_battery_ms.txt")
                .writeText("${System.currentTimeMillis() - started}")
        } finally {
            detectionSettings.setPerformanceMode(
                com.example.panelceviri.data.analysis.DetectionSettingsStore.PERFORMANCE_BALANCED,
            )
        }
    }

    /** ADIM A1: LaMa vs TELEA canlı testi (dokulu/çizim üstü + dikenli sayfalar). */
    @Test
    fun replayAiInpaintPages() = runBlocking {
        quickReplay(
            runPrefix = "run-faz-a1",
            pagesToReplay = setOf(5, 18, 51, 52),
            settings = TranslationSettings.DEFAULTS.copy(translateFreeText = true),
            forceCleanMethod = com.example.panelceviri.domain.render.CleanMethod.TELEA,
        )
    }

    // ------------------------------------------------------------------ Test 1

    @Test
    fun replayFullChapter27() = runBlocking {
        val runId = "run-adim2-" + System.currentTimeMillis()
        var analyzed = 0
        var translatedPages = 0
        val traceRoot = File(context.filesDir, "debug_trace")
        analysisTrace.withTraceEnabled(
            runId = runId,
            batchId = "chapter27-full",
            detailedPages = detailedPages,
            rootDir = traceRoot,
        ) { session ->
            session.event(0, "replay_start", fields = mapOf(
                "chapterId" to chapterId,
                "detailedPages" to detailedPages,
                "pageCount" to db.pageDao().getByChapter(chapterId).size,
            ))
            repository.analyzeChapter(chapterId) { }
            analyzed = db.pageDao().getByChapter(chapterId).size

            val pages = db.pageDao().getByChapter(chapterId).sortedBy { it.index }
            val stitches = db.stitchedBubbleDao().getByChapter(chapterId)
            val stitchPageIndexes = stitches.flatMap { entity ->
                repository.decodeStitchParts(entity).map { it.pageIndex }
            }.toSet()
            for (page in pages) {
                val pageNumber = page.index + 1
                val inStitch = page.index in stitchPageIndexes
                if (pageNumber !in detailedPages && !inStitch) continue
                translateUseCase.translatePage(
                    chapterId = chapterId,
                    pagePath = page.originalPath,
                    settings = TranslationSettings.DEFAULTS,
                    pageIndexHint = page.index,
                )
                translatedPages += 1
                writeOverlayPng(session, page.index, page.originalPath)
                writeRenderedPng(session, page.index, page.originalPath)
            }
            session.event(0, "replay_end", fields = mapOf(
                "analyzedPages" to analyzed,
                "translatedPages" to translatedPages,
                "stitchGroups" to stitches.size,
                "echoRequests" to echoTranslator.requests.size,
                "patchPages" to recordingRenderer.byPage.size,
            ))
        }
        assertEquals(77, analyzed)
        assertTrue("Hiç sayfa çevrilmedi", translatedPages > 0)
        val root = traceRoot
        assertTrue(File(root, runId).isDirectory)
        assertTrue(File(root, "$runId.zip").isFile)
        assertTrue(File(root, "$runId/trace.jsonl").isFile)
    }

    // ------------------------------------------------------------------ Test 2

    @Test
    fun verifyBehaviorEquivalenceOnAndroid() = runBlocking {
        for (pageNumber in listOf(4, 13, 14)) {
            val page = db.pageDao().getByChapter(chapterId).first { it.index == pageNumber - 1 }
            val withoutTrace = runPage(page, traceEnabled = false)
            val stitchesWithout = stitchSignature()
            val withTrace = runPage(page, traceEnabled = true)
            val stitchesWith = stitchSignature()
            assertEquals(
                "sayfa $pageNumber: tespit sonuçları değişmemeli",
                withoutTrace.map { it.signature() },
                withTrace.map { it.signature() },
            )
            assertEquals(
                "sayfa $pageNumber: dikiş kararı değişmemeli",
                stitchesWithout,
                stitchesWith,
            )
        }
    }

    private suspend fun runPage(page: PageEntity, traceEnabled: Boolean): List<DetectedBubble> {
        if (!traceEnabled) {
            val saved = traceScope.current
            traceScope.attach(null)
            return try {
                repository.analyzePage(
                    chapterId, page.originalPath, page.index, page.width, page.height,
                ).bubbles
            } finally {
                traceScope.attach(saved)
            }
        }
        var result: List<DetectedBubble> = emptyList()
        analysisTrace.withTraceEnabled(
            runId = "run-equiv-p${page.index + 1}-${System.currentTimeMillis()}",
            batchId = "equivalence",
            detailedPages = emptySet(),
        ) {
            result = repository.analyzePage(
                chapterId, page.originalPath, page.index, page.width, page.height,
            ).bubbles
        }
        return result
    }

    private suspend fun stitchSignature(): List<String> = db.stitchedBubbleDao()
        .getByChapter(chapterId)
        .map { entity ->
            val parts = repository.decodeStitchParts(entity)
            // OCR metni ML Kit'te deterministik değil; eşitlik KARAR düzeyinde ölçülür:
            // grup kimliği + parçalar (sayfa, kutu kaynaklı kararlı baloncuk kimliği).
            entity.groupId.take(8) + "|" + parts.joinToString(",") { "${it.pageIndex}:${it.bubbleId.take(8)}" }
        }
        .sorted()

    // ------------------------------------------------------------------ PNG'ler

    private suspend fun writeOverlayPng(
        session: com.example.panelceviri.data.analysis.TraceSession,
        pageIndex: Int,
        pagePath: String,
    ) {
        val pageFile = File(pagePath)
        val base = BitmapFactory.decodeFile(pageFile.absolutePath) ?: return
        val canvasBitmap = base.copy(Bitmap.Config.ARGB_8888, true) ?: base
        if (canvasBitmap !== base) base.recycle()
        try {
            val canvas = Canvas(canvasBitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 5f
            }
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = 30f
                style = Paint.Style.FILL
            }
            val bubbles = db.detectedBubbleDao().getByPage(pagePath)
                .map { it.toDomain() }
                .sortedBy { it.readingOrder }
            for (bubble in bubbles) {
                paint.color = when {
                    bubble.isIgnored -> Color.RED
                    bubble.effectiveType == BubbleType.BUBBLE -> Color.BLUE
                    bubble.effectiveType == BubbleType.FREE_TEXT -> Color.GREEN
                    bubble.effectiveType == BubbleType.SFX -> Color.rgb(255, 165, 0)
                    else -> Color.GRAY
                }
                canvas.drawRect(
                    bubble.box.left.toFloat(), bubble.box.top.toFloat(),
                    bubble.box.right.toFloat(), bubble.box.bottom.toFloat(), paint,
                )
                canvas.drawText(
                    "${bubble.readingOrder} ${bubble.effectiveType.name.take(3)}",
                    bubble.box.left.toFloat() + 4f,
                    (bubble.box.top + 26).toFloat(),
                    textPaint,
                )
            }
            val stitchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.MAGENTA
                strokeWidth = 7f
            }
            db.stitchedBubbleDao().getByChapter(chapterId).forEach { entity ->
                repository.decodeStitchParts(entity)
                    .filter { it.pageIndex == pageIndex }
                    .forEach { part ->
                        val y = if (part.box.top <= 2) 0f else part.box.bottom.toFloat()
                        canvas.drawLine(
                            part.box.left.toFloat(), y,
                            part.box.right.toFloat(), y,
                            stitchPaint,
                        )
                    }
            }
            session.saveBitmap(pageIndex + 1, "p${pageIndex + 1}", "overlay", canvasBitmap, force = true)
        } finally {
            canvasBitmap.recycle()
        }
    }

    private suspend fun writeRenderedPng(
        session: com.example.panelceviri.data.analysis.TraceSession,
        pageIndex: Int,
        pagePath: String,
    ) {
        val patches = recordingRenderer.byPage[pageIndex].orEmpty()
        if (patches.isEmpty()) return
        val base = BitmapFactory.decodeFile(pagePath) ?: return
        val canvasBitmap = base.copy(Bitmap.Config.ARGB_8888, true) ?: base
        if (canvasBitmap !== base) base.recycle()
        try {
            val canvas = Canvas(canvasBitmap)
            val filter = Paint(Paint.FILTER_BITMAP_FLAG)
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textAlign = Paint.Align.CENTER
            }
            for (generated in patches) {
                canvas.drawBitmap(
                    generated.patchBitmap,
                    generated.cropRect.left.toFloat(),
                    generated.cropRect.top.toFloat(),
                    filter,
                )
                val typeset = generated.typeset ?: continue
                textPaint.textSize = typeset.fontSizeSp
                var y = typeset.innerBox.top + typeset.fontSizeSp
                for (line in typeset.lines) {
                    canvas.drawText(line, typeset.innerBox.centerX.toFloat(), y, textPaint)
                    y += typeset.fontSizeSp * typeset.lineSpacing
                }
            }
            session.saveBitmap(pageIndex + 1, "p${pageIndex + 1}", "rendered", canvasBitmap, force = true)
        } finally {
            canvasBitmap.recycle()
        }
    }

    // ------------------------------------------------------------------ yardımcı

    private fun DetectedBubble.signature(): String =
        "$box|${type.name}|${effectiveType.name}|${ocrText ?: "-"}|${ocrRawText ?: "-"}|$isIgnored"

    /** OCR çağrılarını süre/motor/yönlendirme ile kaydeder (ADIM 4B benchmark). */
    private class RecordingOcrEngine(
        private val delegate: DelegatingOcrEngine,
        private val traceScope: TraceScope,
    ) : OcrEngine {
        data class Record(
            val engine: String?,
            val route: OcrRoute?,
            val durationMs: Long,
            val textLength: Int,
        )

        val records: MutableList<Record> = java.util.Collections.synchronizedList(mutableListOf())

        override suspend fun recognize(bitmap: Bitmap, sourceLang: SourceLang): OcrResult {
            val start = System.nanoTime()
            val result = delegate.recognize(bitmap, sourceLang)
            val durationMs = (System.nanoTime() - start) / 1_000_000
            val route = delegate.lastRoute
            records += Record(result.engine, route, durationMs, result.text.length)
            traceScope.current?.event(
                0,
                "ocr_timing",
                fields = mapOf(
                    "engine" to result.engine,
                    "route" to route?.name,
                    "durationMs" to durationMs,
                    "textLength" to result.text.length,
                    "sourceLang" to sourceLang.name,
                ),
            )
            return result
        }
    }

    /** Gerçek TranslatePageUseCase için deterministik, ağsız motor. */
    private class EchoFakeTranslator(private val traceScope: TraceScope) : Translator {
        override val engineLabel: String = "Echo Fake"
        override val supportsVision: Boolean = false
        val requests = mutableListOf<TranslationRequest>()

        override suspend fun translate(request: TranslationRequest): TranslationResult {
            requests += request
            val session = traceScope.current
            request.bubbles.forEach { item ->
                session?.event(
                    0,
                    "echo_translator_input",
                    fields = mapOf(
                        "requestId" to item.id,
                        "text" to item.text,
                        "isSfx" to item.isSfx,
                        "ocrConfidence" to item.ocrConfidence,
                        "hasImage" to (item.croppedImage != null),
                    ),
                )
            }
            return TranslationResult(
                bubbles = request.bubbles.map { item ->
                    TranslationBubbleResult(id = item.id, text = "[TR] ${item.text}")
                },
            )
        }
    }

    /** PatchTranslationRenderer ile aynı işi yapar + üretilen yamaları PNG için saklar. */
    private class RecordingRenderer(
        private val generator: RenderPatchGenerator,
    ) : TranslationRenderer {
        val byPage = mutableMapOf<Int, MutableList<GeneratedPatch>>()

        override suspend fun renderBubble(
            bubble: DetectedBubble,
            settings: TranslationSettings,
            textOverride: String?,
        ): RenderedPatch? {
            val generated = generator.generate(bubble, settings, textOverride) ?: return null
            byPage.getOrPut(generated.patch.pageIndex) { mutableListOf() } += generated
            return generated.toRendered()
        }

        override suspend fun renderStitchParts(
            parts: List<DetectedBubble>,
            texts: List<String>,
            settings: TranslationSettings,
            groupId: String,
        ): List<RenderedPatch> = generator
            .generateForStitchParts(parts, texts, settings, groupId)
            .onEach { generated ->
                byPage.getOrPut(generated.patch.pageIndex) { mutableListOf() } += generated
            }
            .map { it.toRendered() }

        private fun GeneratedPatch.toRendered(): RenderedPatch = RenderedPatch(
            patchKey = patch.patchKey,
            pagePath = patch.pagePath,
            pageIndex = patch.pageIndex,
            fontSizeSp = typeset?.fontSizeSp ?: patch.fontSizeSp,
        )
    }
}
