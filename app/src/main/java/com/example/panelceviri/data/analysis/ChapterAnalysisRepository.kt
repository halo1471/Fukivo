package com.example.panelceviri.data.analysis

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.util.Log
import androidx.room.withTransaction
import com.example.panelceviri.data.local.ChapterDao
import com.example.panelceviri.data.local.DetectedBubbleDao
import com.example.panelceviri.data.local.PageDao
import com.example.panelceviri.data.local.PageReviewDao
import com.example.panelceviri.data.local.PanelCeviriDatabase
import com.example.panelceviri.data.local.RenderPatchDao
import com.example.panelceviri.data.render.RenderPatchCacheManager
import com.example.panelceviri.data.local.StitchedBubbleDao
import com.example.panelceviri.data.local.entity.DetectedBubbleEntity
import com.example.panelceviri.data.local.entity.PageReviewEntity
import com.example.panelceviri.data.local.entity.StitchedBubbleEntity
import com.example.panelceviri.data.translation.TranslationSettingsStore
import com.example.panelceviri.domain.analysis.AnalysisProgress
import com.example.panelceviri.domain.analysis.BoundaryStitchScorer
import com.example.panelceviri.domain.analysis.BubbleId
import com.example.panelceviri.domain.analysis.BubbleType
import com.example.panelceviri.domain.analysis.DetectedBubble
import com.example.panelceviri.domain.analysis.DetectionFingerprintProvider
import com.example.panelceviri.domain.analysis.DetectionModeResolver
import com.example.panelceviri.domain.analysis.DetectionPipelineMode
import com.example.panelceviri.domain.analysis.DetectionPolicy
import com.example.panelceviri.domain.analysis.DetectionSource
import com.example.panelceviri.domain.analysis.PageAnalysisResult
import com.example.panelceviri.domain.analysis.SourceLang
import com.example.panelceviri.domain.analysis.StitchPart
import com.example.panelceviri.domain.analysis.StitchedBubble
import com.example.panelceviri.domain.model.ChapterStatus
import com.example.panelceviri.ml.detection.BubbleContourMask
import com.example.panelceviri.ml.detection.BubbleLeakGuard
import com.example.panelceviri.ml.detection.BubbleRegionExpander
import com.example.panelceviri.ml.detection.BubbleDetector
import com.example.panelceviri.ml.detection.DetectionPostProcessor
import com.example.panelceviri.ml.detection.MlKitBlockDetector
import com.example.panelceviri.ml.detection.OnnxBubbleDetector
import com.example.panelceviri.ml.detection.PageSlicePlanner
import com.example.panelceviri.ml.detection.PageSliceProcessor
import com.example.panelceviri.ml.detection.RawDetection
import com.example.panelceviri.ml.detection.SfxClassifier
import com.example.panelceviri.ml.detection.SimpleLineGrouper
import com.example.panelceviri.ml.detection.TextLineBox
import com.example.panelceviri.ml.ocr.OcrEngine
import com.example.panelceviri.ml.ocr.paddle.PaddleOcrEngine
import com.example.panelceviri.ml.detection.SfxEnclosureWindow
import com.example.panelceviri.ml.detection.SfxEvidence
import com.example.panelceviri.ml.ocr.MlKitOcrEngine
import com.example.panelceviri.ml.ocr.OcrResult
import com.example.panelceviri.ml.ocr.OcrSecondPassSelector
import com.example.panelceviri.ml.ocr.OcrTextCleaner
import com.example.panelceviri.ml.ocr.OcrVariants
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Kuyruk tarafından kullanılan analiz motoru sözleşmesi. */
interface ChapterAnalysisEngine {
    suspend fun analyzeChapter(chapterId: Long, onProgress: suspend (AnalysisProgress) -> Unit)
    suspend fun analyzePage(
        chapterId: Long?,
        pagePath: String,
        pageIndex: Int,
        pageWidth: Int,
        pageHeight: Int,
    ): PageAnalysisResult

    suspend fun clearTranslations(chapterId: Long)
    suspend fun clearDetection(chapterId: Long)
    suspend fun onCancelled(chapterId: Long)
}

@Serializable
private data class StitchPartDto(
    val bubbleId: String,
    val pageIndex: Int,
    val pagePath: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
)

/**
 * Cihaz içi analiz deposu: sayfa dilimleme → algılama (ONNX/ML Kit yedeği) →
 * dilim içi birleştirme → OCR (+ SFX, sızıntı korumaları, 2. geçiş) → sayfa
 * sınırı birleştirme (stitch). Orijinal sayfa görseline asla dokunulmaz;
 * tüm iş `Dispatchers.Default`/`IO` üzerindedir.
 *
 * Yedek dedektör kuralı ([DetectionSettingsStore.useFallbackDetector]):
 * varsayılan false iken ONNX modeli varsa ONNX çalışır, yoksa otomatik
 * MlKitBlockDetector yedeğine düşülür; anahtar true ise ONNX varken bile
 * yedek dedektör zorlanır (ve kurtarma çalışmaz).
 */
@Singleton
class ChapterAnalysisRepository @Inject constructor(
    private val chapterDao: ChapterDao,
    private val pageDao: PageDao,
    private val bubbleDao: DetectedBubbleDao,
    private val stitchDao: StitchedBubbleDao,
    private val pageReviewDao: PageReviewDao,
    private val onnxDetector: OnnxBubbleDetector,
    private val asconDetector: com.example.panelceviri.ml.detection.ascon.AsconBubbleDetector,
    private val ocrEngine: MlKitOcrEngine,
    private val paddleOcr: PaddleOcrEngine,
    private val sliceProcessor: PageSliceProcessor,
    private val regionExpander: BubbleRegionExpander,
    private val detectionSettings: DetectionSettingsStore,
    private val translationSettingsStore: TranslationSettingsStore,
    private val database: PanelCeviriDatabase,
    private val renderPatchDao: RenderPatchDao,
    private val renderPatchCache: RenderPatchCacheManager,
    private val translationCacheStore: com.example.panelceviri.data.translation.TranslationCacheStore,
    private val fingerprintProvider: DetectionFingerprintProvider = DetectionFingerprintProvider.None,
) : ChapterAnalysisEngine {

    private val json = Json { ignoreUnknownKeys = true }

    /** Son analizde kullanılan etkin mod; değişirse ONNX oturumları bırakılır (13.2). */
    @Volatile
    private var lastEffectiveMode: DetectionPipelineMode? = null

    // ------------------------------------------------------------------ gözlem

    fun observeBubblesByPage(pagePath: String): Flow<List<DetectedBubble>> =
        bubbleDao.observeByPage(pagePath).map { entities -> entities.map { it.toDomain() } }

    fun observeBubblesByChapter(chapterId: Long): Flow<List<DetectedBubble>> =
        bubbleDao.observeByChapter(chapterId).map { entities -> entities.map { it.toDomain() } }

    suspend fun getBubblesByPage(pagePath: String): List<DetectedBubble> =
        bubbleDao.getByPage(pagePath).map { it.toDomain() }

    suspend fun getBubbleById(id: String): DetectedBubble? =
        bubbleDao.getById(id)?.toDomain()

    suspend fun getStitches(chapterId: Long): List<StitchedBubbleEntity> =
        stitchDao.getByChapter(chapterId)

    /** Birleşik grupları domain modeline çevirir (çeviri metni dahil). */
    suspend fun getStitchGroups(chapterId: Long): List<StitchedBubble> =
        stitchDao.getByChapter(chapterId).map { entity ->
            StitchedBubble(
                groupId = entity.groupId,
                chapterId = entity.chapterId,
                parts = decodeStitchParts(entity),
                combinedOcrText = entity.combinedOcrText,
                ocrRawText = entity.ocrRawText,
                isApproved = entity.isApproved,
                isManual = entity.isManual,
                translatedText = entity.translatedText,
                isTranslationManual = entity.isTranslationManual,
            )
        }

    fun decodeStitchParts(entity: StitchedBubbleEntity): List<StitchPart> = runCatching {
        json.decodeFromString<List<StitchPartDto>>(entity.partsJson).map { dto ->
            StitchPart(
                bubbleId = dto.bubbleId,
                pageIndex = dto.pageIndex,
                pagePath = dto.pagePath,
                box = com.example.panelceviri.domain.analysis.BubbleBox(
                    dto.left, dto.top, dto.right, dto.bottom,
                ),
            )
        }
    }.getOrDefault(emptyList())

    suspend fun isPageApproved(pagePath: String): Boolean =
        pageReviewDao.get(pagePath)?.isApproved == true

    // ------------------------------------------------------------- düzenleyici

    suspend fun saveBubble(bubble: DetectedBubble) {
        val stored = if (bubble.id.isBlank()) {
            bubble.copy(id = BubbleId.stableId(bubble.pagePath, bubble.box))
        } else {
            bubble
        }
        bubbleDao.upsert(DetectedBubbleEntity.fromDomain(stored))
    }

    suspend fun deleteBubble(id: String) = bubbleDao.deleteById(id)

    suspend fun setBubbleManualType(id: String, type: BubbleType?) {
        bubbleDao.updateType(id, type?.name)
        val existing = bubbleDao.getById(id) ?: return
        bubbleDao.update(existing.copy(isManual = type != null || existing.isManual))
    }

    suspend fun setBubbleIgnored(id: String, ignored: Boolean) = bubbleDao.setIgnored(id, ignored)

    suspend fun setTranslateOverride(id: String, text: String?) =
        bubbleDao.updateTranslationOverride(id, text?.trim()?.takeIf { it.isNotEmpty() },
            manual = !text.isNullOrBlank())

    suspend fun approveStitch(groupId: String, approved: Boolean) {
        val existing = stitchDao.getById(groupId) ?: return
        stitchDao.update(existing.copy(isApproved = approved))
    }

    suspend fun deleteStitch(groupId: String) = stitchDao.delete(groupId)

    suspend fun setPageApproved(pagePath: String, chapterId: Long?, approved: Boolean) {
        pageReviewDao.upsert(
            PageReviewEntity(
                pagePath = pagePath,
                chapterId = chapterId,
                isApproved = approved,
                updatedAt = System.currentTimeMillis(),
            ),
        )
    }

    // --------------------------------------------------------------- temizleme

    /**
     * Çeviriyi temizle: OCR/kutular korunur, bölüm ANALYZED olur.
     * Render yama satırları transaction içinde silinir; WebP dosyaları
     * transaction tamamlandıktan sonra IO'da silinir (orijinallere dokunulmaz).
     */
    override suspend fun clearTranslations(chapterId: Long) {
        var patchPaths: List<String> = emptyList()
        var pageHashes: List<String> = emptyList()
        database.withTransaction {
            patchPaths = renderPatchDao.getFilePathsByChapter(chapterId)
            pageHashes = pageDao.getByChapter(chapterId).map { it.hash }
            renderPatchDao.deleteByChapter(chapterId)
            bubbleDao.clearTranslations(chapterId)
            chapterDao.updateStatus(chapterId, ChapterStatus.ANALYZED)
            // Temizle sonrası tekrar çeviride eski önbellek dönmesin (#46).
            translationCacheStore.deleteByPageHashes(pageHashes)
        }
        renderPatchCache.deleteFiles(patchPaths)
    }

    /**
     * Algılamayı temizle (onaylı tam sıfırlama): kutular, dikişler, onaylar ve
     * render yamaları gider; bölüm RAW. Diskteki orijinal sayfa görsellerine
     * asla dokunulmaz; yalnız önbellek WebP'leri silinir.
     */
    override suspend fun clearDetection(chapterId: Long) {
        var patchPaths: List<String> = emptyList()
        var pageHashes: List<String> = emptyList()
        database.withTransaction {
            patchPaths = renderPatchDao.getFilePathsByChapter(chapterId)
            pageHashes = pageDao.getByChapter(chapterId).map { it.hash }
            renderPatchDao.deleteByChapter(chapterId)
            bubbleDao.deleteByChapter(chapterId)
            stitchDao.deleteByChapter(chapterId)
            pageReviewDao.deleteByChapter(chapterId)
            chapterDao.updateStatus(chapterId, ChapterStatus.RAW)
            translationCacheStore.deleteByPageHashes(pageHashes)
        }
        renderPatchCache.deleteFiles(patchPaths)
    }

    override suspend fun onCancelled(chapterId: Long) {
        withContext(NonCancellable) {
            val current = chapterDao.getById(chapterId)?.status
            if (current == ChapterStatus.ANALYZING || current == ChapterStatus.TRANSLATING) {
                chapterDao.updateStatus(chapterId, ChapterStatus.RAW)
            }
        }
    }

    // ------------------------------------------------------------------ analiz

    override suspend fun analyzeChapter(
        chapterId: Long,
        onProgress: suspend (AnalysisProgress) -> Unit,
    ) {
        val pages = pageDao.getByChapter(chapterId)
        if (pages.isEmpty()) {
            chapterDao.updateStatus(chapterId, ChapterStatus.ERROR)
            onProgress(AnalysisProgress(chapterId, STAGE_ERROR, 0))
            return
        }
        chapterDao.updateStatus(chapterId, ChapterStatus.ANALYZING)
        var completedPages = 0
        try {
            onProgress(AnalysisProgress(chapterId, STAGE_ANALYZING, 0, 0, pages.size))
            for (page in pages) {
                currentCoroutineContext().ensureActive()
                analyzePageInternal(
                    chapterId = chapterId,
                    pagePath = page.originalPath,
                    pageIndex = page.index,
                    pageWidthInput = page.width,
                    pageHeightInput = page.height,
                )
                completedPages += 1
                val percent = (completedPages * 100 / pages.size).coerceIn(0, 100)
                onProgress(
                    AnalysisProgress(chapterId, STAGE_ANALYZING, percent, completedPages, pages.size),
                )
            }
            stitchChapter(chapterId, pages.associate { it.index to it.height })
            chapterDao.updateStatus(chapterId, ChapterStatus.ANALYZED)
            onProgress(
                AnalysisProgress(chapterId, STAGE_DONE, 100, pages.size, pages.size),
            )
        } catch (cancellation: CancellationException) {
            withContext(NonCancellable) {
                chapterDao.updateStatus(chapterId, ChapterStatus.RAW)
            }
            throw cancellation
        } catch (throwable: Throwable) {
            withContext(NonCancellable) {
                chapterDao.updateStatus(chapterId, ChapterStatus.ERROR)
            }
            onProgress(
                AnalysisProgress(
                    chapterId,
                    STAGE_ERROR,
                    (completedPages * 100 / pages.size).coerceIn(0, 100),
                    completedPages,
                    pages.size,
                ),
            )
            throw throwable
        }
    }

    override suspend fun analyzePage(
        chapterId: Long?,
        pagePath: String,
        pageIndex: Int,
        pageWidth: Int,
        pageHeight: Int,
    ): PageAnalysisResult = analyzePageInternal(chapterId, pagePath, pageIndex, pageWidth, pageHeight)

    private suspend fun analyzePageInternal(
        chapterId: Long?,
        pagePath: String,
        pageIndex: Int,
        pageWidthInput: Int,
        pageHeightInput: Int,
    ): PageAnalysisResult = withContext(Dispatchers.Default) {
        val startedAt = System.currentTimeMillis()
        val (pageWidth, pageHeight) = resolveDimensions(pagePath, pageWidthInput, pageHeightInput)

        val existing = bubbleDao.getByPage(pagePath).map { it.toDomain() }
        val review = chapterId?.let { pageReviewDao.get(pagePath) }
        if (review?.isApproved == true) {
            return@withContext PageAnalysisResult(
                chapterId = chapterId,
                pagePath = pagePath,
                pageIndex = pageIndex,
                detectorName = "Atlandı (sayfa onaylı)",
                durationMs = System.currentTimeMillis() - startedAt,
                bubbles = existing.sortedBy { it.readingOrder },
            )
        }

        val manualPreserved = existing.filter { it.isManual }
        val ignoredExisting = existing.filter { it.isIgnored && !it.isManual }
        val sourceLang = resolveSourceLang()

        // Aşama 13.2: 5 modlu gerçek hat. Eksik modelde DetectionModeResolver
        // çalışabilir moda düşürür (uygulama engellenmez); düşüş loglanır.
        val requestedMode = detectionSettings.pipelineModeNow()
        val includeTextFree = detectionSettings.includeTextFreeNow()
        val asconReady = runCatching { asconDetector.isAvailable() }.getOrDefault(false)
        val paddleReady = runCatching { paddleOcr.isAvailable() }.getOrDefault(false)
        val legacyAssetReady = runCatching { onnxDetector.isLegacyModelAvailable() }.getOrDefault(false)
        val effectiveMode = DetectionModeResolver.resolve(
            requestedMode,
            asconReady,
            paddleReady,
            legacyAssetReady,
        )
        if (effectiveMode != requestedMode) {
            Log.w(
                TAG,
                "Algılama modu düştü: istenen=$requestedMode etkin=$effectiveMode " +
                    "(Ascon=$asconReady, Paddle=$paddleReady, eskiONNX=$legacyAssetReady)",
            )
        }
        // Mod değişince açık ONNX oturumları bırakılır (izolasyon; 13.2).
        if (lastEffectiveMode != null && lastEffectiveMode != effectiveMode) {
            runCatching { paddleOcr.release() }
            runCatching { asconDetector.releaseSessions() }
        }
        lastEffectiveMode = effectiveMode
        if (effectiveMode.requiresBubbleModel) {
            runCatching { asconDetector.resetDiagnostics() }
        }
        if (effectiveMode == DetectionPipelineMode.ONNX_MLKIT) {
            runCatching { onnxDetector.resetDiagnostics() }
        }
        val useLegacyOnnx = effectiveMode == DetectionPipelineMode.ONNX_MLKIT
        val useAscon = effectiveMode.requiresBubbleModel
        val usePaddleGrouped = effectiveMode == DetectionPipelineMode.PADDLE_GROUPED
        val usePaddleBubble = effectiveMode == DetectionPipelineMode.BUBBLE_PLUS_PADDLE
        val fallbackActive = effectiveMode == DetectionPipelineMode.MLKIT_FALLBACK
        val detectorName = when (effectiveMode) {
            DetectionPipelineMode.MLKIT_FALLBACK -> "ML Kit (yedek)"
            DetectionPipelineMode.ONNX_MLKIT -> OnnxBubbleDetector.DETECTOR_NAME
            DetectionPipelineMode.ASCON_MLKIT -> OnnxBubbleDetector.DETECTOR_NAME + " (Ascon)"
            DetectionPipelineMode.PADDLE_GROUPED -> "PaddleOCR (gruplu)"
            DetectionPipelineMode.BUBBLE_PLUS_PADDLE ->
                OnnxBubbleDetector.DETECTOR_NAME + " (Ascon + Paddle)"
        }

        val fallbackDetector = if (fallbackActive) {
            MlKitBlockDetector(sourceLang, DetectionSource.FALLBACK)
        } else {
            null
        }
        // Paddle modlarında ML Kit rescue kapalıdır (izolasyon: yalnız aktif
        // modun sınıfları çalışır; rescue kopyaları FREE_TEXT tersliği yapıyordu).
        val rescueDetector = if (
            !fallbackActive && !effectiveMode.requiresPaddle &&
            DetectionPolicy.shouldRunMlKitRescue(fallbackActive)
        ) {
            MlKitBlockDetector(
                sourceLang,
                DetectionSource.MLKIT_RESCUE,
                MlKitBlockDetector.RESCUE_SCORE,
            )
        } else {
            null
        }
        val primaryDetector: BubbleDetector? = when {
            useAscon -> asconDetector
            useLegacyOnnx -> onnxDetector
            usePaddleGrouped -> null // Paddle hatları paddleOcr üzerinden çalışır
            else -> fallbackDetector
        }

        val collected = mutableListOf<Pair<DetectedBubble, RawDetection>>()
        var slicesLoaded = 0
        var primaryReturnedCountTotal = 0
        try {
            val slices = sliceProcessor.loadSlices(pagePath, pageWidth, pageHeight)
            slicesLoaded = slices.size
            try {
                for (slice in slices) {
                    currentCoroutineContext().ensureActive()
                    // Mod 5 (hibrit): Ascon önce koşar, oturumu kapanır; Paddle ana
                    // gruplar + Ascon tamamlayıcıları birleşir (Baş Mimar şartı 1).
                    val primaryReturned: List<RawDetection> = if (
                        usePaddleGrouped || usePaddleBubble ||
                        effectiveMode == DetectionPipelineMode.ASCON_MLKIT
                    ) {
                        emptyList()
                    } else {
                        try {
                            primaryDetector!!.detect(slice.bitmap)
                        } catch (throwable: Throwable) {
                            if (throwable is kotlinx.coroutines.CancellationException) throw throwable
                            Log.w(TAG, "Birincil dedektör hata verdi; boş liste", throwable)
                            emptyList()
                        }
                    }
                    primaryReturnedCountTotal += primaryReturned.size
                    val primaryRaws = when {
                        usePaddleGrouped -> paddleGroupedRaws(slice.bitmap)
                        usePaddleBubble -> hybridPaddleAsconRaws(slice.bitmap, includeTextFree)
                        effectiveMode == DetectionPipelineMode.ASCON_MLKIT ->
                            asconDetector.detect(slice.bitmap, includeTextFree)
                                .filter { it.score >= DetectionPolicy.PRIMARY_CONFIDENCE }
                        effectiveMode == DetectionPipelineMode.ONNX_MLKIT ->
                            // text_free kapısı (Tur 1): Mod 1'in FREE_TEXT sınıfı
                            // anahtar kapalıyken hiç girmez.
                            primaryReturned.filter {
                                includeTextFree || it.type != BubbleType.FREE_TEXT
                            }
                        else -> primaryReturned
                    }
                    val slicePrimaryPageBoxes = primaryRaws.map { raw ->
                        raw.toPageBox(slice.plan.originY, slice.sampleSize, pageWidth, pageHeight)
                    }
                    for ((raw, pageBox) in primaryRaws.zip(slicePrimaryPageBoxes)) {
                        val bubble = raw.toBubble(
                            pageBox, slice, pageWidth, pageHeight, chapterId, pagePath, pageIndex,
                        )
                        collected += bubble to raw
                    }
                    // MLKIT_RESCUE: çift eşik altında kalan/metin tabanlı kurtarma.
                    if (rescueDetector != null) {
                        val rescueRaws = rescueDetector.detect(slice.bitmap)
                        for (raw in rescueRaws) {
                            val rescuePageBox = raw.toPageBox(
                                slice.plan.originY, slice.sampleSize, pageWidth, pageHeight,
                            )
                            val existingBoxes = collected.map { it.first.box } + slicePrimaryPageBoxes
                            if (DetectionPolicy.isRescueRedundantWithExisting(rescuePageBox, existingBoxes)) {
                                continue
                            }
                            if (!DetectionPolicy.isRescueTextPlausible(raw.textHint, sourceLang)) {
                                continue
                            }
                            val bubble = raw.toBubble(
                                rescuePageBox, slice, pageWidth, pageHeight,
                                chapterId, pagePath, pageIndex,
                            )
                            collected += bubble to raw
                        }
                    }
                }
            } finally {
                sliceProcessor.recycleAll(slices)
            }
        } finally {
            fallbackDetector?.close()
            rescueDetector?.close()
        }

        // Aynı sayfa içi dilim dikişi: üst üste binen dilimlerdeki aynı kutu
        // tek DetectedBubble olur; touchesTop/Bottom yalnız gerçek sayfa kenarı.
        val merged = mergeSliceDuplicates(collected.map { it.first }, pageHeight)
        val withoutLeaks = BubbleLeakGuard.filterEdgeBandLeaks(merged, pageHeight)
        val afterPostProcess = DetectionPostProcessor.postProcess(withoutLeaks, pageWidth, pageHeight)
        val primaryCandidates = collected.size
        val afterNms = afterPostProcess.size

        val withoutManualOverlaps = afterPostProcess.filter { candidate ->
            manualPreserved.none { manual ->
                manual.box.intersectionOverSmallerArea(candidate.box) >= MANUAL_OVERLAP_IOA
            }
        }.map { candidate ->
            val previouslyIgnored = ignoredExisting.firstOrNull { ignored ->
                ignored.box.intersectionOverSmallerArea(candidate.box) >= MANUAL_OVERLAP_IOA
            }
            if (previouslyIgnored != null && !candidate.isIgnored) {
                candidate.copy(
                    isIgnored = true,
                    ocrText = previouslyIgnored.ocrText,
                    ocrRawText = previouslyIgnored.ocrRawText,
                    ocrConfidence = previouslyIgnored.ocrConfidence,
                )
            } else {
                candidate
            }
        }

        val hintByBox = collected.associate { (bubble, raw) -> bubble.box to raw }
        val ocrResults = mutableListOf<DetectedBubble>()
        val diagnostics = CandidateDiagnostics()
        val deadline = startedAt + PAGE_OCR_BUDGET_MS
        for (candidate in withoutManualOverlaps) {
            currentCoroutineContext().ensureActive()
            val hint = hintByBox[candidate.box] ?: hintByBox.entries
                .firstOrNull { (box, _) -> box.iouWith(candidate.box) >= 0.5f }?.value
            // Tek kutudaki beklenmedik OCR hatası bölümü durdurmaz; kutu atlanır.
            val finished = try {
                recognizeCandidate(
                    candidate = candidate,
                    hint = hint,
                    pagePath = pagePath,
                    pageWidth = pageWidth,
                    pageHeight = pageHeight,
                    sourceLang = sourceLang,
                    allBoxes = withoutManualOverlaps.map { it.box },
                    withinBudget = System.currentTimeMillis() < deadline,
                    usePaddleOcr = effectiveMode.requiresPaddle,
                    includeTextFree = includeTextFree,
                    diagnostics = diagnostics,
                )
            } catch (throwable: Throwable) {
                if (throwable is kotlinx.coroutines.CancellationException) throw throwable
                diagnostics.hataAtlanan++
                if (diagnostics.firstError == null) {
                    diagnostics.firstError = describeThrowable(throwable)
                }
                diagnostics.recordExample(
                    candidate,
                    "istisna",
                    candidate.ocrText?.length ?: 0,
                    candidate.hasBubbleRegion,
                )
                Log.w(TAG, "Baloncuk OCR'ı atlandı (sayfa $pageIndex, kutu ${candidate.box})", throwable)
                null
            }
            if (finished == null) {
                continue // kurtarma metni yetersiz/OCR hatası: kutu atılır
            }
            ocrResults += finished
        }

        // Tanısal özet (Sorun 2 kanıt toplama): kutu sayıları + OCR boş oranı.
        if (Log.isLoggable(TAG, Log.DEBUG)) {
            val perSource = (ocrResults + manualPreserved)
                .groupingBy { it.detectionSource }.eachCount()
            Log.d(
                TAG,
                "sayfa $pageIndex mod=$effectiveMode dilim=${slicesLoaded} " +
                    "aday=${withoutManualOverlaps.size} ocrBos=${diagnostics.ocrBos} $perSource " +
                    "süre=${System.currentTimeMillis() - startedAt}ms",
            )
        }

        val combined = DetectionPostProcessor.assignReadingOrder(ocrResults + manualPreserved)
        val entities = combined.map { DetectedBubbleEntity.fromDomain(it) }
        bubbleDao.deleteAutoByPage(pagePath)
        if (entities.isNotEmpty()) bubbleDao.insertAll(entities)
        if (chapterId != null) {
            runCatching { fingerprintProvider.recordChapter(chapterId) }
        }

        PageAnalysisResult(
            chapterId = chapterId,
            pagePath = pagePath,
            pageIndex = pageIndex,
            detectorName = detectorName,
            durationMs = System.currentTimeMillis() - startedAt,
            bubbles = combined.sortedBy { it.readingOrder },
            diagnosticSummary = when {
                useAscon -> asconDetector.diagnosticSummary() +
                    chainDiagnosticSuffix(
                        collected.size,
                        afterNms,
                        withoutManualOverlaps.size,
                        ocrResults.size,
                        diagnostics,
                    )
                useLegacyOnnx -> onnxDetector.diagnosticSummary() +
                    " rescueAktif=${if (rescueDetector != null) "evet" else "hayır"} " +
                    "dönen=$primaryReturnedCountTotal " +
                    chainDiagnosticSuffix(
                        collected.size,
                        afterNms,
                        withoutManualOverlaps.size,
                        ocrResults.size,
                        diagnostics,
                    )
                else -> ""
            },
        )
    }

    /**
     * Ortak aday zinciri tanı eki (Tur 1 kalan-3): Mod 1 ve Mod 3 debug
     * çıktısında aynı formatta görünür. Yalnız sayaçlar; metin içeriği yok.
     */
    private fun chainDiagnosticSuffix(
        primaryCandidates: Int,
        afterNms: Int,
        manuelSonrasi: Int,
        ocrSonrasi: Int,
        diagnostics: CandidateDiagnostics,
    ): String = formatChainDiagnosticSuffix(
        primaryCandidates,
        afterNms,
        manuelSonrasi,
        ocrSonrasi,
        diagnostics,
    )

    /**
     * PADDLE_GROUPED: dilim bitmap'inde Det satırları + Rec (batch-8), satırlar
     * [SimpleLineGrouper] ile bloklara gruplanır. Kutular dilim koordinatlarındadır;
     * sayfa dönüşümü mevcut akışla yapılır. Model yoksa boş liste döner.
     *
     * İzolasyon (Mod 4): panel çizgisi bariyeri ve halka zemin istatistikleri
     * yalnız `ml/ocr/paddle` paketindeki yardımcıdan gelir; ayrı baloncuklardaki
     * satırlar siyah panel çizgisi/zemin uyumsuzluğunda asla karışmaz.
     */
    private suspend fun paddleGroupedRaws(
        bitmap: Bitmap,
        confirmedByAscon: List<com.example.panelceviri.domain.analysis.BubbleBox> = emptyList(),
    ): List<RawDetection> {
        val lines = paddleOcr.detectLines(bitmap)
        if (lines.isEmpty()) return emptyList()
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val barriers = com.example.panelceviri.ml.ocr.paddle.PaddlePanelBarriers
            .scan(pixels, bitmap.width, bitmap.height)
        val textLines = lines.map { line ->
            TextLineBox(
                text = line.text,
                box = line.box,
                bgLum = line.bgLum,
                bgVariance = line.bgVariance,
                bgSaturation = line.bgSaturation,
                fgSaturation = line.fgSaturation,
            )
        }
        // Karışma koruması: panel çizgisi VEYA siyah baloncuk konturu VEYA
        // belirgin hiza kayması varsa satırlar asla birleşmez (Foto 1 davası:
        // ana diyalog ile sol-alt iç konuşma satırları ayrı bloklar kalır).
        val blocks = SimpleLineGrouper.group(textLines) { upper, lower ->
            com.example.panelceviri.ml.ocr.paddle.PaddlePanelBarriers
                .isBarrierBetween(barriers, upper.box, lower.box) ||
                com.example.panelceviri.ml.ocr.paddle.PaddlePanelBarriers
                    .hasDarkContourBetween(pixels, bitmap.width, bitmap.height, upper.box, lower.box) ||
                com.example.panelceviri.ml.ocr.paddle.PaddlePanelBarriers
                    .isMisaligned(upper.box, lower.box)
        }
        val lineByBox = lines.associateBy { it.box }
        return blocks.mapNotNull { block ->
            if (block.box.width < 8 || block.box.height < 8) return@mapNotNull null
            val detScores = block.lines.mapNotNull { lineByBox[it.box]?.detScore }
            val confirmed = block.box.area > 0 && confirmedByAscon.any { asconBox ->
                block.box.intersectionAreaWith(asconBox).toFloat() >=
                    0.5f * block.box.area.toFloat()
            }
            RawDetection(
                box = block.box,
                type = BubbleType.BUBBLE,
                detectionSource = DetectionSource.ONNX,
                score = detScores.maxOrNull() ?: 0.90f,
                bubbleRegionPresent = confirmed,
                textHint = block.text,
                maxLineAngleDeg = block.maxAngleDeg,
                maxLineHeightPx = block.maxLineHeightPx,
                paddleGrouped = true,
            )
        }
    }

    /**
     * Mod 5 hibrit (Paddle ana + Ascon tamamlayıcı, Baş Mimar şartı 1):
     * Önce Ascon koşar ve kutuları hafif listede saklanır; Ascon oturumu
     * HEMEN kapatılır; sonra Paddle ana grupları üretir. Ascon'un
     * bubble/text_bubble kutuları Paddle gruplarını BUBBLE doğrulamada ve
     * Paddle'ın kaçırdığı (<%35 kapsanan) baloncuklarda tamamlayıcı okumada
     * kullanılır. İki dedektör oturumu RAM'de asla aynı anda bulunmaz.
     */
    private suspend fun hybridPaddleAsconRaws(
        sliceBitmap: Bitmap,
        includeTextFree: Boolean,
    ): List<RawDetection> {
        val asconAll = asconDetector.detect(sliceBitmap, includeTextFree)
            .filter { it.score >= DetectionPolicy.PRIMARY_CONFIDENCE }
        asconDetector.releaseSessions()
        val paddleRaws = paddleGroupedRaws(
            sliceBitmap,
            confirmedByAscon = asconAll.map { it.box },
        )
        val complement = asconAll.filter { ascon ->
            val covered = paddleRaws.maxOfOrNull { paddle ->
                paddle.box.intersectionAreaWith(ascon.box).toFloat() /
                    ascon.box.area.toFloat().coerceAtLeast(1f)
            } ?: 0f
            covered < 0.35f
        }.map { raw -> withPaddleBubbleText(raw, sliceBitmap) }
        return paddleRaws + complement
    }

    /**
     * BUBBLE_PLUS_PADDLE: Ascon baloncuğunun dilim içindeki kırpıntısını Paddle
     * ile okur (baloncuk içi tek satırlar + `\n` birleşimi). Metin boşsa hint
     * bırakılmaz; kırpım OCR'ı ML Kit/Paddle yedeğiyle yeniden denenir.
     */
    private suspend fun withPaddleBubbleText(raw: RawDetection, sliceBitmap: Bitmap): RawDetection {
        val box = raw.box.clampTo(sliceBitmap.width, sliceBitmap.height)
        if (box.width < 3 || box.height < 3) return raw
        val crop = copyRegion(sliceBitmap, box) ?: return raw
        return try {
            val text = paddleOcr.recognizeBubbleText(crop)
            if (text.isBlank()) raw else raw.copy(textHint = text)
        } finally {
            recycleOwned(crop)
        }
    }

    /** Sahibi yeni bitmap olan bölge kopyası; kaynak (dilim) asla recycle edilmez. */
    private fun copyRegion(source: Bitmap, box: com.example.panelceviri.domain.analysis.BubbleBox): Bitmap? {
        val clamped = box.clampTo(source.width, source.height)
        if (clamped.width < 1 || clamped.height < 1) return null
        val copy = Bitmap.createBitmap(clamped.width, clamped.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(copy)
        canvas.drawBitmap(
            source,
            Rect(clamped.left, clamped.top, clamped.right, clamped.bottom),
            Rect(0, 0, clamped.width, clamped.height),
            Paint(Paint.FILTER_BITMAP_FLAG),
        )
        return copy
    }

    /** Tek adayın OCR'ı (gerekirse 2. geçiş) + SFX sınıflandırması. Kurtarma elenirse null. */
    /**
     * Sayfa tanı sayaçları (Tur 1 kalan-3): aday zincirinin hangi halkada
     * öldüğünü gösterir. Yalnız çalışma anı; kalıcı değildir.
     */
    class CandidateDiagnostics {
        var ocrBos = 0
        var hataAtlanan = 0
        var firstError: String? = null
        var tinyElenen = 0
        var textFreeElenen = 0
        var rescueElenen = 0
        var mod1FreeElenen = 0
        var ornek: String? = null

        fun recordExample(candidate: DetectedBubble, reason: String, ocrLen: Int, region: Boolean) {
            if (ornek != null) return
            val box = candidate.box
            ornek = "(box=[${box.left},${box.top},${box.right},${box.bottom}] " +
                "wxh=${box.width}x${box.height} src=${candidate.detectionSource} " +
                "type=${candidate.effectiveType} region=$region ocrLen=$ocrLen elenmeSebebi=$reason)"
        }
    }

    private suspend fun recognizeCandidate(
        candidate: DetectedBubble,
        hint: RawDetection?,
        pagePath: String,
        pageWidth: Int,
        pageHeight: Int,
        sourceLang: SourceLang,
        allBoxes: List<com.example.panelceviri.domain.analysis.BubbleBox>,
        withinBudget: Boolean,
        usePaddleOcr: Boolean = false,
        includeTextFree: Boolean = false,
        diagnostics: CandidateDiagnostics? = null,
    ): DetectedBubble? {
        val rawText: String
        val confidence: Float?
        var maxAngle = hint?.maxLineAngleDeg ?: 0f
        var maxLineHeight = hint?.maxLineHeightPx ?: 0
        var regionPresent = candidate.hasBubbleRegion || hint?.bubbleRegionPresent == true
        val regionPoints: List<Pair<Int, Int>>?

        // FALLBACK ipucu şüpheliyse (örn. "BE 60 SURE", "I5") hızlı yolu atla:
        // kırpma OCR'ı + 2. geçiş varyantları rakam gürültüsüne karşı aday seçer.
        // Tur 1 kalan: FALLBACK/MLKIT_RESCUE hint'leri dilim OCR'ından gelir;
        // körüne kullanılmazlar — şüphede kırpım OCR'ı + 2. geçiş koşar.
        val fallbackLikeSource = candidate.detectionSource == DetectionSource.FALLBACK ||
            candidate.detectionSource == DetectionSource.MLKIT_RESCUE
        val hintSuspicious = fallbackLikeSource &&
            hint?.textHint?.let { OcrTextCleaner.hasSuspiciousDigitNoise(it) } == true
        // Paddle hatlarında (13.2) hint zaten Rec çıktısıdır; ONNX kaynaklı
        // dolu hint de hızlı yoldan geçer (Ascon hint'i her zaman null'dur).
        var paddleEnclosed: Boolean? = null
        // FREE_TEXT -> BUBBLE güvenli yükseltme (Tur 1 kalan): geniş pencerede
        // kontur + iç zemin (lum>=165, varyans<55, sat<0.25) birlikte aranır;
        // koşul sağlanmazsa aday FREE_TEXT kalır ve text_free kapısından elenir.
        var freeTextPromoted: Boolean? = null
        if (hint?.textHint != null && !hintSuspicious &&
            (candidate.detectionSource != DetectionSource.ONNX || hint.textHint.isNotBlank())
        ) {
            rawText = hint.textHint
            confidence = null
            regionPoints = null
            if (hint.paddleGrouped && !regionPresent) {
                // Sınıflandırma tersliği düzeltmesi: Paddle grubunun gerçekten
                // kapalı baloncukta olup olmadığı geniş pencerede doğrulanır;
                // doğrulanmazsa FREE_TEXT/SFX yolu uygulanır (aşağıda).
                val enclosed = verifyBubbleEnclosure(
                    candidate.box,
                    pagePath,
                    pageWidth,
                    pageHeight,
                )
                paddleEnclosed = enclosed
                if (enclosed) regionPresent = true
            } else if (hint.paddleGrouped) {
                paddleEnclosed = true
            }
            if (candidate.effectiveType == BubbleType.FREE_TEXT && !regionPresent && fallbackLikeSource) {
                val enclosed = verifyBubbleEnclosure(
                    candidate.box,
                    pagePath,
                    pageWidth,
                    pageHeight,
                ) && hasFlatLightInterior(candidate.box, pagePath)
                freeTextPromoted = enclosed
                if (enclosed) regionPresent = true
            }
        } else {
            val padded = BubbleLeakGuard.clampPaddingAgainstNeighbors(
                candidate.box, allBoxes, pageWidth, pageHeight,
            )
            val crop = sliceProcessor.crop(pagePath, padded) ?: Bitmap.createBitmap(
                padded.width.coerceAtLeast(32),
                padded.height.coerceAtLeast(32),
                Bitmap.Config.ARGB_8888,
            )
            try {
                // Foto 1-2 koruması: kırpım kenarına bitişik koyu panel çizgisi/
                // baloncuk konturu kenardan bağlı bileşen olarak beyazla maskelenir;
                // kenar çizgisi OCR'da harf ("s/o") diye okunmaz, iç glifler korunur.
                runCatching { BubbleLeakGuard.maskEdgeDarkContours(crop) }
                    .onFailure { throwable ->
                        if (throwable is CancellationException) throw throwable
                        diagnostics?.hataAtlanan = (diagnostics?.hataAtlanan ?: 0) + 1
                        if (diagnostics?.firstError == null) {
                            diagnostics?.firstError = describeThrowable(throwable)
                        }
                        Log.w(TAG, "Kenar maskesi atlandı (kırpım OCR'ı engellenmez)", throwable)
                    }
                val scaleX = if (padded.width > 0) crop.width.toFloat() / padded.width else 1f
                val scaleY = if (padded.height > 0) crop.height.toFloat() / padded.height else 1f
                val localBox = com.example.panelceviri.domain.analysis.BubbleBox.of(
                    ((candidate.box.left - padded.left) * scaleX).toInt(),
                    ((candidate.box.top - padded.top) * scaleY).toInt(),
                    ((candidate.box.right - padded.left) * scaleX).toInt(),
                    ((candidate.box.bottom - padded.top) * scaleY).toInt(),
                ).clampTo(crop.width, crop.height)

                var regionPagePoints: List<Pair<Int, Int>>? = null
                if (candidate.effectiveType == BubbleType.BUBBLE) {
                    val region = runCatching { regionExpander.expand(crop, localBox) }
                        .onFailure { throwable ->
                            if (throwable is CancellationException) throw throwable
                            diagnostics?.hataAtlanan = (diagnostics?.hataAtlanan ?: 0) + 1
                            if (diagnostics?.firstError == null) {
                                diagnostics?.firstError = describeThrowable(throwable)
                            }
                            Log.w(TAG, "Bölge genişletme atlandı (OCR engellenmez)", throwable)
                        }
                        .getOrNull()
                    if (region != null) {
                        regionPresent = true
                        regionPagePoints = region.points.map { (x, y) ->
                            (padded.left + if (scaleX > 0f) x / scaleX else x.toFloat()).toInt() to
                                (padded.top + if (scaleY > 0f) y / scaleY else y.toFloat()).toInt()
                        }
                    }
                }
                // Tur 1 kalan: FREE_TEXT adayının içi düz açık baloncuk zemini
                // ise bölge kanıtı sayılır (yükseltme kararı sonda uygulanır).
                if (!regionPresent && candidate.effectiveType == BubbleType.FREE_TEXT &&
                    fallbackLikeSource && hasFlatLightInterior(candidate.box, pagePath)
                ) {
                    regionPresent = true
                    freeTextPromoted = true
                }
                regionPoints = regionPagePoints

                val ocrBitmap = if (regionPagePoints != null) {
                    val localPoints = regionPagePoints.map { (x, y) ->
                        ((x - padded.left) * scaleX).toInt() to ((y - padded.top) * scaleY).toInt()
                    }
                    runCatching { BubbleContourMask.maskOutsideBubbleContourForOcr(crop, localPoints) }
                        .onFailure { throwable ->
                            if (throwable is CancellationException) throw throwable
                            diagnostics?.hataAtlanan = (diagnostics?.hataAtlanan ?: 0) + 1
                            if (diagnostics?.firstError == null) {
                                diagnostics?.firstError = describeThrowable(throwable)
                            }
                            Log.w(TAG, "Kontur maskesi atlandı (kırpım OCR engellenmez)", throwable)
                        }
                        .getOrDefault(crop)
                } else {
                    crop
                }
                try {
                    val textEngine: OcrEngine = if (usePaddleOcr) paddleOcr else ocrEngine
                    // Kök neden koruması: kırpım/maske zincirinde recycle edilmiş
                    // bitmap ML Kit'e gidemez. ocrBitmap crop'un kendisi ise
                    // (maskesiz yol) sahiplik crop'ta kalır; kopya ise sahibi biziz
                    // ve finally'de bırakılır. Recycle edilmişse temiz kopya alınır.
                    val safeOcrBitmap = if (ocrBitmap.isRecycled) {
                        copyBitmapSafe(ocrBitmap)
                    } else {
                        ocrBitmap
                    }
                    var result = textEngine.recognize(safeOcrBitmap, sourceLang)
                    if ((OcrSecondPassSelector.needsSecondPass(result) || hintSuspicious) && withinBudget) {
                        result = secondPass(safeOcrBitmap, sourceLang, result, textEngine)
                    }
                    rawText = result.text
                    confidence = result.confidence
                    maxAngle = maxOf(maxAngle, result.maxLineAngleDeg)
                    maxLineHeight = maxOf(maxLineHeight, result.maxLineHeightPx)
                } finally {
                    if (ocrBitmap !== crop) recycleOwned(ocrBitmap)
                }
            } finally {
                recycleOwned(crop)
            }
        }

        val cleaned = OcrTextCleaner.clean(rawText)
        if (cleaned.isBlank()) diagnostics?.ocrBos = (diagnostics?.ocrBos ?: 0) + 1
        if (candidate.detectionSource == DetectionSource.MLKIT_RESCUE &&
            !DetectionPolicy.isRescueTextPlausible(cleaned, sourceLang)
        ) {
            diagnostics?.rescueElenen = (diagnostics?.rescueElenen ?: 0) + 1
            diagnostics?.recordExample(candidate, "rescueMetinZayif", cleaned.length, regionPresent)
            return null
        }

        // Foto 3 koruması: bölge kanıtsız, küçük ve metni zayıf kutular
        // (saç/kıyafet dokusu uydurmaları) elenir. Beyaz baloncuk içindeki
        // kısa diyaloglar bölge kanıtıyla korunur (bkz. isTinyImplausibleBox).
        if (DetectionPolicy.isTinyImplausibleBox(candidate.box, regionPresent, cleaned)) {
            diagnostics?.tinyElenen = (diagnostics?.tinyElenen ?: 0) + 1
            diagnostics?.recordExample(candidate, "tiny", cleaned.length, regionPresent)
            Log.d(TAG, "Küçük uydurma kutu elendi: box=${candidate.box} text='$cleaned'")
            return null
        }

        // SFX kararı öncesi görüntü kanıtı: bölge doğrulanamadıysa ve kutu metin/
        // geometri olarak SFX'e adaysa, 8% kırpımın dışına taşan daha geniş bir
        // pencerede kapalı baloncuk zemini ara. Ferah/dikenli baloncukların konturu
        // küçük kırpımda görünmediği için SFX tetikleri tek başına karar veriyordu.
        val sfxCandidate = !regionPresent &&
            SfxClassifier.wouldBeSfx(cleaned, maxAngle, maxLineHeight, pageWidth)
        val enclosedByBubble = paddleEnclosed ?: if (sfxCandidate) {
            val enclosed = verifyBubbleEnclosure(candidate.box, pagePath, pageWidth, pageHeight)
            Log.d(
                SFX_TAG,
                "box=${candidate.box} angle=$maxAngle lineH=$maxLineHeight " +
                    "pageW=$pageWidth enclosed=$enclosed",
            )
            enclosed
        } else {
            false
        }

        val evidence = SfxEvidence(
            text = cleaned,
            detectionSource = candidate.detectionSource,
            bubbleRegionPresent = regionPresent,
            maxLineAngleDeg = maxAngle,
            maxLineHeightPx = maxLineHeight,
            pageWidth = pageWidth,
            enclosedByBubble = enclosedByBubble,
        )
        val finalType = SfxClassifier.classify(candidate.effectiveType, evidence)
        // Paddle grubu sınıflandırması: kapalı baloncuk doğrulandıysa BUBBLE,
        // doğrulanmadıysa SFX tetiği yoksa FREE_TEXT. text_free kapalıyken
        // FREE_TEXT paddle grupları (duvar/tabela yazıları) elenir.
        val paddleResolvedType: BubbleType? = paddleEnclosed?.let { enclosed ->
            when {
                enclosed -> BubbleType.BUBBLE
                finalType == BubbleType.SFX -> BubbleType.SFX
                else -> BubbleType.FREE_TEXT
            }
        }
        if (paddleResolvedType == BubbleType.FREE_TEXT && !includeTextFree) {
            diagnostics?.textFreeElenen = (diagnostics?.textFreeElenen ?: 0) + 1
            diagnostics?.recordExample(candidate, "paddleFreeText", cleaned.length, regionPresent)
            Log.d(TAG, "Paddle FREE_TEXT elendi (text_free kapalı): box=${candidate.box} text='$cleaned'")
            return null
        }
        // FREE_TEXT -> BUBBLE güvenli yükseltme (Tur 1 kalan): kontur + düz
        // açık iç zemin birlikte kanıtlanırsa tip BUBBLE olur; aksi hâlde
        // aday FREE_TEXT kalır ve text_free kapısından elenir (siyah kartvizit,
        // tahta menü, neon tabela ASLA yükseltilmez).
        val resolvedFreeTextType: BubbleType? = if (
            freeTextPromoted == true && candidate.effectiveType == BubbleType.FREE_TEXT
        ) {
            BubbleType.BUBBLE
        } else {
            null
        }
        if (resolvedFreeTextType == null && freeTextPromoted == false &&
            candidate.effectiveType == BubbleType.FREE_TEXT && !includeTextFree && fallbackLikeSource
        ) {
            diagnostics?.textFreeElenen = (diagnostics?.textFreeElenen ?: 0) + 1
            diagnostics?.recordExample(candidate, "yukseltmeYok", cleaned.length, regionPresent)
            Log.d(TAG, "FREE_TEXT elendi (text_free kapalı, yükseltme yok): box=${candidate.box} text='$cleaned'")
            return null
        }
        val lowConfidence = confidence?.let { it < OcrResult.LOW_CONFIDENCE_THRESHOLD } ?: cleaned.isBlank()

        return candidate.copy(
            id = BubbleId.stableId(pagePath, candidate.box),
            type = resolvedFreeTextType ?: paddleResolvedType
                ?: if (finalType == BubbleType.SFX) BubbleType.SFX else candidate.type,
            manualType = candidate.manualType,
            ocrText = cleaned.ifBlank { null },
            ocrRawText = rawText.ifBlank { null },
            ocrConfidence = confidence,
            lowConfidence = lowConfidence,
            hasBubbleRegion = regionPresent,
            bubbleRegionPoints = regionPoints,
            maxLineAngleDeg = maxOf(candidate.maxLineAngleDeg, maxAngle),
            maxLineHeightPx = maxOf(candidate.maxLineHeightPx, maxLineHeight),
            // Arka plan dekoratif/tabela yazısı: kontursuz + dokulu/renkli zeminde yok say.
            isIgnored = candidate.isIgnored || DetectionPolicy.shouldIgnoreBackgroundText(
                hasBubbleRegion = regionPresent,
                bgVariance = hint?.bgVariance,
                bgSaturation = hint?.bgSaturation,
                boxWidth = candidate.box.width,
                boxHeight = candidate.box.height,
                bgLum = hint?.bgLum,
                fgSaturation = hint?.fgSaturation,
                pageWidthPx = pageWidth,
                maxLineHeightPx = maxLineHeight,
            ).also { ignored ->
                if (ignored && !candidate.isIgnored) {
                    Log.d(
                        SFX_TAG,
                        "bg-dekor elendi: box=${candidate.box} region=$regionPresent " +
                            "bgLum=${hint?.bgLum} bgVar=${hint?.bgVariance} " +
                            "bgSat=${hint?.bgSaturation} fgSat=${hint?.fgSaturation} " +
                            "lineH=$maxLineHeight pageW=$pageWidth",
                    )
                }
            },
        )
    }

    /**
     * Kutu içinin düz açık baloncuk zemini olup olmadığını söyler:
     * baskın lum >= 165, varyans < 55, doygunluk < 0.25. Siyah kartvizit,
     * koyu menü ve renkli neon bu kapıdan geçemez (Tur 1 şartı 2).
     */
    private suspend fun hasFlatLightInterior(
        box: com.example.panelceviri.domain.analysis.BubbleBox,
        pagePath: String,
    ): Boolean {
        val crop = sliceProcessor.crop(pagePath, box) ?: return false
        return try {
            val pixels = IntArray(crop.width * crop.height)
            crop.getPixels(pixels, 0, crop.width, 0, 0, crop.width, crop.height)
            val stats = MlKitBlockDetector.dominantInside(
                pixels,
                crop.width,
                crop.height,
                com.example.panelceviri.domain.analysis.BubbleBox.of(0, 0, crop.width, crop.height),
            ) ?: return false
            stats.lum >= 165f && stats.variance < 55f && stats.saturation < 0.25f
        } finally {
            recycleOwned(crop)
        }
    }

    /**
     * Geniş pencerede kapalı baloncuk zemini doğrular (SFX öncesi görüntü kanıtı).
     * Orijinal sayfa yalnız okunur; geçici bitmap `finally` ile bırakılır.
     */
    private suspend fun verifyBubbleEnclosure(
        box: com.example.panelceviri.domain.analysis.BubbleBox,
        pagePath: String,
        pageWidth: Int,
        pageHeight: Int,
    ): Boolean {
        val window = SfxEnclosureWindow.around(box, pageWidth, pageHeight)
        if (window.width < 8 || window.height < 8) return false
        val crop = sliceProcessor.crop(pagePath, window) ?: return false
        return try {
            val scaleX = if (window.width > 0) crop.width.toFloat() / window.width else 1f
            val scaleY = if (window.height > 0) crop.height.toFloat() / window.height else 1f
            val localBox = com.example.panelceviri.domain.analysis.BubbleBox.of(
                ((box.left - window.left) * scaleX).toInt(),
                ((box.top - window.top) * scaleY).toInt(),
                ((box.right - window.left) * scaleX).toInt(),
                ((box.bottom - window.top) * scaleY).toInt(),
            ).clampTo(crop.width, crop.height)
            regionExpander.expand(
                bitmap = crop,
                box = localBox,
                contextFraction = BubbleRegionExpander.USE_FULL_BITMAP,
            ) != null
        } finally {
            recycleOwned(crop)
        }
    }

    /** Beyaz padding + ikili eşik + invert varyantlarıyla ikinci geçiş OCR. */
    private suspend fun secondPass(
        source: Bitmap,
        sourceLang: SourceLang,
        first: OcrResult,
        engine: OcrEngine = ocrEngine,
    ): OcrResult {
        val candidates = mutableListOf(first)
        val pad = (minOf(source.width, source.height) * 0.18f).toInt().coerceAtLeast(8)
        val padded = OcrVariants.paddedWhite(source, pad)
        val variants = mutableListOf<Bitmap>()
        try {
            variants += padded
            variants += OcrVariants.binaryThreshold(padded)
            variants += OcrVariants.inverted(variants[1])
            // #53: koyu kırpımda max(R,G,B) invert varyantı (koyu renkli harfler).
            if (OcrVariants.meanLuminance(source) < 140f) {
                variants += OcrVariants.invertedMaxChannel(padded)
            }
            for (variant in variants) {
                candidates += engine.recognize(variant, sourceLang)
            }
        } finally {
            variants.forEach { recycleOwned(it) }
        }
        return OcrSecondPassSelector.chooseBest(candidates) ?: first
    }

    // ----------------------------------------------------------- dilim birleştirme

    /**
     * Aynı sayfanın 1500/500 dilimleri arasında kesilen kutular tek kutu olur:
     * bindirme bölgesindeki yinelenen kutular IoU/IoA ile, dikiş penceresindeki
     * (±400 px) tamamlayıcı yarımlar yatay örtüşmeyle birleştirilir.
     */
    private fun mergeSliceDuplicates(
        bubbles: List<DetectedBubble>,
        pageHeight: Int,
    ): List<DetectedBubble> {
        val seams = PageSlicePlanner.internalSeams(pageHeight)
        val result = mutableListOf<DetectedBubble>()
        val sorted = bubbles.sortedWith(
            compareByDescending<DetectedBubble> { DetectionPolicy.priorityRank(it) }
                .thenByDescending { it.score }
                .thenByDescending { it.box.area },
        )
        for (candidate in sorted) {
            val mergeIndex = result.indexOfFirst { existing ->
                existing.box.iouWith(candidate.box) >= 0.5f ||
                    existing.box.intersectionOverSmallerArea(candidate.box) >= 0.70f ||
                    isCrossSeamPair(existing, candidate, seams)
            }
            if (mergeIndex < 0) {
                result += candidate
                continue
            }
            val existing = result[mergeIndex]
            val union = existing.box.unionWith(candidate.box)
            val winner = if (DetectionPolicy.priorityRank(candidate) > DetectionPolicy.priorityRank(existing)) {
                candidate
            } else {
                existing
            }
            result[mergeIndex] = winner.copy(
                box = union,
                score = maxOf(existing.score, candidate.score),
                ocrText = existing.ocrText ?: candidate.ocrText,
                ocrRawText = existing.ocrRawText ?: candidate.ocrRawText,
                touchesTop = union.top <= EDGE_TOLERANCE_PX,
                touchesBottom = union.bottom >= pageHeight - EDGE_TOLERANCE_PX,
                touchesInternalEdge = existing.touchesInternalEdge || candidate.touchesInternalEdge,
                hasBubbleRegion = existing.hasBubbleRegion || candidate.hasBubbleRegion,
            )
        }
        return result
    }

    private fun isCrossSeamPair(
        a: DetectedBubble,
        b: DetectedBubble,
        seams: List<Int>,
    ): Boolean {
        if (!(a.touchesInternalEdge || b.touchesInternalEdge)) return false
        val minWidth = minOf(a.box.width, b.box.width).coerceAtLeast(1)
        if (a.box.horizontalOverlapWith(b.box).toFloat() / minWidth.toFloat() < 0.35f) return false
        return seams.any { seam ->
            PageSlicePlanner.intersectsSeamWindow(a.box.top, a.box.bottom, seam) &&
                PageSlicePlanner.intersectsSeamWindow(b.box.top, b.box.bottom, seam)
        }
    }

    private fun RawDetection.toPageBox(
        sliceOriginY: Int,
        sampleSize: Int,
        pageWidth: Int,
        pageHeight: Int,
    ): com.example.panelceviri.domain.analysis.BubbleBox {
        val pageBox = com.example.panelceviri.domain.analysis.BubbleBox.of(
            box.left * sampleSize,
            sliceOriginY + box.top * sampleSize,
            box.right * sampleSize,
            sliceOriginY + box.bottom * sampleSize,
        )
        return pageBox.clampTo(pageWidth, pageHeight)
    }

    private fun RawDetection.toBubble(
        pageBox: com.example.panelceviri.domain.analysis.BubbleBox,
        slice: com.example.panelceviri.ml.detection.LoadedPageSlice,
        pageWidth: Int,
        pageHeight: Int,
        chapterId: Long?,
        pagePath: String,
        pageIndex: Int,
    ): DetectedBubble {
        val raw = this
        val touchesSliceTop = raw.box.top <= EDGE_TOLERANCE_PX
        val touchesSliceBottom = raw.box.bottom >= slice.bitmap.height - EDGE_TOLERANCE_PX
        return DetectedBubble(
            id = "",
            chapterId = chapterId,
            pagePath = pagePath,
            pageIndex = pageIndex,
            box = pageBox,
            type = raw.type,
            detectionSource = raw.detectionSource,
            score = raw.score,
            ocrText = raw.textHint?.let { OcrTextCleaner.clean(it) },
            ocrRawText = raw.textHint,
            touchesTop = pageBox.top <= EDGE_TOLERANCE_PX,
            touchesBottom = pageBox.bottom >= pageHeight - EDGE_TOLERANCE_PX,
            touchesInternalEdge = (slice.plan.touchesInternalTop && touchesSliceTop) ||
                (slice.plan.touchesInternalBottom && touchesSliceBottom),
            hasBubbleRegion = raw.bubbleRegionPresent,
            maxLineAngleDeg = raw.maxLineAngleDeg,
            maxLineHeightPx = raw.maxLineHeightPx,
        )
    }

    // ------------------------------------------------------------------- stitch

    /**
     * Sayfalar arası sınır birleştirme: ardışık iki sayfanın birleşik şeridinde
     * seam-first crossing keşfiyle eşleşen kutular `stitched_bubbles` olur ve
     * yarımlar pasife alınır. Yeniden taramada manuel/onaylı dikişler korunur,
     * diğerleri mükerrerlik temizliğiyle yenilenir.
     */
    suspend fun stitchChapter(chapterId: Long, pageHeights: Map<Int, Int>) {
        val bubbles = bubbleDao.getByChapter(chapterId).map { it.toDomain() }
        val existingStitches = stitchDao.getByChapter(chapterId)
            .map { entity -> entity to decodeStitchParts(entity) }

        // cleanupDuplicateStitches(!isManual): manuel dikişler korunur.
        for ((entity, _) in existingStitches) {
            if (!entity.isManual && !entity.isApproved) {
                stitchDao.delete(entity.groupId)
            }
        }
        val preservedPartIds = existingStitches
            .filter { (entity, _) -> entity.isManual || entity.isApproved }
            .flatMap { (_, parts) -> parts.map { it.bubbleId } }
            .toSet()

        val candidates = BoundaryStitchScorer.findPairs(bubbles, pageHeights)
            .filter { candidate ->
                candidate.lower.id !in preservedPartIds && candidate.upper.id !in preservedPartIds
            }

        val stitchSourceLang = runCatching { resolveSourceLang() }.getOrDefault(SourceLang.AUTO)
        val passiveIds = mutableSetOf<String>()
        for (candidate in candidates) {
            val parts = listOf(candidate.lower, candidate.upper)
            passiveIds += BoundaryStitchScorer.passiveBubbleIds(parts, bubbles)
            val groupId = stitchGroupId(candidate.lower.id, candidate.upper.id)
            val lowerHeight = pageHeights[candidate.lower.pageIndex] ?: 0
            val upperHeight = pageHeights[candidate.upper.pageIndex] ?: 0
            val (lowerBox, upperBox) = BoundaryStitchScorer.extendedPartBoxes(
                candidate.lower, candidate.upper, lowerHeight, upperHeight,
            )
            val partBoxes = listOf(lowerBox, upperBox)
            val existingCombined = listOfNotNull(candidate.lower.ocrRawText, candidate.upper.ocrRawText)
                .joinToString("\n")
            // Kesik satır iki yarı OCR'da bozuluyor; birleşik şerit OCR'ı dene,
            // boş/hata olursa mevcut birleştirmeye düş.
            val stripText = recognizeStitchStrip(
                lowerPath = candidate.lower.pagePath,
                lowerBox = lowerBox,
                upperPath = candidate.upper.pagePath,
                upperBox = upperBox,
                sourceLang = stitchSourceLang,
            )
            val rawCombined = stripText?.takeIf { it.isNotBlank() } ?: existingCombined
            val entity = StitchedBubbleEntity(
                groupId = groupId,
                chapterId = chapterId,
                partsJson = json.encodeToString(
                    parts.mapIndexed { index, part ->
                        val box = partBoxes[index]
                        StitchPartDto(
                            bubbleId = part.id,
                            pageIndex = part.pageIndex,
                            pagePath = part.pagePath,
                            left = box.left,
                            top = box.top,
                            right = box.right,
                            bottom = box.bottom,
                        )
                    },
                ),
                combinedOcrText = OcrTextCleaner.clean(rawCombined).ifBlank { null },
                ocrRawText = rawCombined.ifBlank { null },
                isApproved = false,
                isManual = false,
            )
            stitchDao.upsert(entity)
        }
        if (passiveIds.isNotEmpty()) {
            val byId = bubbles.associateBy { it.id }
            for (id in passiveIds) {
                val bubble = byId[id] ?: continue
                if (!bubble.isIgnored && !bubble.isManual) {
                    bubbleDao.update(DetectedBubbleEntity.fromDomain(bubble.copy(isIgnored = true)))
                }
            }
        }
    }

    private fun stitchGroupId(lowerId: String, upperId: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$lowerId:$upperId".toByteArray(Charsets.UTF_8))
        return "stitch-" + digest.joinToString("") { "%02x".format(it) }.substring(0, 20)
    }

    /**
     * İki sayfanın dikiş parçalarını (kenara uzatılmış kutularla) dikey tek
     * şeritte birleştirip OCR çalıştırır. Sayfa sınırında kesik satır böylece
     * bütün okunur. Boş/hata durumunda null döner; çağıran mevcut birleşik
     * metne düşer. Geçici bitmap'ler her durumda recycle edilir.
     */
    private suspend fun recognizeStitchStrip(
        lowerPath: String,
        lowerBox: com.example.panelceviri.domain.analysis.BubbleBox,
        upperPath: String,
        upperBox: com.example.panelceviri.domain.analysis.BubbleBox,
        sourceLang: SourceLang,
    ): String? = withContext(Dispatchers.Default) {
        var lowerCrop: Bitmap? = null
        var upperCrop: Bitmap? = null
        var strip: Bitmap? = null
        try {
            if (lowerBox.width <= 0 || lowerBox.height <= 0 ||
                upperBox.width <= 0 || upperBox.height <= 0) {
                return@withContext null
            }
            lowerCrop = sliceProcessor.crop(lowerPath, lowerBox)
            upperCrop = sliceProcessor.crop(upperPath, upperBox)
            val lowerBitmap = lowerCrop ?: return@withContext null
            val upperBitmap = upperCrop ?: return@withContext null

            val stripLeft = minOf(lowerBox.left, upperBox.left)
            val stripRight = maxOf(lowerBox.right, upperBox.right)
            val stripWidth = (stripRight - stripLeft).coerceAtLeast(1)
            val stripHeight = (lowerBox.height + upperBox.height).coerceAtLeast(1)
            val created = Bitmap.createBitmap(stripWidth, stripHeight, Bitmap.Config.ARGB_8888)
            strip = created
            val canvas = Canvas(created)
            canvas.drawColor(Color.WHITE)
            val paint = Paint(Paint.FILTER_BITMAP_FLAG)
            val lowerDstLeft = lowerBox.left - stripLeft
            canvas.drawBitmap(
                lowerBitmap,
                null,
                Rect(lowerDstLeft, 0, lowerDstLeft + lowerBox.width, lowerBox.height),
                paint,
            )
            val upperDstLeft = upperBox.left - stripLeft
            canvas.drawBitmap(
                upperBitmap,
                null,
                Rect(
                    upperDstLeft,
                    lowerBox.height,
                    upperDstLeft + upperBox.width,
                    lowerBox.height + upperBox.height,
                ),
                paint,
            )
            ocrEngine.recognize(created, sourceLang).text.takeIf { it.isNotBlank() }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Throwable) {
            null
        } finally {
            strip?.let { runCatching { it.recycle() } }
            upperCrop?.let { runCatching { it.recycle() } }
            lowerCrop?.let { runCatching { it.recycle() } }
        }
    }

    // -------------------------------------------------------------------- yardımcı

    private suspend fun resolveSourceLang(): SourceLang {
        val raw = translationSettingsStore.settings.first().sourceLanguage
        return when (raw.trim().lowercase()) {
            "ko", "kor", "korean", "한국어" -> SourceLang.KOREAN
            "ja", "jpn", "japanese", "日本語" -> SourceLang.JAPANESE
            "zh", "chi", "chinese", "中文" -> SourceLang.CHINESE
            "en", "latin", "eng" -> SourceLang.LATIN
            else -> SourceLang.AUTO
        }
    }

    private suspend fun resolveDimensions(
        pagePath: String,
        width: Int,
        height: Int,
    ): Pair<Int, Int> {
        if (width > 0 && height > 0) return width to height
        val bounds = withContext(Dispatchers.IO) {
            val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(pagePath, options)
            options.outWidth to options.outHeight
        }
        return bounds.first.coerceAtLeast(1) to bounds.second.coerceAtLeast(1)
    }

    companion object {
        private const val TAG = "ChapterAnalysis"
        private const val SFX_TAG = "Sfx"

        const val STAGE_ANALYZING = "Analiz ediliyor"
        const val STAGE_DONE = "Analiz tamamlandı"
        const val STAGE_ERROR = "Hata"

        const val PAGE_OCR_BUDGET_MS = 45_000L
        const val EDGE_TOLERANCE_PX = 2
        const val MANUAL_OVERLAP_IOA = 0.70f

        /**
         * Tek baloncuk OCR'ını korur: [CancellationException] hariç hatada
         * loglayıp null döner; çağıran kutuyu atlayıp taramaya devam eder.
         */
        internal suspend fun <T> runCandidateSafely(description: String, block: suspend () -> T): T? =
            try {
                block()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (throwable: Throwable) {
                Log.w(TAG, "Baloncuk OCR'ı atlandı ($description)", throwable)
                null
            }

        /**
         * İstisnayı tanı satırına çevirir: sınıf + mesaj + ilk çerçeve ve ilk
         * uygulama çerçevesi (com.example.panelceviri). Mesaj boşsa çerçeveler
         * gösterilir; asla "bilinmeyen hata" yazılmaz ve metin içeriği sızmaz.
         */
        internal fun describeThrowable(throwable: Throwable): String {
            val message = throwable.message?.trim().orEmpty()
            val frames = throwable.stackTrace
            val first = frames.firstOrNull()
            val appFrame = frames.firstOrNull { it.className.startsWith("com.example.panelceviri") }
            val location = listOfNotNull(
                first?.let { "${it.fileName}:${it.lineNumber}" },
                appFrame?.let { "${it.fileName}:${it.lineNumber}" },
            ).distinct().joinToString(" <- ")
                .ifEmpty { "?" }
            val base = throwable.javaClass.simpleName
            return if (message.isNotEmpty()) {
                "$base: $message @$location"
            } else {
                "$base @$location"
            }
        }

        /**
     * Bitmap sahipliği kuralı (Tur 1 kalan-5): fonksiyonlar parametre olarak
     * aldıkları (sahip olmadıkları) bitmap'i ASLA recycle etmez. Bu yardımcı
     * yalnız sahip olunan geçici bitmap'leri güvenli bırakır: zaten recycle
     * edilmişse (isRecycled) tekrar çağrılmaz, null güvenlidir.
     */
    internal fun recycleOwned(bitmap: Bitmap?) {
        if (bitmap == null || bitmap.isRecycled) return
        runCatching { bitmap.recycle() }
    }

    /**
     * Recycle edilmiş bitmap için güvenli kopya üretir. Kaynak zaten
     * recycle edilmişse içerik kurtarılamaz; boş beyaz bitmap döner
     * (OCR boş sonuç verir, aday zinciri kırılmaz).
     */
    internal fun copyBitmapSafe(source: Bitmap): Bitmap {
        if (source.isRecycled) {
            return Bitmap.createBitmap(
                source.width.coerceAtLeast(32),
                source.height.coerceAtLeast(32),
                Bitmap.Config.ARGB_8888,
            )
        }
        return Bitmap.createBitmap(source)
    }

    /** Zincir özeti biçimlendirici (saf; birim test edilebilir). */
        internal fun formatChainDiagnosticSuffix(
            primaryCandidates: Int,
            afterNms: Int,
            manuelSonrasi: Int,
            ocrSonrasi: Int,
            diagnostics: CandidateDiagnostics,
        ): String {
            val firstError = diagnostics.firstError
            val errorPart = if (firstError != null) " ilkHata=$firstError" else ""
            val ornekPart = diagnostics.ornek?.let { " ornek=$it" } ?: ""
            return " adayZinciri[birincil=$primaryCandidates nmsSonrasi=$afterNms " +
                "manuelSonrasi=$manuelSonrasi ocrSonrasi=$ocrSonrasi " +
                "hataAtlanan=${diagnostics.hataAtlanan} ocrBos=${diagnostics.ocrBos} " +
                "tinyElenen=${diagnostics.tinyElenen} textFreeElenen=${diagnostics.textFreeElenen} " +
                "rescueElenen=${diagnostics.rescueElenen} mod1FreeElenen=${diagnostics.mod1FreeElenen}" +
                errorPart + ornekPart + "]"
        }
    }
}
