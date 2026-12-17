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
    private val ocrEngine: MlKitOcrEngine,
    private val sliceProcessor: PageSliceProcessor,
    private val regionExpander: BubbleRegionExpander,
    private val detectionSettings: DetectionSettingsStore,
    private val translationSettingsStore: TranslationSettingsStore,
    private val database: PanelCeviriDatabase,
    private val renderPatchDao: RenderPatchDao,
    private val renderPatchCache: RenderPatchCacheManager,
    private val translationCacheStore: com.example.panelceviri.data.translation.TranslationCacheStore,
) : ChapterAnalysisEngine {

    private val json = Json { ignoreUnknownKeys = true }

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
            val resolvedHeights = mutableMapOf<Int, Int>()
            for (page in pages) {
                currentCoroutineContext().ensureActive()
                val (_, resolvedH) = resolveDimensions(page.originalPath, page.width, page.height)
                resolvedHeights[page.index] = resolvedH
                analyzePageInternal(
                    chapterId = chapterId,
                    pagePath = page.originalPath,
                    pageIndex = page.index,
                    pageWidthInput = page.width,
                    pageHeightInput = resolvedH,
                )
                completedPages += 1
                val percent = (completedPages * 100 / pages.size).coerceIn(0, 100)
                onProgress(
                    AnalysisProgress(chapterId, STAGE_ANALYZING, percent, completedPages, pages.size),
                )
            }
            stitchChapter(chapterId, resolvedHeights)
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
    ): PageAnalysisResult {
        val result = analyzePageInternal(chapterId, pagePath, pageIndex, pageWidth, pageHeight)
        if (chapterId != null) {
            val resolvedHeights = pageDao.getByChapter(chapterId).associate { page ->
                val (_, height) = resolveDimensions(page.originalPath, page.width, page.height)
                page.index to height
            }
            stitchChapter(chapterId, resolvedHeights)
        }
        return result
    }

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

        val forceFallback = detectionSettings.useFallbackDetectorNow()
        val onnxAvailable = onnxDetector.isModelAvailable()
        val useOnnx = !forceFallback && onnxAvailable
        val fallbackActive = !useOnnx
        if (useOnnx) runCatching { onnxDetector.resetDiagnostics() }
        val detectorName = if (useOnnx) OnnxBubbleDetector.DETECTOR_NAME else "ML Kit (yedek)"

        val fallbackDetector = if (fallbackActive) {
            MlKitBlockDetector(sourceLang, DetectionSource.FALLBACK)
        } else {
            null
        }
        val rescueDetector = if (DetectionPolicy.shouldRunMlKitRescue(fallbackActive)) {
            MlKitBlockDetector(
                sourceLang,
                DetectionSource.MLKIT_RESCUE,
                MlKitBlockDetector.RESCUE_SCORE,
            )
        } else {
            null
        }
        val primaryDetector: BubbleDetector = if (useOnnx) onnxDetector else fallbackDetector!!

        val collected = mutableListOf<Pair<DetectedBubble, RawDetection>>()
        // ONNX kutusu içindeki ML Kit blokları: sıkı bölge + OCR yedeği için saklanır.
        val rescueHints = mutableListOf<Pair<com.example.panelceviri.domain.analysis.BubbleBox, RawDetection>>()
        try {
            val slices = sliceProcessor.loadSlices(pagePath, pageWidth, pageHeight)
            try {
                for (slice in slices) {
                    currentCoroutineContext().ensureActive()
                    val primaryRaws = primaryDetector.detect(slice.bitmap)
                        .filter { raw ->
                            // Kenarda kesik kutu düşük skorla da kabul edilir; metinsizse
                            // OCR aşamasında ayrıca elenir (kenar çöpü birikmez).
                            !useOnnx || raw.score >= DetectionPolicy.PRIMARY_CONFIDENCE ||
                                (raw.score >= DetectionPolicy.RESCUE_CONFIDENCE &&
                                    touchesBitmapEdge(raw.box, slice.bitmap.width, slice.bitmap.height))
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
                            if (!DetectionPolicy.isRescueTextPlausible(raw.textHint, sourceLang)) {
                                continue
                            }
                            // ONNX kutusuyla kapsansa bile ipucu saklanır: sıkı metin
                            // bölgesi ve OCR boşsa yedek metin buradan gelir.
                            rescueHints += rescuePageBox to raw
                            val existingBoxes = collected.map { it.first.box } + slicePrimaryPageBoxes
                            if (DetectionPolicy.isRescueRedundantWithExisting(rescuePageBox, existingBoxes)) {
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

        // ONNX sınıf tercihi: sınıf-0 (bubble) dış kutusu, içindeki sınıf-1
        // (text_bubble) sıkı metin kutularını yutmasın; dilimler arası da geçerli.
        // Sınıf-1 kutuları ONNX_TEXT olarak işaretlenir (Room şeması değişmez).
        val preferred = DetectionPostProcessor.preferTextBubbleRegions(
            collected.map { (bubble, raw) -> bubble to raw },
        ) { raw -> raw.onnxClassIndex }

        // Aynı sayfa içi dilim dikişi: üst üste binen dilimlerdeki aynı kutu
        // tek DetectedBubble olur; touchesTop/Bottom yalnız gerçek sayfa kenarı.
        val merged = mergeSliceDuplicates(preferred.map { it.first }, pageHeight)
        val withoutLeaks = BubbleLeakGuard.filterEdgeBandLeaks(merged, pageHeight)
        val postProcessed = DetectionPostProcessor.postProcess(withoutLeaks, pageWidth, pageHeight)

        val withoutManualOverlaps = postProcessed.filter { candidate ->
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

        val hintByBox = preferred.associate { (bubble, raw) -> bubble.box to raw }

        // Sıkı metin bölgesi: ONNX kutusu içindeki ML Kit blokları birleşimi
        // kutuyu daraltır; iki ayrı grup varsa çok lobludur — her lob ayrı
        // baloncuk olur, tek çeviri aynı sayfa dikiş grubuyla parçalara bölünür.
        fun hintsInside(box: com.example.panelceviri.domain.analysis.BubbleBox) =
            rescueHints.filter { (hintBox, _) ->
                hintBox.coverageBy(box) >= 0.65f
            }

        fun tightBox(
            union: com.example.panelceviri.domain.analysis.BubbleBox,
            parent: com.example.panelceviri.domain.analysis.BubbleBox,
        ): com.example.panelceviri.domain.analysis.BubbleBox {
            val padX = maxOf(8, union.width / 12)
            val padY = maxOf(8, union.height / 12)
            return com.example.panelceviri.domain.analysis.BubbleBox(
                left = (union.left - padX).coerceAtLeast(parent.left),
                top = (union.top - padY).coerceAtLeast(parent.top),
                right = (union.right + padX).coerceAtMost(parent.right),
                bottom = (union.bottom + padY).coerceAtMost(parent.bottom),
            )
        }

        val expanded = mutableListOf<DetectedBubble>()
        val hintsByExpandedBox = mutableMapOf<
            com.example.panelceviri.domain.analysis.BubbleBox,
            List<Pair<com.example.panelceviri.domain.analysis.BubbleBox, RawDetection>>,
        >()
        val lobeParents = mutableListOf<Pair<DetectedBubble, List<DetectedBubble>>>()
        for (candidate in withoutManualOverlaps) {
            if (candidate.detectionSource == DetectionSource.ONNX_TEXT) {
                expanded += candidate
                val hints = hintsInside(candidate.box)
                if (hints.isNotEmpty()) {
                    hintsByExpandedBox[candidate.box] = hints
                }
                continue
            }
            if (candidate.detectionSource != DetectionSource.ONNX) {
                expanded += candidate
                continue
            }
            val hints = hintsInside(candidate.box)
            if (hints.isEmpty()) {
                expanded += candidate
                continue
            }
            val unions = DetectionPolicy.groupHintBoxes(hints.map { it.first })
            val byUnion = unions.map { union ->
                union to hints.filter { it.first.coverageBy(union) >= 0.9f }
            }
            if (byUnion.size >= 2) {
                val subs = byUnion.map { (union, _) -> candidate.copy(box = tightBox(union, candidate.box)) }
                subs.forEachIndexed { index, sub -> hintsByExpandedBox[sub.box] = byUnion[index].second }
                expanded += subs
                lobeParents += candidate to subs
            } else {
                val union = unions.first()
                // shortcut: ipucu birleşimi kutunun <%25'i ise ML Kit metni kaçırmış olabilir; daraltma.
                val tight = if (union.area * 4 >= candidate.box.area) {
                    tightBox(union, candidate.box)
                } else {
                    candidate.box
                }
                expanded += candidate.copy(box = tight)
                hintsByExpandedBox[tight] = byUnion[0].second
            }
        }

        val ocrResults = mutableListOf<DetectedBubble>()
        // OCR bütçesi OCR döngüsünde başlar; dilimleme/ONNX süresi bütçeyi yemesin.
        val deadline = System.currentTimeMillis() + PAGE_OCR_BUDGET_MS
        for (candidate in expanded) {
            currentCoroutineContext().ensureActive()
            val hint = hintByBox[candidate.box] ?: hintByBox.entries
                .firstOrNull { (box, _) -> box.iouWith(candidate.box) >= 0.5f }?.value
            // Tek kutudaki beklenmedik OCR hatası bölümü durdurmaz; kutu atlanır.
            val finished = runCandidateSafely("sayfa $pageIndex, kutu ${candidate.box}") {
                recognizeCandidate(
                    candidate = candidate,
                    hint = hint,
                    pagePath = pagePath,
                    pageWidth = pageWidth,
                    pageHeight = pageHeight,
                    sourceLang = sourceLang,
                    allBoxes = expanded.map { it.box },
                    withinBudget = System.currentTimeMillis() < deadline,
                    insideHints = hintsByExpandedBox[candidate.box].orEmpty(),
                )
            }
            if (finished == null) continue // kurtarma metni yetersiz/OCR hatası: kutu atılır
            ocrResults += finished
        }

        // Çok loblu gruplar: tek çeviri, parça başına yerleşim (mevcut dikiş hattı).
        for ((parent, subs) in lobeParents) {
            val finished = subs.mapNotNull { sub -> ocrResults.firstOrNull { it.box == sub.box } }
                // Yok sayılan lob (tabela/kartvizit baskısı) gruba girmez; tek
                // kalan gerçek lob tekil baloncuk olarak çevrilir/yerleştirilir.
                // İletişim baskısı içeren lob da konuşma lobu değildir.
                .filter { !it.isIgnored }
                .filter { !OcrTextCleaner.containsContactPrint(it.ocrRawText ?: it.ocrText) }
            val groupId = lobeGroupId(BubbleId.stableId(pagePath, parent.box))
            if (finished.size < 2) {
                // Eski taramadan kalan grup kalıntısı parçaları tutsak etmesin.
                stitchDao.delete(groupId)
                continue
            }
            val combinedText = finished.mapNotNull { it.ocrText }.joinToString("\n")
            if (combinedText.isBlank()) continue
            val rawCombined = finished.mapNotNull { it.ocrRawText }.joinToString("\n")
            stitchDao.upsert(
                StitchedBubbleEntity(
                    groupId = groupId,
                    chapterId = chapterId,
                    partsJson = json.encodeToString(
                        finished.map { part ->
                            StitchPartDto(
                                bubbleId = part.id,
                                pageIndex = part.pageIndex,
                                pagePath = part.pagePath,
                                left = part.box.left,
                                top = part.box.top,
                                right = part.box.right,
                                bottom = part.box.bottom,
                            )
                        },
                    ),
                    combinedOcrText = OcrTextCleaner.clean(combinedText).ifBlank { null },
                    ocrRawText = rawCombined.ifBlank { combinedText },
                    isApproved = false,
                    isManual = false,
                ),
            )
        }

        val combined = DetectionPostProcessor.assignReadingOrder(ocrResults + manualPreserved)
        val entities = combined.map { DetectedBubbleEntity.fromDomain(it) }
        bubbleDao.deleteAutoByPage(pagePath)
        if (entities.isNotEmpty()) bubbleDao.insertAll(entities)

        PageAnalysisResult(
            chapterId = chapterId,
            pagePath = pagePath,
            pageIndex = pageIndex,
            detectorName = detectorName,
            durationMs = System.currentTimeMillis() - startedAt,
            bubbles = combined.sortedBy { it.readingOrder },
            diagnosticSummary = if (useOnnx) onnxDetector.diagnosticSummary() else "",
        )
    }

    /** Tek adayın OCR'ı (gerekirse 2. geçiş) + SFX sınıflandırması. Kurtarma elenirse null. */
    private suspend fun recognizeCandidate(
        candidate: DetectedBubble,
        hint: RawDetection?,
        pagePath: String,
        pageWidth: Int,
        pageHeight: Int,
        sourceLang: SourceLang,
        allBoxes: List<com.example.panelceviri.domain.analysis.BubbleBox>,
        withinBudget: Boolean,
        insideHints: List<Pair<com.example.panelceviri.domain.analysis.BubbleBox, RawDetection>> = emptyList(),
    ): DetectedBubble? {
        var rawText: String
        val confidence: Float?
        var maxAngle = hint?.maxLineAngleDeg ?: 0f
        var maxLineHeight = hint?.maxLineHeightPx ?: 0
        // Baloncuk içindeki ML Kit bloğu, doğrulanmış bölge kanıtıdır (arka plan filtresi eler).
        var regionPresent = candidate.hasBubbleRegion || hint?.bubbleRegionPresent == true ||
            insideHints.isNotEmpty()
        val regionPoints: List<Pair<Int, Int>>?

        // FALLBACK ipucu şüpheliyse (örn. "BE 60 SURE", "I5") hızlı yolu atla:
        // kırpma OCR'ı + 2. geçiş varyantları rakam gürültüsüne karşı aday seçer.
        val hintSuspicious = candidate.detectionSource == DetectionSource.FALLBACK &&
            hint?.textHint?.let { OcrTextCleaner.hasSuspiciousDigitNoise(it) } == true
        // Kırpımdan arka plan istatistiği (ipucu yoksa hayalet filtre için).
        var cropBgLum: Float? = null
        var cropInsideLum: Float? = null
        var cropInsideVariance: Float? = null
        var cropBgVariance: Float? = null
        var cropBgSaturation: Float? = null
        var cropFgSaturation: Float? = null
        if (hint?.textHint != null && !hintSuspicious &&
            candidate.detectionSource != DetectionSource.ONNX &&
            candidate.detectionSource != DetectionSource.ONNX_TEXT
        ) {
            rawText = hint.textHint
            confidence = null
            regionPoints = null
        } else {
            val ocrPadding = if (candidate.detectionSource == DetectionSource.ONNX_TEXT ||
                candidate.detectionSource == DetectionSource.ONNX
            ) {
                0.02f
            } else {
                BubbleLeakGuard.PADDING_FRACTION
            }
            val padded = BubbleLeakGuard.clampPaddingAgainstNeighbors(
                candidate.box, allBoxes, pageWidth, pageHeight, paddingFraction = ocrPadding,
            )
            val crop = sliceProcessor.crop(pagePath, padded) ?: Bitmap.createBitmap(
                padded.width.coerceAtLeast(32),
                padded.height.coerceAtLeast(32),
                Bitmap.Config.ARGB_8888,
            )
            var plainCopy: Bitmap? = null
            try {
                val scaleX = if (padded.width > 0) crop.width.toFloat() / padded.width else 1f
                val scaleY = if (padded.height > 0) crop.height.toFloat() / padded.height else 1f
                val localBox = com.example.panelceviri.domain.analysis.BubbleBox.of(
                    ((candidate.box.left - padded.left) * scaleX).toInt(),
                    ((candidate.box.top - padded.top) * scaleY).toInt(),
                    ((candidate.box.right - padded.left) * scaleX).toInt(),
                    ((candidate.box.bottom - padded.top) * scaleY).toInt(),
                ).clampTo(crop.width, crop.height)

                // Zemin istatistiği maskeleme ÖNCESİ kırpımdan: ipucu istatistiği
                // yoksa tabela/kartvizit gibi zemin yazıları da elenebilsin.
                // Kutu içi medyan parlaklık da alınır: kart gibi kutularda halka
                // (dış çevre) parlaklığı baskı zeminini (siyah kart) göstermez.
                runCatching {
                    val cropPixels = IntArray(crop.width * crop.height)
                    crop.getPixels(cropPixels, 0, crop.width, 0, 0, crop.width, crop.height)
                    val stats = MlKitBlockDetector.sampleRingBackground(
                        cropPixels, crop.width, crop.height, localBox,
                    )
                    val insideLums = mutableListOf<Float>()
                    for (y in localBox.top until localBox.bottom step 2) {
                        for (x in localBox.left until localBox.right step 2) {
                            insideLums += MlKitBlockDetector.luminanceOf(
                                cropPixels[y * crop.width + x],
                            )
                        }
                    }
                    val insideLum = insideLums.takeIf { it.isNotEmpty() }
                        ?.sorted()?.let { it[it.size / 2] }
                    if (insideLum != null) {
                        cropInsideLum = insideLum
                        // Düz açık zemin (baloncuk) ile dokulu çizim ayrımı için
                        // medyan çevresinde varyans.
                        cropInsideVariance = insideLums
                            .sumOf { value -> ((value - insideLum) * (value - insideLum)).toDouble() }
                            .div(insideLums.size.toDouble())
                            .toFloat()
                    }
                    if (stats != null) {
                        cropBgLum = stats.lum
                        cropBgVariance = stats.variance
                        cropBgSaturation = stats.saturation
                        cropFgSaturation = MlKitBlockDetector.sampleForegroundSaturation(
                            cropPixels, crop.width, crop.height, localBox,
                            insideLum ?: stats.lum,
                        )
                    }
                }

                // Örtüşen ayrı bir komşu kutu varsa ve kesişim alanı komşunun daha büyük
                // bir payını oluşturuyorsa (komşuya ait metin köşesi), bu kırpımda o
                // kesişimi beyazla maskele ki komşu kelime OCR'a sızmasın. Komşu
                // yalnızca padding halkasına taşıyorsa da padded ∩ neighbor maskelenir.
                runCatching {
                    val candArea = candidate.box.area.coerceAtLeast(1).toFloat()
                    var maskCanvas: Canvas? = null
                    val whitePaint = Paint().apply { color = Color.WHITE }
                    for (neighbor in allBoxes) {
                        if (neighbor == candidate.box) continue
                        if (candidate.box.iouWith(neighbor) >= 0.50f ||
                            candidate.box.intersectionOverSmallerArea(neighbor) >= 0.70f
                        ) continue
                        val expandedNeighbor = neighbor.copy(
                            left = neighbor.left - 2,
                            top = neighbor.top - 2,
                            right = neighbor.right + 2,
                            bottom = neighbor.bottom + 2,
                        )
                        val interL = maxOf(padded.left, expandedNeighbor.left)
                        val interT = maxOf(padded.top, expandedNeighbor.top)
                        val interR = minOf(padded.right, expandedNeighbor.right)
                        val interB = minOf(padded.bottom, expandedNeighbor.bottom)
                        if (interR <= interL || interB <= interT) continue
                        val originalOverlap = candidate.box.intersectionAreaWith(neighbor) > 0L
                        val interArea = (interR - interL).toFloat() * (interB - interT).toFloat()
                        val neighArea = neighbor.area.coerceAtLeast(1).toFloat()
                        if (!originalOverlap || interArea / neighArea > interArea / candArea) {
                            val cx0 = ((interL - padded.left) * scaleX).toInt().coerceIn(0, crop.width)
                            val cy0 = ((interT - padded.top) * scaleY).toInt().coerceIn(0, crop.height)
                            val cx1 = ((interR - padded.left) * scaleX).toInt().coerceIn(0, crop.width)
                            val cy1 = ((interB - padded.top) * scaleY).toInt().coerceIn(0, crop.height)
                            if (cx1 > cx0 && cy1 > cy0) {
                                val c = maskCanvas ?: Canvas(crop).also { maskCanvas = it }
                                c.drawRect(cx0.toFloat(), cy0.toFloat(), cx1.toFloat(), cy1.toFloat(), whitePaint)
                            }
                        }
                    }
                }

                // Kenar maskesi izole: hata OCR'ı engellemez. Maske yalnız hedef
                // dikdörtgeninin DIŞINDA boyanır; kenara değen harf silinmez.
                runCatching { BubbleLeakGuard.maskEdgeDarkContours(crop, protect = localBox) }
                    .onFailure { throwable ->
                        if (throwable is CancellationException) throw throwable
                        Log.w(TAG, "Kenar maskesi atlandı (kırpım OCR'ı engellenmez)", throwable)
                    }
                plainCopy = copyBitmapSafe(crop)

                var regionPagePoints: List<Pair<Int, Int>>? = null
                if (candidate.effectiveType == BubbleType.BUBBLE) {
                    val region = runCatching { regionExpander.expand(crop, localBox) }
                        .onFailure { throwable ->
                            if (throwable is CancellationException) throw throwable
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
                regionPoints = regionPagePoints

                val ocrBitmap = if (regionPagePoints != null) {
                    val localPoints = regionPagePoints.map { (x, y) ->
                        ((x - padded.left) * scaleX).toInt() to ((y - padded.top) * scaleY).toInt()
                    }
                    runCatching { BubbleContourMask.maskOutsideBubbleContourForOcr(crop, localPoints) }
                        .onFailure { throwable ->
                            if (throwable is CancellationException) throw throwable
                            Log.w(TAG, "Kontur maskesi atlandı (kırpım OCR engellenmez)", throwable)
                        }
                        .getOrDefault(crop)
                } else {
                    crop
                }
                try {
                    // Recycle edilmiş bitmap ML Kit'e gidemez; güvenli kopya alınır.
                    val safeOcrBitmap = if (ocrBitmap.isRecycled) copyBitmapSafe(ocrBitmap) else ocrBitmap
                    var result = ocrEngine.recognize(safeOcrBitmap, sourceLang)
                    if ((OcrSecondPassSelector.needsSecondPass(result) || hintSuspicious) && withinBudget) {
                        result = secondPass(safeOcrBitmap, sourceLang, result)
                    }
                    // Kontur maskesi metni yuttuysa maskesiz düz kırpımda tek hızlı
                    // yedek geçiş (bütçeye takılmaz). Düşük güvende çalışmaz: sızmış
                    // komşu metni temiz kontur sonucunu ezmesin.
                    if (result.isEffectivelyEmpty) {
                        plainCopy?.takeIf { !it.isRecycled }?.let { plain ->
                            var fallback = ocrEngine.recognize(plain, sourceLang)
                            if (fallback.isEffectivelyEmpty) {
                                val paddedPlain = OcrVariants.paddedWhite(plain, 24)
                                try {
                                    val paddedResult = ocrEngine.recognize(paddedPlain, sourceLang)
                                    fallback = OcrSecondPassSelector.chooseBest(listOf(fallback, paddedResult))
                                        ?: fallback
                                } finally {
                                    recycleOwned(paddedPlain)
                                }
                            }
                            if (fallback.isEffectivelyEmpty && withinBudget) {
                                fallback = secondPass(plain, sourceLang, fallback)
                            }
                            result = OcrSecondPassSelector.chooseBest(listOf(result, fallback)) ?: result
                        }
                    }
                    // Eğik yazı (kartvizit/tabela): -açı kadar döndürüp tekrar oku.
                    if (kotlin.math.abs(result.maxLineAngleDeg) >= 10f && withinBudget) {
                        val deskewSource = plainCopy?.takeIf { !it.isRecycled } ?: safeOcrBitmap
                        val deskewed = recognizeDeskewed(deskewSource, sourceLang, result.maxLineAngleDeg)
                        if (deskewed != null) {
                            result = OcrSecondPassSelector.chooseBest(listOf(result, deskewed)) ?: result
                        }
                    }
                    rawText = result.text
                    confidence = result.confidence
                    maxAngle = maxOf(maxAngle, result.maxLineAngleDeg)
                    maxLineHeight = maxOf(maxLineHeight, result.maxLineHeightPx)
                } finally {
                    if (ocrBitmap !== crop) recycleOwned(ocrBitmap)
                }
            } finally {
                recycleOwned(plainCopy)
                recycleOwned(crop)
            }
        }

        var cleaned = OcrTextCleaner.clean(rawText)
        // OCR hâlâ boşsa baloncuk içindeki ML Kit bloğu metni yedektir.
        // Önce örtüşen dilim ipuçları geometrik NMS ile tekilleştirilir (yarım dilim
        // bloğu tam bloğun yanına eklenip aynı satırları 2 kez üretmesin).
        if (cleaned.isBlank() && insideHints.isNotEmpty()) {
            val dedupedHints = mutableListOf<Pair<com.example.panelceviri.domain.analysis.BubbleBox, RawDetection>>()
            val byCoverage = insideHints.sortedWith(
                compareByDescending<Pair<com.example.panelceviri.domain.analysis.BubbleBox, RawDetection>> { it.first.area }
                    .thenByDescending { it.second.textHint?.length ?: 0 },
            )
            for (entry in byCoverage) {
                val overlaps = dedupedHints.any { kept ->
                    kept.first.iouWith(entry.first) >= 0.35f ||
                        kept.first.intersectionOverSmallerArea(entry.first) >= 0.55f
                }
                if (!overlaps) dedupedHints += entry
            }
            val hintText = dedupedHints
                .sortedWith(compareBy({ it.first.top }, { it.first.left }))
                .mapNotNull { it.second.textHint }
                .distinctBy { it.trim().lowercase() }
                .joinToString("\n")
            val hintCleaned = OcrTextCleaner.clean(hintText)
            if (DetectionPolicy.isRescueTextPlausible(hintCleaned, sourceLang)) {
                cleaned = hintCleaned
                rawText = hintText
                maxAngle = maxOf(maxAngle, dedupedHints.maxOfOrNull { it.second.maxLineAngleDeg } ?: 0f)
                maxLineHeight = maxOf(maxLineHeight, dedupedHints.maxOfOrNull { it.second.maxLineHeightPx } ?: 0)
            }
        }
        if (candidate.detectionSource == DetectionSource.MLKIT_RESCUE &&
            !DetectionPolicy.isRescueTextPlausible(cleaned, sourceLang)
        ) {
            return null
        }
        // Metinsiz (boş dilim kenarı şeritleri dahil) veya yalnızca noktalama/tepki
        // ("...", "...?", "!!") içeren otomatik kutular elenir; manuel kutular korunur.
        // Sayfa sınırındaki güçlü BUBBLE yarımı metinsiz de tutulur: stitchChapter
        // birleşim şeridinde bütün okur, hiçbir dikişe girmezse temizlenir.
        if (!candidate.isManual) {
            if (DetectionPolicy.isPunctuationOnly(cleaned)) return null
            if (cleaned.isBlank()) {
                val edgeHalfBubble = (candidate.touchesTop || candidate.touchesBottom) &&
                    candidate.effectiveType == BubbleType.BUBBLE &&
                    candidate.score >= DetectionPolicy.PRIMARY_CONFIDENCE
                if (!edgeHalfBubble) return null
            }
        }

        // SFX kararı öncesi görüntü kanıtı: bölge doğrulanamadıysa ve kutu metin/
        // geometri olarak SFX'e adaysa, 8% kırpımın dışına taşan daha geniş bir
        // pencerede kapalı baloncuk zemini ara. Ferah/dikenli baloncukların konturu
        // küçük kırpımda görünmediği için SFX tetikleri tek başına karar veriyordu.
        val sfxCandidate = !regionPresent &&
            SfxClassifier.wouldBeSfx(cleaned, maxAngle, maxLineHeight, pageWidth)
        val enclosedByBubble = if (sfxCandidate) {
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
            interiorLuminance = cropInsideLum,
            interiorVariance = cropInsideVariance,
        )
        val finalType = SfxClassifier.classify(candidate.effectiveType, evidence)
        val lowConfidence = confidence?.let { it < OcrResult.LOW_CONFIDENCE_THRESHOLD } ?: cleaned.isBlank()

        // Arka plan filtresi: ipucu varlığı tek başına "bölge kanıtı" değildir;
        // yalnız gerçek kontur doğrulaması (adayın kendi bölgesi veya genişletme
        // başarısı) muaf tutar. Tabela/kartvizit metni ipucuyla da elenir.
        // İstatistikler eşleşen ipucundan, yoksa iç ipuçlarının en doygunundan alınır.
        val contourVerified = candidate.hasBubbleRegion || regionPoints != null
        val statsHint = hint ?: insideHints
            .maxByOrNull { it.second.fgSaturation ?: 0f }?.second

        val contactPrint = !candidate.isManual && OcrTextCleaner.containsContactPrint(rawText)
        return candidate.copy(
            id = BubbleId.stableId(pagePath, candidate.box),
            type = when {
                finalType == BubbleType.SFX -> BubbleType.SFX
                contactPrint -> BubbleType.FREE_TEXT
                else -> candidate.type
            },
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
            // Hem ipucu hem kırpım istatistiği denenir; biri tabela diyorsa elenir.
            isIgnored = candidate.isIgnored || run {
                fun ignoredBy(
                    variance: Float?, saturation: Float?, lum: Float?, fgSat: Float?,
                ) = DetectionPolicy.shouldIgnoreBackgroundText(
                    hasBubbleRegion = contourVerified,
                    bgVariance = variance,
                    bgSaturation = saturation,
                    boxWidth = candidate.box.width,
                    boxHeight = candidate.box.height,
                    bgLum = lum,
                    fgSaturation = fgSat,
                    pageWidthPx = pageWidth,
                    maxLineHeightPx = maxLineHeight,
                )
                val byHint = statsHint?.let {
                    ignoredBy(it.bgVariance, it.bgSaturation, it.bgLum, it.fgSaturation)
                } ?: false
                val byCrop = if (cropBgVariance != null || cropFgSaturation != null) {
                    ignoredBy(
                        cropBgVariance, cropBgSaturation,
                        cropInsideLum ?: cropBgLum, cropFgSaturation,
                    )
                } else {
                    false
                }
                (byHint || byCrop).also { ignored ->
                    if (ignored && !candidate.isIgnored) {
                        Log.d(
                            SFX_TAG,
                            "bg-dekor elendi: box=${candidate.box} region=$contourVerified " +
                                "bgLum=${statsHint?.bgLum ?: cropBgLum} " +
                                "bgVar=${statsHint?.bgVariance ?: cropBgVariance} " +
                                "bgSat=${statsHint?.bgSaturation ?: cropBgSaturation} " +
                                "fgSat=${statsHint?.fgSaturation ?: cropFgSaturation} " +
                                "lineH=$maxLineHeight pageW=$pageWidth",
                        )
                    }
                }
            },
        )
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

    /** Eğik metni -açı kadar döndürüp OCR dener; geçici bitmap bırakılır. */
    private suspend fun recognizeDeskewed(
        source: Bitmap,
        sourceLang: SourceLang,
        angleDeg: Float,
    ): OcrResult? {
        val rotated = runCatching {
            val matrix = android.graphics.Matrix().apply { postRotate(-angleDeg) }
            Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        }.getOrNull() ?: return null
        return try {
            ocrEngine.recognize(rotated, sourceLang)
        } finally {
            if (rotated !== source) recycleOwned(rotated)
        }
    }

    /** Beyaz padding + ikili eşik + invert varyantlarıyla ikinci geçiş OCR. */
    private suspend fun secondPass(        source: Bitmap,
        sourceLang: SourceLang,
        first: OcrResult,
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
                candidates += ocrEngine.recognize(variant, sourceLang)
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
                // Dilim kenarında kesilmemiş tam kutular her zaman önceliklidir.
                .thenBy { it.touchesInternalEdge }
                .thenByDescending { it.score }
                .thenByDescending { it.box.area },
        )
        for (candidate in sorted) {
            var matchIndex = -1
            var matchedBySeam = false
            for (i in result.indices) {
                val existing = result[i]
                val sameType = existing.effectiveType == candidate.effectiveType
                val iou = existing.box.iouWith(candidate.box)
                val ioa = existing.box.intersectionOverSmallerArea(candidate.box)

                // 1) Aynı kutunun örtüşen dilimlerdeki tekrar tespiti.
                //    BUBBLE ile FREE_TEXT/SFX asla körü körüne birleştirilmez.
                if (sameType && iou >= 0.50f) {
                    matchIndex = i
                    matchedBySeam = false
                    break
                }
                if (ioa >= 0.80f &&
                    (sameType || DetectionPolicy.priorityRank(existing) >= DetectionPolicy.priorityRank(candidate))
                ) {
                    matchIndex = i
                    matchedBySeam = false
                    break
                }

                // 2) Gerçek dilim dikişinde bölünmüş yarım kutular:
                //    Yalnızca aynı tip + güçlü yatay hizalama + dikişte yakın dikey temas.
                if (sameType && isCrossSeamPair(existing, candidate, seams)) {
                    val overlapX = (minOf(existing.box.right, candidate.box.right) -
                        maxOf(existing.box.left, candidate.box.left)).coerceAtLeast(0)
                    val minW = minOf(existing.box.width, candidate.box.width).coerceAtLeast(1)
                    val horizOverlap = overlapX.toFloat() / minW.toFloat()
                    val verticalGap = maxOf(
                        candidate.box.top - existing.box.bottom,
                        existing.box.top - candidate.box.bottom,
                    )
                    if (horizOverlap >= 0.55f && verticalGap <= 24) {
                        matchIndex = i
                        matchedBySeam = true
                        break
                    }
                }
            }

            if (matchIndex < 0) {
                result += candidate
                continue
            }

            val existing = result[matchIndex]
            val winner = when {
                DetectionPolicy.priorityRank(candidate) != DetectionPolicy.priorityRank(existing) ->
                    if (DetectionPolicy.priorityRank(candidate) > DetectionPolicy.priorityRank(existing)) {
                        candidate
                    } else {
                        existing
                    }
                existing.touchesInternalEdge != candidate.touchesInternalEdge ->
                    if (!candidate.touchesInternalEdge) candidate else existing
                else -> existing
            }
            // Yalnızca dikişte ikiye bölünmüş parçalarda union al; tekrar tespitlerde
            // temiz kazanan kutuyu koru (kutu şişmesi ve zincirleme birleşmeyi keser).
            val finalBox = if (matchedBySeam) {
                existing.box.unionWith(candidate.box)
            } else {
                winner.box
            }
            result[matchIndex] = winner.copy(
                box = finalBox,
                score = maxOf(existing.score, candidate.score),
                ocrText = existing.ocrText ?: candidate.ocrText,
                ocrRawText = existing.ocrRawText ?: candidate.ocrRawText,
                touchesTop = finalBox.top <= EDGE_TOLERANCE_PX,
                touchesBottom = finalBox.bottom >= pageHeight - EDGE_TOLERANCE_PX,
                touchesInternalEdge = if (matchedBySeam) {
                    existing.touchesInternalEdge && candidate.touchesInternalEdge
                } else {
                    winner.touchesInternalEdge
                },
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
            detectionSource = if (raw.onnxClassIndex == 1) {
                DetectionSource.ONNX_TEXT
            } else {
                raw.detectionSource
            },
            score = raw.score,
            ocrText = raw.textHint?.let { OcrTextCleaner.clean(it) },
            ocrRawText = raw.textHint,
            touchesTop = pageBox.top <= EDGE_TOLERANCE_PX,
            touchesBottom = pageBox.bottom >= pageHeight - EDGE_TOLERANCE_PX,
            touchesInternalEdge = (slice.plan.touchesInternalTop && touchesSliceTop) ||
                (slice.plan.touchesInternalBottom && touchesSliceBottom),
            hasBubbleRegion = raw.bubbleRegionPresent || raw.onnxClassIndex == 1,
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
        // "lobe-" grupları analizde üretilir; parçası kalmayan yetim lob silinir.
        val bubbleIds = bubbles.map { it.id }.toSet()
        val ignoredIds = bubbles.filter { it.isIgnored }.map { it.id }.toSet()
        for ((entity, parts) in existingStitches) {
            val isLobe = entity.groupId.startsWith("lobe-")
            if (!entity.isManual && !entity.isApproved && !isLobe) {
                stitchDao.delete(entity.groupId)
            } else if (isLobe && parts.any { it.bubbleId !in bubbleIds }) {
                stitchDao.delete(entity.groupId)
            } else if (isLobe && parts.any { it.bubbleId in ignoredIds }) {
                // Baskı lobu artık yok sayılıyorsa eski grup kalıntısı da düşer.
                stitchDao.delete(entity.groupId)
            }
        }
        val preservedPartIds = existingStitches
            .filter { (entity, _) -> entity.isManual || entity.isApproved || entity.groupId.startsWith("lobe-") }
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
        discoverSeamStripStitches(chapterId)
        // Eşleşmeyen boş otomatik kutular (stitch bulamayan sayfa sınırı
        // yarım baloncukları) DB'de kalmaz.
        val stitchGroups = stitchDao.getByChapter(chapterId)
        val stitchedPartIds = stitchGroups
            .flatMap { entity -> decodeStitchParts(entity).map { it.bubbleId } }
            .toSet()
        for (bubble in bubbleDao.getByChapter(chapterId).map { it.toDomain() }) {
            if (!bubble.isManual && bubble.ocrText.isNullOrBlank() && bubble.id !in stitchedPartIds) {
                bubbleDao.deleteById(bubble.id)
            }
        }
    }

    /**
     * Gerçek sayfa sınırı birleşim şeridi: ardışık iki sayfanın son/ilk
     * [SEAM_STRIP_BAND_PX] pikseli tek dikey bitmap'te birleştirilip ONNX + OCR
     * doğrudan bütün, kesilmemiş şeritte çalıştırılır; sınır çizgisini kesen
     * baloncuklar iki sayfaya dikişlenir.
     */
    private suspend fun discoverSeamStripStitches(chapterId: Long) {
        if (!onnxDetector.isModelAvailable() || detectionSettings.useFallbackDetectorNow()) return
        val pages = pageDao.getByChapter(chapterId).sortedBy { it.index }
        if (pages.size < 2) return
        val sourceLang = runCatching { resolveSourceLang() }.getOrDefault(SourceLang.AUTO)
        val allBubbles = bubbleDao.getByChapter(chapterId).map { it.toDomain() }.toMutableList()
        val existingStitches = stitchDao.getByChapter(chapterId)
            .map { entity -> entity to decodeStitchParts(entity) }
        val stripBand = SEAM_STRIP_BAND_PX
        for (pagePos in 0 until pages.size - 1) {
            currentCoroutineContext().ensureActive()
            val lowerPage = pages[pagePos]
            val upperPage = pages[pagePos + 1]
            val (lowerW, lowerH) = resolveDimensions(
                lowerPage.originalPath, lowerPage.width, lowerPage.height,
            )
            val (upperW, upperH) = resolveDimensions(
                upperPage.originalPath, upperPage.width, upperPage.height,
            )
            val lowerBand = minOf(stripBand, lowerH)
            val upperBand = minOf(stripBand, upperH)
            if (lowerBand <= 0 || upperBand <= 0) continue
            val lowerCrop = sliceProcessor.crop(
                lowerPage.originalPath,
                com.example.panelceviri.domain.analysis.BubbleBox(
                    0, lowerH - lowerBand, lowerW, lowerH,
                ),
            ) ?: continue
            val upperCrop = try {
                sliceProcessor.crop(
                    upperPage.originalPath,
                    com.example.panelceviri.domain.analysis.BubbleBox(0, 0, upperW, upperBand),
                )
            } catch (throwable: Throwable) {
                recycleOwned(lowerCrop)
                if (throwable is CancellationException) throw throwable
                null
            } ?: run {
                recycleOwned(lowerCrop)
                continue
            }
            val seamStrip = Bitmap.createBitmap(
                maxOf(lowerCrop.width, upperCrop.width),
                lowerCrop.height + upperCrop.height,
                Bitmap.Config.ARGB_8888,
            )
            try {
                val canvas = Canvas(seamStrip)
                canvas.drawBitmap(lowerCrop, 0f, 0f, null)
                canvas.drawBitmap(upperCrop, 0f, lowerCrop.height.toFloat(), null)
                val seamY = lowerCrop.height
                val stripH = seamStrip.height
                val rawCrossers = onnxDetector.detect(seamStrip)
                    .filter { raw ->
                        raw.type == BubbleType.BUBBLE &&
                            raw.score >= DetectionPolicy.PRIMARY_CONFIDENCE &&
                            raw.box.top < seamY - 8 &&
                            raw.box.bottom > seamY + 8
                    }
                    .sortedWith(
                        compareByDescending<RawDetection> { it.onnxClassIndex == 1 }
                            .thenByDescending { it.score },
                    )
                val crossers = mutableListOf<RawDetection>()
                for (raw in rawCrossers) {
                    if (crossers.none { kept -> kept.box.iouWith(raw.box) >= 0.50f }) {
                        crossers += raw
                    }
                }
                for (raw in crossers) {
                    val stripBox = raw.box
                    val lowerBox = com.example.panelceviri.domain.analysis.BubbleBox.of(
                        (stripBox.left * lowerW / lowerCrop.width.coerceAtLeast(1)).toInt(),
                        (lowerH - lowerBand +
                            stripBox.top.coerceAtLeast(0) * lowerBand / lowerCrop.height.coerceAtLeast(1)),
                        (stripBox.right * lowerW / lowerCrop.width.coerceAtLeast(1)).toInt(),
                        lowerH,
                    ).clampTo(lowerW, lowerH)
                    val upperBox = com.example.panelceviri.domain.analysis.BubbleBox.of(
                        (stripBox.left * upperW / upperCrop.width.coerceAtLeast(1)).toInt(),
                        0,
                        (stripBox.right * upperW / upperCrop.width.coerceAtLeast(1)).toInt(),
                        ((stripBox.bottom.coerceAtMost(stripH) - seamY) *
                            upperBand / upperCrop.height.coerceAtLeast(1)),
                    ).clampTo(upperW, upperH)
                    if (lowerBox.width <= 0 || lowerBox.height <= 0 ||
                        upperBox.width <= 0 || upperBox.height <= 0
                    ) continue
                    if (alreadyStitched(existingStitches, lowerPage.originalPath, lowerBox) ||
                        alreadyStitched(existingStitches, upperPage.originalPath, upperBox)
                    ) continue
                    // Bütün şeritten OCR: kesilmemiş metin tek parça okunur.
                    val pad = 4
                    val ocrLeft = (stripBox.left.toInt() - pad).coerceIn(0, seamStrip.width - 1)
                    val ocrTop = (stripBox.top.toInt() - pad).coerceIn(0, seamStrip.height - 1)
                    val ocrRight = (stripBox.right.toInt() + pad).coerceIn(ocrLeft + 1, seamStrip.width)
                    val ocrBottom = (stripBox.bottom.toInt() + pad).coerceIn(ocrTop + 1, seamStrip.height)
                    val ocrCrop = Bitmap.createBitmap(
                        seamStrip, ocrLeft, ocrTop, ocrRight - ocrLeft, ocrBottom - ocrTop,
                    )
                    val rawText: String
                    val cleanedText: String
                    try {
                        val ocr = ocrEngine.recognize(ocrCrop, sourceLang)
                        rawText = ocr.text
                        cleanedText = OcrTextCleaner.clean(rawText)
                    } finally {
                        if (ocrCrop !== seamStrip) recycleOwned(ocrCrop)
                    }
                    if (cleanedText.isBlank() || DetectionPolicy.isPunctuationOnly(cleanedText)) continue
                    val lowerBubble = findOrCreateSeamHalf(
                        allBubbles, chapterId, lowerPage, lowerBox, lowerH, lowerBox.bottom >= lowerH, raw.score,
                    )
                    val upperBubble = findOrCreateSeamHalf(
                        allBubbles, chapterId, upperPage, upperBox, upperH, false, raw.score,
                    )
                    val parts = listOf(
                        StitchPartDto(
                            bubbleId = lowerBubble.id,
                            pageIndex = lowerPage.index,
                            pagePath = lowerPage.originalPath,
                            left = lowerBox.left,
                            top = lowerBox.top,
                            right = lowerBox.right,
                            bottom = lowerBox.bottom,
                        ),
                        StitchPartDto(
                            bubbleId = upperBubble.id,
                            pageIndex = upperPage.index,
                            pagePath = upperPage.originalPath,
                            left = upperBox.left,
                            top = upperBox.top,
                            right = upperBox.right,
                            bottom = upperBox.bottom,
                        ),
                    )
                    val existing = stitchDao.getByChapter(chapterId).any { entity ->
                        decodeStitchParts(entity).any { part ->
                            part.bubbleId == lowerBubble.id || part.bubbleId == upperBubble.id
                        }
                    }
                    if (existing) continue
                    stitchDao.upsert(
                        StitchedBubbleEntity(
                            groupId = stitchGroupId(lowerBubble.id, upperBubble.id),
                            chapterId = chapterId,
                            partsJson = json.encodeToString(parts),
                            combinedOcrText = cleanedText,
                            ocrRawText = rawText.ifBlank { cleanedText },
                            isApproved = false,
                            isManual = false,
                        ),
                    )
                }
            } finally {
                recycleOwned(lowerCrop)
                recycleOwned(upperCrop)
                recycleOwned(seamStrip)
            }
        }
    }

    private fun alreadyStitched(
        existingStitches: List<Pair<StitchedBubbleEntity, List<StitchPart>>>,
        pagePath: String,
        box: com.example.panelceviri.domain.analysis.BubbleBox,
    ): Boolean = existingStitches.any { (_, parts) ->
        parts.any { part ->
            part.pagePath == pagePath &&
                (part.box.iouWith(box) >= 0.25f ||
                    part.box.intersectionOverSmallerArea(box) >= 0.35f)
        }
    }

    /** Sınır yarımı için örtüşen mevcut kutuyu bulur (pasife alır) ya da yenisini kaydeder. */
    private suspend fun findOrCreateSeamHalf(
        allBubbles: MutableList<DetectedBubble>,
        chapterId: Long,
        page: com.example.panelceviri.data.local.entity.PageEntity,
        box: com.example.panelceviri.domain.analysis.BubbleBox,
        pageHeight: Int,
        touchesBottom: Boolean,
        score: Float,
    ): DetectedBubble {
        val existing = allBubbles.firstOrNull { bubble ->
            bubble.pagePath == page.originalPath &&
                !bubble.isManual &&
                (bubble.box.iouWith(box) >= 0.25f ||
                    bubble.box.intersectionOverSmallerArea(box) >= 0.35f)
        }
        if (existing != null) {
            if (!existing.isIgnored) {
                val ignored = existing.copy(isIgnored = true)
                bubbleDao.update(DetectedBubbleEntity.fromDomain(ignored))
                allBubbles[allBubbles.indexOf(existing)] = ignored
                return ignored
            }
            return existing
        }
        val created = DetectedBubble(
            id = BubbleId.stableId(page.originalPath, box),
            chapterId = chapterId,
            pagePath = page.originalPath,
            pageIndex = page.index,
            box = box,
            type = BubbleType.BUBBLE,
            detectionSource = DetectionSource.ONNX,
            score = score,
            touchesTop = box.top <= EDGE_TOLERANCE_PX,
            touchesBottom = touchesBottom,
            hasBubbleRegion = true,
            isIgnored = true,
        )
        bubbleDao.upsert(DetectedBubbleEntity.fromDomain(created))
        allBubbles += created
        return created
    }

    private fun stitchGroupId(lowerId: String, upperId: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$lowerId:$upperId".toByteArray(Charsets.UTF_8))
        return "stitch-" + digest.joinToString("") { "%02x".format(it) }.substring(0, 20)
    }

    /** Çok loblu grup kimliği; "lobe-" öneki dikiş temizliğinde korunur. */
    private fun lobeGroupId(parentBubbleId: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("lobe:$parentBubbleId".toByteArray(Charsets.UTF_8))
        return "lobe-" + digest.joinToString("") { "%02x".format(it) }.substring(0, 20)
    }

    /** Kutu dilim bitmap kenarına değiyor mu (kesik baloncuk adayı)? */
    private fun touchesBitmapEdge(
        box: com.example.panelceviri.domain.analysis.BubbleBox,
        bitmapWidth: Int,
        bitmapHeight: Int,
    ): Boolean {
        val tolerance = 4
        return box.left <= tolerance || box.top <= tolerance ||
            box.right >= bitmapWidth - tolerance || box.bottom >= bitmapHeight - tolerance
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
            strip?.let { recycleOwned(it) }
            upperCrop?.let { recycleOwned(it) }
            lowerCrop?.let { recycleOwned(it) }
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
        private const val SEAM_STRIP_BAND_PX = 450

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
         * gösterilir; asla "bilinmeyen hata" yazılmaz.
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
         * Bitmap sahipliği kuralı: fonksiyonlar parametre olarak aldıkları
         * (sahip olmadıkları) bitmap'i ASLA recycle etmez. Bu yardımcı yalnız
         * sahip olunan geçici bitmap'leri güvenle bırakır.
         */
        internal fun recycleOwned(bitmap: Bitmap?) {
            if (bitmap == null || bitmap.isRecycled) return
            runCatching { bitmap.recycle() }
        }

        /**
         * Recycle edilmiş bitmap için güvenli kopya üretir. Kaynak zaten
         * recycle edilmişse içerik kurtarılamaz; boş beyaz bitmap döner.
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
    }
}
