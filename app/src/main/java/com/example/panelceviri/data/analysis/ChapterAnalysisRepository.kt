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
import com.example.panelceviri.data.local.entity.PageEntity
import com.example.panelceviri.data.local.entity.PageReviewEntity
import com.example.panelceviri.data.local.entity.StitchedBubbleEntity
import com.example.panelceviri.data.translation.TranslationSettingsStore
import com.example.panelceviri.domain.analysis.AnalysisProgress
import com.example.panelceviri.domain.analysis.BoundaryStitchScorer
import com.example.panelceviri.domain.analysis.BoundaryTextSplitter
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
import com.example.panelceviri.ml.ocr.TextSkewEstimator
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt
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

/** Koharu işlem hattı / temizleme sonucu; UI mesaj ve hata durumunu gösterir. */
data class KoharuOperationResult(
    val processedPages: Int = 0,
    val skippedPages: Int = 0,
    val translatedBubbles: Int = 0,
    val message: String,
    val isError: Boolean = false,
)

/**
 * Koharu işlem hattı ilerlemesi; UI canlı ilerleme kartını bununla çizer.
 * [currentPageNumber] işlenen sayfanın 1 tabanlı numarasıdır.
 */
data class KoharuProgress(
    val currentPageNumber: Int,
    val completedCount: Int,
    val totalCount: Int,
    val stageLabel: String,
    val isCancelling: Boolean = false,
    /** İşin ait olduğu bölüm; bölüm kartında eşleştirme için. */
    val chapterId: Long = 0L,
    /** Resume için seçilen aşama kümesi (`detect/recognize/inpaint/translate`). */
    val stageSet: Set<String> = emptySet(),
    /** Resume için seçilen tek sayfa dizini; tüm sayfalarda null. */
    val pageIndex: Int? = null,
    /** Kullanıcı duraklattı: Job iptal edildi, sayılar korunur. */
    val isPaused: Boolean = false,
)

/** Tamamlanan / toplam sayfadan yüzde (0..100). */
fun koharuPercent(completed: Int, total: Int): Int =
    if (total > 0) ((completed.toFloat() / total.toFloat()) * 100f).roundToInt().coerceIn(0, 100) else 0

/** Duraklatılmış kopya: sayılar ve resume bilgisi korunur. */
fun KoharuProgress.paused(): KoharuProgress = copy(isPaused = true, isCancelling = false)

/** Devam eden kopya: aynı aşamalar ve sayfa kapsamıyla sürer. */
fun KoharuProgress.resumed(): KoharuProgress = copy(isPaused = false, isCancelling = false)

/**
 * Koharu işlem hattı aşama kümesinden kalıcı tamamlanma anahtarı üretir.
 * Yalnız bilinen üç hazır kombinasyon işaretlenir; ara kombinasyonlar null.
 */
fun koharuStageKey(stages: Set<String>): String? {
    val full = setOf("detect", "recognize", "inpaint", "translate")
    val detectOcr = setOf("detect", "recognize")
    val inpaintTranslate = setOf("inpaint", "translate")
    return when {
        stages == full -> com.example.panelceviri.data.render.KoharuCleanPageCache.STAGE_FULL
        stages == detectOcr ->
            com.example.panelceviri.data.render.KoharuCleanPageCache.STAGE_DETECT_OCR
        stages == inpaintTranslate ->
            com.example.panelceviri.data.render.KoharuCleanPageCache.STAGE_INPAINT_TRANSLATE
        else -> null
    }
}

/** Aşama kümesinden kısa işlem etiketi ("Koharu · Tüm Hat" gibi). */
fun koharuOperationLabel(stages: Set<String>): String = when {
    "detect" in stages && "translate" in stages -> "Koharu · Tüm Hat"
    "inpaint" in stages -> "Doldurma + Çeviri"
    "detect" in stages || "recognize" in stages -> "Algılama + OCR"
    else -> "Koharu"
}

/**
 * Koharu bloğundan gerçekçi tek satır yüksekliği tahmini.
 *
 * Koharu kutuları metin bloğu sınırıdır (baloncuk bölgesi değil): çok satırlı
 * blokta kutu yüksekliği satır sayısına bölünür. Sonuç punto tavanını besler;
 * 0 kalmak yazıyı sayfa genişliği tavanına mahkûm ediyordu.
 */
internal fun estimateKoharuLineHeight(boxHeight: Int, text: String): Int {
    val lines = (text.count { it == '\n' } + 1).coerceAtLeast(1)
    return (boxHeight / lines).coerceIn(14, 96)
}

/** Kuyruk tarafından kullanılan analiz motoru sözleşmesi. */
const val KOHARU_BRIDGE_DETECTOR_NAME = "Koharu PC Bridge"

interface ChapterAnalysisEngine {
    suspend fun analyzeChapter(
        chapterId: Long,
        onProgress: suspend (AnalysisProgress) -> Unit,
    )

    /**
     * Kalıcı işaretçileri olan sayfaları atlayarak analiz eder. Varsayılan
     * uygulama eski 2 parametreli sözleşmeye devreder (test sahteleri uyumlu).
     */
    suspend fun analyzeChapter(
        chapterId: Long,
        onProgress: suspend (AnalysisProgress) -> Unit,
        skipCompleted: Boolean,
    ) {
        analyzeChapter(chapterId, onProgress)
    }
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
    private val ocrEngine: com.example.panelceviri.ml.ocr.OcrEngine,
    private val sliceProcessor: PageSliceProcessor,
    private val regionExpander: BubbleRegionExpander,
    private val detectionSettings: DetectionSettingsStore,
    private val translationSettingsStore: TranslationSettingsStore,
    private val database: PanelCeviriDatabase,
    private val renderPatchDao: RenderPatchDao,
    private val renderPatchCache: RenderPatchCacheManager,
    private val translationCacheStore: com.example.panelceviri.data.translation.TranslationCacheStore,
    private val analysisTrace: AnalysisTrace,
    private val koharuBridgeClient: KoharuBridgeClient,
    private val koharuCleanPageCache: com.example.panelceviri.data.render.KoharuCleanPageCache,
    private val localStageProgressStore: LocalStageProgressStore? = null,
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
        var pagePaths: List<String> = emptyList()
        database.withTransaction {
            patchPaths = renderPatchDao.getFilePathsByChapter(chapterId)
            val pages = pageDao.getByChapter(chapterId)
            pageHashes = pages.map { it.hash }
            pagePaths = pages.map { it.originalPath }
            renderPatchDao.deleteByChapter(chapterId)
            bubbleDao.clearTranslations(chapterId)
            chapterDao.updateStatus(chapterId, ChapterStatus.ANALYZED)
            // Temizle sonrası tekrar çeviride eski önbellek dönmesin (#46).
            translationCacheStore.deleteByPageHashes(pageHashes)
        }
        renderPatchCache.deleteFiles(patchPaths)
        // Eski "full" işareti hem analyze hem translate demekti: silmeden önce
        // analyze işaretini ortak depoya taşı ki temizleme onu kaybetmesin.
        for (pagePath in pagePaths) {
            isStageDone(pagePath, LocalStageProgressStore.STAGE_ANALYZE)
        }
        koharuCleanPageCache.deleteFullForPages(pagePaths)
        localStageProgressStore?.clear(pagePaths, LocalStageProgressStore.STAGE_TRANSLATE)
    }

    /**
     * Algılamayı temizle (onaylı tam sıfırlama): kutular, dikişler, onaylar ve
     * render yamaları gider; bölüm RAW. Diskteki orijinal sayfa görsellerine
     * asla dokunulmaz; yalnız önbellek WebP'leri silinir.
     */
    override suspend fun clearDetection(chapterId: Long) {
        var patchPaths: List<String> = emptyList()
        var pageHashes: List<String> = emptyList()
        var pagePaths: List<String> = emptyList()
        database.withTransaction {
            patchPaths = renderPatchDao.getFilePathsByChapter(chapterId)
            val pages = pageDao.getByChapter(chapterId)
            pageHashes = pages.map { it.hash }
            pagePaths = pages.map { it.originalPath }
            renderPatchDao.deleteByChapter(chapterId)
            bubbleDao.deleteByChapter(chapterId)
            stitchDao.deleteByChapter(chapterId)
            pageReviewDao.deleteByChapter(chapterId)
            chapterDao.updateStatus(chapterId, ChapterStatus.RAW)
            translationCacheStore.deleteByPageHashes(pageHashes)
        }
        renderPatchCache.deleteFiles(patchPaths)
        koharuCleanPageCache.deleteForPages(pagePaths)
        localStageProgressStore?.clear(pagePaths)
    }

    /** Koharu algılama/OCR verisini temizler; [pageIndex] null ise tüm bölüm. */
    suspend fun clearKoharuDetection(chapterId: Long, pageIndex: Int? = null): KoharuOperationResult {
        val pages = pageDao.getByChapter(chapterId).sortedBy { it.index }
        val targets = if (pageIndex == null) pages else listOfNotNull(pages.getOrNull(pageIndex))
        if (targets.isEmpty()) {
            return KoharuOperationResult(message = "Temizlenecek sayfa bulunamadı.", isError = true)
        }
        val pagePaths = targets.map { it.originalPath }
        val pageHashes = targets.map { it.hash }
        val patchPaths = mutableListOf<String>()
        database.withTransaction {
            if (pageIndex == null) {
                patchPaths += renderPatchDao.getFilePathsByChapter(chapterId)
                renderPatchDao.deleteByChapter(chapterId)
                bubbleDao.deleteByChapter(chapterId)
                stitchDao.deleteByChapter(chapterId)
                pageReviewDao.deleteByChapter(chapterId)
                chapterDao.updateStatus(chapterId, ChapterStatus.RAW)
            } else {
                for (target in targets) {
                    val patches = renderPatchDao.getByPage(target.originalPath)
                    patchPaths += patches.map { it.patchFilePath }
                    patches.forEach { renderPatchDao.deleteByKey(it.patchKey) }
                    bubbleDao.deleteByPage(target.originalPath)
                    pageReviewDao.delete(target.originalPath)
                }
                for (entity in stitchDao.getByChapter(chapterId)) {
                    if (decodeStitchParts(entity).any { it.pagePath in pagePaths }) {
                        stitchDao.delete(entity.groupId)
                    }
                }
                if (bubbleDao.getByChapter(chapterId).isEmpty()) {
                    chapterDao.updateStatus(chapterId, ChapterStatus.RAW)
                }
            }
            translationCacheStore.deleteByPageHashes(pageHashes)
        }
        renderPatchCache.deleteFiles(patchPaths)
        koharuCleanPageCache.deleteForPages(pagePaths)
        localStageProgressStore?.clear(pagePaths)
        val scope = if (pageIndex == null) "Tüm sayfalar" else "Sayfa ${pageIndex + 1}"
        return KoharuOperationResult(
            processedPages = targets.size,
            message = "Koharu algılama & OCR temizlendi ($scope).",
        )
    }

    /** Koharu çevirilerini temizler; algılama/OCR korunur, [pageIndex] null ise tüm bölüm. */
    suspend fun clearKoharuTranslations(chapterId: Long, pageIndex: Int? = null): KoharuOperationResult {
        val pages = pageDao.getByChapter(chapterId).sortedBy { it.index }
        val targets = if (pageIndex == null) pages else listOfNotNull(pages.getOrNull(pageIndex))
        if (targets.isEmpty()) {
            return KoharuOperationResult(message = "Temizlenecek sayfa bulunamadı.", isError = true)
        }
        val pagePaths = targets.map { it.originalPath }
        val pageHashes = targets.map { it.hash }
        var patchPaths: List<String> = emptyList()
        database.withTransaction {
            if (pageIndex == null) {
                patchPaths = renderPatchDao.getFilePathsByChapter(chapterId)
                renderPatchDao.deleteByChapter(chapterId)
                bubbleDao.clearTranslations(chapterId)
                translationCacheStore.deleteByPageHashes(pageHashes)
                chapterDao.updateStatus(chapterId, ChapterStatus.ANALYZED)
            } else {
                val paths = mutableListOf<String>()
                for (target in targets) {
                    val patches = renderPatchDao.getByPage(target.originalPath)
                    paths += patches.map { it.patchFilePath }
                    patches.forEach { renderPatchDao.deleteByKey(it.patchKey) }
                    bubbleDao.clearTranslationsByPage(target.originalPath)
                }
                patchPaths = paths
                translationCacheStore.deleteByPageHashes(pageHashes)
                if (bubbleDao.getByChapter(chapterId).none { !it.translatedText.isNullOrBlank() }) {
                    chapterDao.updateStatus(chapterId, ChapterStatus.ANALYZED)
                }
            }
        }
        renderPatchCache.deleteFiles(patchPaths)
        // Eski "full" işareti analyze kanıtı da taşır: silmeden önce taşı.
        for (pagePath in pagePaths) {
            isStageDone(pagePath, LocalStageProgressStore.STAGE_ANALYZE)
        }
        koharuCleanPageCache.deleteFullForPages(pagePaths)
        localStageProgressStore?.clear(pagePaths, LocalStageProgressStore.STAGE_TRANSLATE)
        val scope = if (pageIndex == null) "Tüm sayfalar" else "Sayfa ${pageIndex + 1}"
        return KoharuOperationResult(
            processedPages = targets.size,
            message = "Koharu çevirileri temizlendi ($scope).",
        )
    }

    /**
     * Sayfanın [stageKey] aşaması tamamlandı mı? Ortak `analyze`/`translate`
     * işaretleri tek kaynaktır; eski Koharu `.done` işaretleri okunurken ortak
     * depoya taşınır.
     */
    private suspend fun isKoharuPageCompleted(pagePath: String, stageKey: String): Boolean =
        when (stageKey) {
            com.example.panelceviri.data.render.KoharuCleanPageCache.STAGE_FULL ->
                isStageDone(pagePath, LocalStageProgressStore.STAGE_ANALYZE) &&
                    isStageDone(pagePath, LocalStageProgressStore.STAGE_TRANSLATE)
            com.example.panelceviri.data.render.KoharuCleanPageCache.STAGE_DETECT_OCR ->
                isStageDone(pagePath, LocalStageProgressStore.STAGE_ANALYZE)
            com.example.panelceviri.data.render.KoharuCleanPageCache.STAGE_INPAINT_TRANSLATE ->
                isStageDone(pagePath, LocalStageProgressStore.STAGE_TRANSLATE)
            else -> false
        }

    /**
     * Ortak aşama işareti. Eski Koharu `.done` işareti varsa true döner ve
     * ortak depoya yazar (okuma anında migrasyon).
     */
    private fun isStageDone(pagePath: String, stage: String): Boolean {
        val store = localStageProgressStore
        if (store?.isDone(pagePath, stage) == true) return true
        val legacy = when (stage) {
            LocalStageProgressStore.STAGE_ANALYZE ->
                koharuCleanPageCache.isStageDone(
                    pagePath,
                    com.example.panelceviri.data.render.KoharuCleanPageCache.STAGE_DETECT_OCR,
                ) || koharuCleanPageCache.isStageDone(
                    pagePath,
                    com.example.panelceviri.data.render.KoharuCleanPageCache.STAGE_FULL,
                )
            LocalStageProgressStore.STAGE_TRANSLATE ->
                koharuCleanPageCache.isStageDone(
                    pagePath,
                    com.example.panelceviri.data.render.KoharuCleanPageCache.STAGE_INPAINT_TRANSLATE,
                ) || koharuCleanPageCache.isStageDone(
                    pagePath,
                    com.example.panelceviri.data.render.KoharuCleanPageCache.STAGE_FULL,
                )
            else -> false
        }
        if (legacy) store?.markDone(pagePath, stage)
        return legacy
    }

    /**
     * Başarılı sayfanın ortak işaretlerini yazar. Ortak depo yoksa eski
     * Koharu anahtarına yazılır (testler ve geçiş yolu).
     */
    private fun markSharedStages(
        pagePath: String,
        needAnalyze: Boolean,
        needTranslate: Boolean,
        legacyStageKey: String?,
    ) {
        val store = localStageProgressStore
        if (store == null) {
            if (legacyStageKey != null) koharuCleanPageCache.markStageDone(pagePath, legacyStageKey)
            return
        }
        if (needAnalyze) store.markDone(pagePath, LocalStageProgressStore.STAGE_ANALYZE)
        if (needTranslate) store.markDone(pagePath, LocalStageProgressStore.STAGE_TRANSLATE)
    }

    /**
     * [stageKey] aşamasında tamamlanmış sayfa sayısını (completed, total)
     * olarak döner; Koharu alt penceresi "X / Y tamamlandı" rozetini besler.
     */
    suspend fun getKoharuCompletionSummary(
        chapterId: Long,
        stageKey: String,
    ): Pair<Int, Int> = withContext(Dispatchers.IO) {
        val pages = pageDao.getByChapter(chapterId)
        val completed = pages.count { page -> isKoharuPageCompleted(page.originalPath, stageKey) }
        completed to pages.size
    }

    /**
     * Koharu köprüsünde seçilen işlem hattını çalıştırır. [pageIndex] null ise
     * tüm sayfalar; `inpaint,translate` mevcut bloklarla geri yüklenir.
     * [skipCompleted] true iken daha önce tamamlanan sayfalar atlanır (kaldığı
     * yerden devam); tek sayfa seçimi her zaman çalışır. [onProgress] her sayfa
     * öncesi/sonrası çağrılır. İptalde tamamlanmış sayfaların kayıtları korunur
     * ve [CancellationException] yukarı fırlatılır.
     */
    suspend fun runKoharuPipeline(
        chapterId: Long,
        pageIndex: Int?,
        stages: Set<String>,
        skipCompleted: Boolean = true,
        onProgress: (KoharuProgress) -> Unit = {},
    ): KoharuOperationResult = withContext(Dispatchers.IO) {
        val orderedStages = stages.filter { it in KoharuBridgeClient.STAGE_ORDER }
        if (orderedStages.isEmpty() || orderedStages.size != stages.size) {
            return@withContext KoharuOperationResult(
                message = "Geçersiz Koharu işlem hattı aşamaları.",
                isError = true,
            )
        }
        if (!detectionSettings.koharuBridgeEnabledNow()) {
            return@withContext KoharuOperationResult(
                message = "Koharu köprüsü kapalı. Ayarlar'dan 'PC Hızlandırma (Koharu Bridge)' seçeneğini açın.",
                isError = true,
            )
        }
        val bridgeUrl = detectionSettings.koharuBridgeUrlNow().trim()
        if (bridgeUrl.isBlank()) {
            return@withContext KoharuOperationResult(
                message = "Koharu köprüsü adresi boş. Ayarlar'dan sunucu adresini girin.",
                isError = true,
            )
        }
        val token = detectionSettings.koharuBridgeTokenNow()
        koharuBridgeClient.resetCooldown()
        val allPages = pageDao.getByChapter(chapterId).sortedBy { it.index }
        val pages = if (pageIndex == null) allPages else listOfNotNull(allPages.getOrNull(pageIndex))
        if (pages.isEmpty()) {
            return@withContext KoharuOperationResult(
                message = if (pageIndex == null) "Bölümde sayfa bulunamadı." else "Sayfa bulunamadı.",
                isError = true,
            )
        }
        val blocksOnly = "detect" !in stages && "recognize" !in stages
        val stageLabel = koharuOperationLabel(orderedStages.toSet())
        val stageKey = koharuStageKey(orderedStages.toSet())
        val runStages = orderedStages.toSet()
        val needAnalyze = runStages.any { it == "detect" || it == "recognize" }
        val needTranslate = runStages.any { it == "inpaint" || it == "translate" }
        val skipMode = pageIndex == null && skipCompleted
        val preCompleted: Set<Int> = if (skipMode) {
            pages.mapIndexedNotNull { index, page ->
                index.takeIf {
                    (!needAnalyze ||
                        isStageDone(page.originalPath, LocalStageProgressStore.STAGE_ANALYZE)) &&
                        (!needTranslate ||
                            isStageDone(page.originalPath, LocalStageProgressStore.STAGE_TRANSLATE))
                }
            }.toSet()
        } else {
            emptySet()
        }
        var processed = 0
        var resumed = preCompleted.size
        var skipped = 0
        var translated = 0
        var failure: String? = null
        var currentPageNumber = pages.first().index + 1
        fun progressOf(pageNumber: Int, completed: Int, cancelling: Boolean = false) =
            KoharuProgress(
                currentPageNumber = pageNumber,
                completedCount = completed,
                totalCount = pages.size,
                stageLabel = stageLabel,
                isCancelling = cancelling,
                chapterId = chapterId,
                stageSet = runStages,
                pageIndex = pageIndex,
            )
        fun markCompletedPage(pagePath: String) {
            markSharedStages(
                pagePath = pagePath,
                needAnalyze = needAnalyze,
                needTranslate = needTranslate,
                legacyStageKey = stageKey,
            )
        }
        if (resumed > 0) {
            val firstPending = pages.withIndex().firstOrNull { it.index !in preCompleted }?.value
                ?: pages.first()
            currentPageNumber = firstPending.index + 1
            onProgress(progressOf(currentPageNumber, resumed))
        }
        try {
            for ((pageOffset, page) in pages.withIndex()) {
                if (pageOffset in preCompleted) continue
                // İptal her sayfa başında yakalanır; yarım sayfa işlenmez.
                currentCoroutineContext().ensureActive()
                currentPageNumber = page.index + 1
                onProgress(progressOf(currentPageNumber, processed + resumed))
                if (!File(page.originalPath).isFile) {
                    skipped++
                    continue
                }
                val existingEntities = bubbleDao.getByPage(page.originalPath)
                val blocks = existingEntities
                    .filter { !it.isIgnored && !it.ocrText.isNullOrBlank() }
                    .map { entity ->
                        KoharuBlockDto(
                            left = entity.left,
                            top = entity.top,
                            right = entity.right,
                            bottom = entity.bottom,
                            text = entity.ocrText!!.trim(),
                            isSfx = BubbleType.fromStorage(entity.type) == BubbleType.SFX,
                        )
                    }
                if (blocksOnly && blocks.isEmpty()) {
                    skipped++
                    continue
                }
                val (pageWidth, pageHeight) = resolveDimensions(
                    page.originalPath,
                    page.width,
                    page.height,
                )
                val response = koharuBridgeClient.processPage(
                    baseUrl = bridgeUrl,
                    token = token,
                    pagePath = page.originalPath,
                    includeSfx = true,
                    stages = stages,
                    blocks = if (blocksOnly) blocks else null,
                )
                if (response == null) {
                    failure = "Koharu köprüsüne ulaşılamadı (PC kapalı veya Koharu açık değil)."
                    break
                }
                if (blocksOnly && response.bubbles.isEmpty()) {
                    // 0 baloncuklu sayfa da tamamlanmış sayılır.
                    markCompletedPage(page.originalPath)
                    skipped++
                    continue
                }
                val existing = existingEntities.map { it.toDomain() }
                val manualPreserved = existing.filter { it.isManual }
                val ignoredExisting = existing.filter { it.isIgnored && !it.isManual }
                val result = finishFromKoharu(
                    response = response,
                    chapterId = chapterId,
                    pagePath = page.originalPath,
                    pageIndex = page.index,
                    pageWidth = pageWidth,
                    pageHeight = pageHeight,
                    manualPreserved = manualPreserved,
                    ignoredExisting = ignoredExisting,
                    startedAt = System.currentTimeMillis(),
                    trace = TraceSession.NOOP,
                    pageNumber = page.index + 1,
                )
                // Yalnız başarıyla biten sayfa işaretlenir; hata/iptal işaretlenmez.
                markCompletedPage(page.originalPath)
                translated += result.bubbles.count { !it.translatedText.isNullOrBlank() }
                processed++
                onProgress(progressOf(currentPageNumber, processed + resumed))
            }
        } catch (cancellation: CancellationException) {
            // Tamamlanan sayfalar DB'de ve önbellekte kalır; yalnız iptali bildir.
            onProgress(progressOf(currentPageNumber, processed + resumed, cancelling = true))
            throw cancellation
        }
        if (failure == null && processed > 0) {
            when {
                "translate" in stages -> {
                    val hasTranslation = bubbleDao.getByChapter(chapterId)
                        .any { !it.translatedText.isNullOrBlank() }
                    chapterDao.updateStatus(
                        chapterId,
                        if (hasTranslation) ChapterStatus.TRANSLATED else ChapterStatus.ANALYZED,
                    )
                }
                "detect" in stages || "recognize" in stages ->
                    chapterDao.updateStatus(chapterId, ChapterStatus.ANALYZED)
            }
        }
        val scope = if (pageIndex == null) "Tüm sayfalar" else "Sayfa ${pageIndex + 1}"
        val resumedSuffix = if (resumed > 0) " Zaten tamam: $resumed." else ""
        val skippedSuffix = if (skipped > 0) " Atlanan: $skipped." else ""
        val message = when {
            failure != null -> "$failure İşlenen sayfa: $processed/${pages.size}."
            processed == 0 && resumed > 0 ->
                "Tüm sayfalar zaten tamamlandı: $resumed/${pages.size} ($scope)."
            processed == 0 && blocksOnly && skipped > 0 ->
                "Bu kapsamda kayıtlı algılama/OCR bloğu yok. Önce 'Sadece Algılama + OCR' çalıştırın."
            processed == 0 -> "İşlenecek sayfa bulunamadı ($scope)."
            blocksOnly ->
                "Koharu doldurma + çeviri: $processed sayfa işlendi, $translated baloncuk çevrildi ($scope).$resumedSuffix$skippedSuffix"
            "translate" in stages ->
                "Koharu tam hattı: $processed sayfa işlendi, $translated baloncuk çevrildi ($scope).$resumedSuffix$skippedSuffix"
            "inpaint" in stages ->
                "Koharu doldurma: $processed sayfa işlendi ($scope).$resumedSuffix$skippedSuffix"
            else ->
                "Koharu algılama + OCR: $processed sayfa işlendi ($scope).$resumedSuffix$skippedSuffix"
        }
        KoharuOperationResult(
            processedPages = processed,
            skippedPages = skipped,
            translatedBubbles = translated,
            message = message,
            isError = failure != null,
        )
    }

    override suspend fun onCancelled(chapterId: Long) {
        withContext(NonCancellable) {
            val current = chapterDao.getById(chapterId)?.status
            if (current == ChapterStatus.ANALYZING || current == ChapterStatus.TRANSLATING) {
                chapterDao.updateStatus(chapterId, ChapterStatus.RAW)
            }
        }
    }

    /**
     * Mevcut bölümün sayfalarını webtoon güvenli dilimlerle değiştirir
     * (SmartStitch). Ayar kapalıysa veya sayfalar dikey şerit değilse 0 döner ve
     * hiçbir şey değişmez. Yeni sayfalar transaction içinde kaydedilir; eski
     * dosyalar transaction başarılı olduktan sonra silinir (hata olursa eski
     * sayfalar bozulmadan korunur).
     */
    suspend fun restitchChapter(chapterId: Long): Int = withContext(Dispatchers.IO) {
        if (!detectionSettings.smartStitchWebtoonEnabledNow()) return@withContext 0
        val pages = pageDao.getByChapter(chapterId).sortedBy { it.index }
        if (pages.size < 2) return@withContext 0
        if (!com.example.panelceviri.ml.stitch.WebtoonSmartStitcher.isWebtoonSeries(
                pages.map { it.width to it.height },
            )
        ) {
            return@withContext 0
        }
        val chapter = chapterDao.getById(chapterId) ?: return@withContext 0
        val chapterDirectory = File(pages.first().originalPath).parentFile ?: return@withContext 0
        val workDirectory = File(chapterDirectory, ".restitch")
        workDirectory.deleteRecursively()
        if (!workDirectory.mkdirs() && !workDirectory.isDirectory) return@withContext 0
        try {
            val result = com.example.panelceviri.ml.stitch.WebtoonSmartStitcher.restitchFiles(
                pages.map { File(it.originalPath) },
                workDirectory,
            )
            // Çakışmasız benzersiz adlar: eski sayfalar da smart-*.png olsa bile
            // yeni dosyalar eski adlarla asla aynı olmaz.
            val runId = System.currentTimeMillis()
            val newFiles = result.outputFiles.mapIndexed { index, slice ->
                val target = File(chapterDirectory, "smart-$runId-%04d.png".format(index + 1))
                if (!com.example.panelceviri.data.files.moveFileSafely(slice, target)) {
                    error("dilim taşınamadı: ${target.name}")
                }
                target
            }
            val newPaths = newFiles.mapTo(mutableSetOf()) { it.absolutePath }
            // Transaction öncesi: tek dosya bile eksikse eski sayfalar korunur.
            if (newFiles.any { !it.isFile || it.length() <= 0L }) {
                newFiles.forEach { it.delete() }
                return@withContext 0
            }
            val oldFiles = pages.map { File(it.originalPath) }
            val oldHashes = pages.map { it.hash }
            var patchPaths: List<String> = emptyList()
            try {
                database.withTransaction {
                    patchPaths = renderPatchDao.getFilePathsByChapter(chapterId)
                    bubbleDao.deleteByChapter(chapterId)
                    stitchDao.deleteByChapter(chapterId)
                    pageReviewDao.deleteByChapter(chapterId)
                    renderPatchDao.deleteByChapter(chapterId)
                    translationCacheStore.deleteByPageHashes(oldHashes)
                    pageDao.deleteByChapter(chapterId)
                    val entities = newFiles.mapIndexed { index, target ->
                        val (width, height) =
                            com.example.panelceviri.data.files.ImageDimensions.read(target)
                        PageEntity(
                            chapterId = chapterId,
                            index = index + 1,
                            originalPath = target.absolutePath,
                            width = width,
                            height = height,
                            hash = com.example.panelceviri.data.files.Hashing.sha256(target.readBytes()),
                        )
                    }
                    pageDao.insertAll(entities)
                    chapterDao.update(chapter.copy(pageCount = entities.size, status = ChapterStatus.RAW))
                }
            } catch (throwable: Throwable) {
                // Transaction düştü: DB eski sayfaları gösterir, yeni dosyaları temizle.
                newFiles.forEach { it.delete() }
                throw throwable
            }
            // Yalnız yeni kümede olmayan eski dosyalar, transaction sonrası silinir.
            oldFiles.filterNot { it.absolutePath in newPaths }
                .forEach { com.example.panelceviri.data.files.deleteFileSafely(it) }
            renderPatchCache.deleteFiles(patchPaths)
            result.outputFiles.size
        } finally {
            workDirectory.deleteRecursively()
        }
    }

    // ------------------------------------------------------------------ analiz

    override suspend fun analyzeChapter(
        chapterId: Long,
        onProgress: suspend (AnalysisProgress) -> Unit,
    ) = analyzeChapter(chapterId, onProgress, skipCompleted = true)

    /**
     * Normal "Baloncukları tara (OCR)": [skipCompleted] true iken kalıcı
     * işaretçisi olan sayfalar atlanır ve sayaç atlanan sayfalarla birlikte
     * gerçek X / total değerinden başlar. Yalnız başarıyla biten sayfalar
     * işaretlenir; hata/iptal/eksik dosya işaretlenmez.
     */
    override suspend fun analyzeChapter(
        chapterId: Long,
        onProgress: suspend (AnalysisProgress) -> Unit,
        skipCompleted: Boolean,
    ) {
        val pages = pageDao.getByChapter(chapterId)
        if (pages.isEmpty()) {
            chapterDao.updateStatus(chapterId, ChapterStatus.ERROR)
            onProgress(AnalysisProgress(chapterId, STAGE_ERROR, 0))
            return
        }
        chapterDao.updateStatus(chapterId, ChapterStatus.ANALYZING)
        val store = localStageProgressStore
        val skippedPages = if (skipCompleted) {
            pages.filter { page ->
                isStageDone(page.originalPath, LocalStageProgressStore.STAGE_ANALYZE)
            }
        } else {
            emptyList()
        }
        val skippedIndices = skippedPages.mapTo(mutableSetOf()) { it.index }
        var completedPages = skippedPages.size
        val trace = analysisTrace.startRun(batchId = "chapter-$chapterId")
        try {
            val initialPercent = (completedPages * 100 / pages.size).coerceIn(0, 100)
            onProgress(
                AnalysisProgress(
                    chapterId,
                    STAGE_ANALYZING,
                    initialPercent,
                    completedPages,
                    pages.size,
                ),
            )
            val resolvedHeights = mutableMapOf<Int, Int>()
            for (page in pages) {
                currentCoroutineContext().ensureActive()
                val (_, resolvedH) = resolveDimensions(page.originalPath, page.width, page.height)
                resolvedHeights[page.index] = resolvedH
                if (page.index in skippedIndices) continue
                analyzePageInternal(
                    chapterId = chapterId,
                    pagePath = page.originalPath,
                    pageIndex = page.index,
                    pageWidthInput = page.width,
                    pageHeightInput = resolvedH,
                    trace = trace,
                )
                // Eksik dosya "başarılı" sayılmaz: yalnız var olan sayfa işaretlenir.
                if (File(page.originalPath).isFile) {
                    store?.markDone(page.originalPath, LocalStageProgressStore.STAGE_ANALYZE)
                }
                completedPages += 1
                val percent = (completedPages * 100 / pages.size).coerceIn(0, 100)
                onProgress(
                    AnalysisProgress(chapterId, STAGE_ANALYZING, percent, completedPages, pages.size),
                )
            }
            stitchChapter(chapterId, resolvedHeights, trace = trace)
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
        } finally {
            withContext(NonCancellable) { analysisTrace.endRun(trace) }
        }
    }

    /**
     * Bölümde [stage] ("analyze" / "translate") için tamamlanan sayfa sayısı.
     * Kullanıcı "Devam et (X/Y)" ipucu ve ilerleme sayacı bunu kullanır.
     */
    suspend fun getStageProgressSummary(
        chapterId: Long,
        stage: String = LocalStageProgressStore.STAGE_ANALYZE,
    ): Pair<Int, Int> {
        val pages = pageDao.getByChapter(chapterId)
        if (pages.isEmpty()) return 0 to 0
        val store = localStageProgressStore ?: return 0 to pages.size
        val done = pages.count { page -> isStageDone(page.originalPath, stage) }
        return done to pages.size
    }

    override suspend fun analyzePage(
        chapterId: Long?,
        pagePath: String,
        pageIndex: Int,
        pageWidth: Int,
        pageHeight: Int,
    ): PageAnalysisResult {
        val trace = analysisTrace.startRun(batchId = "page-$pageIndex")
        try {
            val result = analyzePageInternal(chapterId, pagePath, pageIndex, pageWidth, pageHeight, trace)
            if (File(pagePath).isFile) {
                localStageProgressStore?.markDone(pagePath, LocalStageProgressStore.STAGE_ANALYZE)
            }
            if (chapterId != null) {
                val resolvedHeights = pageDao.getByChapter(chapterId).associate { page ->
                    val (_, height) = resolveDimensions(page.originalPath, page.width, page.height)
                    page.index to height
                }
                stitchChapter(chapterId, resolvedHeights, trace = trace)
            }
            return result
        } finally {
            withContext(NonCancellable) { analysisTrace.endRun(trace) }
        }
    }

    private suspend fun analyzePageInternal(
        chapterId: Long?,
        pagePath: String,
        pageIndex: Int,
        pageWidthInput: Int,
        pageHeightInput: Int,
        trace: TraceSession = TraceSession.NOOP,
    ): PageAnalysisResult = withContext(Dispatchers.Default) {
        val pageNumber = pageIndex + 1
        val startedAt = System.currentTimeMillis()
        // Dosya eksikse çökme yok: boş sonuç ve tanı özetiyle devam edilir.
        if (!File(pagePath).isFile) {
            return@withContext PageAnalysisResult(
                chapterId = chapterId,
                pagePath = pagePath,
                pageIndex = pageIndex,
                detectorName = "Atlandı (sayfa dosyası eksik)",
                durationMs = System.currentTimeMillis() - startedAt,
                bubbles = emptyList(),
                diagnosticSummary = "Sayfa dosyası diskte yok: $pagePath",
            )
        }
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

        // Normal "Baloncukları tara (OCR)" yolu her zaman telefon içi motorda
        // çalışır; Koharu köprüsü yalnız runKoharuPipeline ile çağrılır. Eski
        // Koharu önbelleği bu sayfada yanlışlıkla kullanılmasın.
        koharuCleanPageCache.deleteForPages(listOf(pagePath))

        val forceFallback = detectionSettings.useFallbackDetectorNow()
        val onnxAvailable = onnxDetector.isModelAvailable()
        val useOnnx = !forceFallback && onnxAvailable
        val fallbackActive = !useOnnx
        if (useOnnx) runCatching { onnxDetector.resetDiagnostics() }
        val detectorName = if (useOnnx) OnnxBubbleDetector.DETECTOR_NAME else "ML Kit (yedek)"
        trace.event(
            pageNumber,
            "page_start",
            fields = mapOf(
                "pagePath" to pagePath,
                "pageWidth" to pageWidth,
                "pageHeight" to pageHeight,
                "useOnnx" to useOnnx,
                "fallbackActive" to fallbackActive,
                "sourceLang" to sourceLang.name,
                "detectorName" to detectorName,
                "existingBubbles" to existing.size,
            ),
        )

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
        // Kurtarma kutuları fazlalık kontrolünden önce burada birikir; kontrol
        // preferTextBubbleRegions sonrasında yapılır.
        val rescueCandidates = mutableListOf<Pair<DetectedBubble, RawDetection>>()
        try {
            val slices = sliceProcessor.loadSlices(pagePath, pageWidth, pageHeight)
            try {
                for (slice in slices) {
                    currentCoroutineContext().ensureActive()
                    val primaryRaws = primaryDetector.detect(slice.bitmap)
                        .filter { raw ->
                            // Kenarda kesik kutu düşük skorla da kabul edilir; metinsizse
                            // OCR aşamasında ayrıca elenir (kenar çöpü birikmez).
                            !useOnnx || DetectionPolicy.acceptsOnnxRaw(
                                raw.type,
                                raw.score,
                                touchesBitmapEdge(raw.box, slice.bitmap.width, slice.bitmap.height),
                            )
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
                            rescueCandidates += raw.toBubble(
                                rescuePageBox, slice, pageWidth, pageHeight,
                                chapterId, pagePath, pageIndex,
                            ) to raw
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
            observer = detectionObserver(trace, pageNumber),
        ) { raw -> raw.onnxClassIndex }

        // Kurtarma fazlalık kontrolü tercih SONRASI: sınıf-0 dış baloncuk elendiyse
        // içinde kalan MLKIT_RESCUE kutusu kaybolmaz; BUBBLE + hasBubbleRegion=true
        // olarak terfi eder. Kalan kurtarma kutuları eski çift eşik kuralıyla elenir.
        val preferredIds = preferred.mapTo(HashSet()) { it.first.id }
        val eliminatedOuterBoxes = collected
            .filter { (bubble, raw) -> raw.onnxClassIndex == 0 && bubble.id !in preferredIds }
            .map { it.first.box }
        val acceptedRescues = rescueCandidates.mapNotNull { (bubble, raw) ->
            val accepted = DetectionPostProcessor.rescueAfterPreference(
                rescue = bubble,
                survivors = preferred.map { it.first },
                eliminatedOuterBoxes = eliminatedOuterBoxes,
            ) ?: return@mapNotNull null
            accepted to raw
        }
        val preferredWithRescue = preferred + acceptedRescues

        // Aynı sayfa içi dilim dikişi: üst üste binen dilimlerdeki aynı kutu
        // tek DetectedBubble olur; touchesTop/Bottom yalnız gerçek sayfa kenarı.
        val merged = mergeSliceDuplicates(preferredWithRescue.map { it.first }, pageHeight, trace, pageNumber)
        val withoutLeaks = BubbleLeakGuard.filterEdgeBandLeaks(
            merged,
            pageHeight,
            observer = BubbleLeakGuard.LeakTraceObserver { bubble, band, eliminated ->
                trace.event(
                    pageNumber,
                    "edge_band_leak",
                    traceId = bubble.traceIdFor(pageNumber),
                    fields = mapOf(
                        "bubbleId" to bubble.id,
                        "box" to bubble.box,
                        "bandPx" to band,
                        "touchesInternalEdge" to bubble.touchesInternalEdge,
                        "eliminated" to eliminated,
                        "reason" to if (eliminated) "internal_edge_thin_strip" else null,
                    ),
                )
            },
        )
        val postProcessed = DetectionPostProcessor.postProcess(
            withoutLeaks,
            pageWidth,
            pageHeight,
            observer = detectionObserver(trace, pageNumber),
        )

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

        val hintByBox = preferredWithRescue.associate { (bubble, raw) -> bubble.box to raw }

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
            val candidateTraceId = candidate.traceIdFor(pageNumber)
            if (trace.enabled) {
                // hintsInside kararı: her ipucu için kapsama ve eşik sonucu.
                for ((hintBox, raw) in rescueHints) {
                    trace.event(
                        pageNumber,
                        "hints_inside",
                        traceId = candidateTraceId,
                        fields = mapOf(
                            "candidateId" to candidate.id,
                            "candidateBox" to candidate.box,
                            "candidateSource" to candidate.detectionSource.name,
                            "hintBox" to hintBox,
                            "coverageBy" to hintBox.coverageBy(candidate.box),
                            "threshold" to 0.65f,
                            "inside" to (hintBox.coverageBy(candidate.box) >= 0.65f),
                            "hintText" to raw.textHint,
                        ),
                    )
                }
            }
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
            val unions = DetectionPolicy.groupHintBoxes(
                hints.map { it.first },
                observer = hintGroupObserver(trace, pageNumber, candidateTraceId),
            )
            val byUnion = unions.map { union ->
                union to hints.filter { it.first.coverageBy(union) >= 0.9f }
            }
            trace.event(
                pageNumber, "lobe_split_input", traceId = candidateTraceId,
                fields = mapOf(
                    "candidateId" to candidate.id, "candidateBox" to candidate.box,
                    "unionCount" to unions.size,
                    "unions" to unions,
                    "hints" to hints.map { it.first },
                ),
            )
            if (byUnion.size >= 2) {
                val subs = byUnion.map { (union, _) -> candidate.copy(box = tightBox(union, candidate.box)) }
                subs.forEachIndexed { index, sub -> hintsByExpandedBox[sub.box] = byUnion[index].second }
                expanded += subs
                lobeParents += candidate to subs
                trace.event(
                    pageNumber, "lobe_split_output", traceId = candidateTraceId,
                    fields = mapOf(
                        "candidateId" to candidate.id,
                        "lobes" to subs.mapIndexed { index, sub ->
                            mapOf("box" to sub.box, "hints" to byUnion[index].second.map { it.first })
                        },
                        "decision" to "multi_lobe",
                    ),
                )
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
                trace.event(
                    pageNumber, "lobe_split_output", traceId = candidateTraceId,
                    fields = mapOf(
                        "candidateId" to candidate.id,
                        "tightBox" to tight,
                        "unionAreaRatio" to (union.area.toFloat() / candidate.box.area.coerceAtLeast(1).toFloat()),
                        "decision" to if (tight == candidate.box) "keep_parent" else "tighten",
                    ),
                )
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
                    trace = trace,
                    pageNumber = pageNumber,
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

        val rightToLeft = runCatching { detectionSettings.readingDirectionRtlNow() }.getOrDefault(false)
        val combined = DetectionPostProcessor.assignReadingOrder(
            ocrResults + manualPreserved,
            rightToLeft = rightToLeft,
        )
        val entities = combined.map { DetectedBubbleEntity.fromDomain(it) }
        bubbleDao.deleteAutoByPage(pagePath)
        if (entities.isNotEmpty()) bubbleDao.insertAll(entities)
        trace.event(
            pageNumber,
            "page_end",
            fields = mapOf(
                "bubbleCount" to combined.size,
                "bubbles" to combined.map { bubble ->
                    mapOf(
                        "id" to bubble.id,
                        "box" to bubble.box,
                        "type" to bubble.type.name,
                        "effectiveType" to bubble.effectiveType.name,
                        "source" to bubble.detectionSource.name,
                        "score" to bubble.score,
                        "isIgnored" to bubble.isIgnored,
                        "readingOrder" to bubble.readingOrder,
                        "ocrText" to bubble.ocrText,
                        "ocrRawText" to bubble.ocrRawText,
                    )
                },
            ),
        )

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

    /**
     * Koharu köprüsü başarılı olduğunda sayfayı tamamlar: temiz sayfayı önbelleğe
     * yazar, dönen kutuları sayfa boyutuna ölçekler, manuel/yoksayılan kutulara
     * saygı gösterir, okuma sırasını atar ve DB'ye yazar.
     */
    private suspend fun finishFromKoharu(
        response: KoharuPageResponse,
        chapterId: Long?,
        pagePath: String,
        pageIndex: Int,
        pageWidth: Int,
        pageHeight: Int,
        manualPreserved: List<DetectedBubble>,
        ignoredExisting: List<DetectedBubble>,
        startedAt: Long,
        trace: TraceSession,
        pageNumber: Int,
    ): PageAnalysisResult {
        val cleanBytes = response.inpaintedImageBase64?.let { encoded ->
            runCatching {
                android.util.Base64.decode(encoded, android.util.Base64.DEFAULT)
            }.getOrNull()
        }
        val renderedBytes = response.renderedImageBase64?.let { encoded ->
            runCatching {
                android.util.Base64.decode(encoded, android.util.Base64.DEFAULT)
            }.getOrNull()
        }
        when {
            response.isFullRendered && renderedBytes != null ->
                koharuCleanPageCache.putFullRendered(pagePath, renderedBytes)
            cleanBytes != null -> koharuCleanPageCache.put(pagePath, cleanBytes)
        }

        val scaleX = if (response.width > 0) pageWidth.toFloat() / response.width else 1f
        val scaleY = if (response.height > 0) pageHeight.toFloat() / response.height else 1f
        val bubbles = response.bubbles.mapNotNull { item ->
            val rawText = item.text.trim()
            val cleaned = OcrTextCleaner.clean(rawText)
            if (cleaned.isBlank() || DetectionPolicy.isPunctuationOnly(cleaned) ||
                DetectionPolicy.isGarbageOcrText(cleaned)
            ) {
                return@mapNotNull null
            }
            val box = com.example.panelceviri.domain.analysis.BubbleBox.of(
                (item.left * scaleX).toInt(),
                (item.top * scaleY).toInt(),
                (item.right * scaleX).toInt(),
                (item.bottom * scaleY).toInt(),
            ).clampTo(pageWidth, pageHeight)
            if (box.width <= 1 || box.height <= 1) return@mapNotNull null
            if (manualPreserved.any { it.box.intersectionOverSmallerArea(box) >= MANUAL_OVERLAP_IOA }) {
                return@mapNotNull null
            }
            val ignored = ignoredExisting.firstOrNull {
                it.box.intersectionOverSmallerArea(box) >= MANUAL_OVERLAP_IOA
            }
            DetectedBubble(
                id = BubbleId.stableId(pagePath, box),
                chapterId = chapterId,
                pagePath = pagePath,
                pageIndex = pageIndex,
                box = box,
                type = if (item.isSfx) BubbleType.SFX else BubbleType.BUBBLE,
                detectionSource = DetectionSource.ONNX,
                score = 0.99f,
                ocrText = cleaned,
                ocrRawText = rawText,
                ocrConfidence = 0.95f,
                translatedText = item.translatedText?.trim()?.takeIf { it.isNotEmpty() },
                maxLineHeightPx = estimateKoharuLineHeight(box.height, cleaned),
                hasBubbleRegion = !item.isSfx,
                isIgnored = ignored != null,
                touchesTop = box.top <= EDGE_TOLERANCE_PX,
                touchesBottom = box.bottom >= pageHeight - EDGE_TOLERANCE_PX,
            ).let { bubble ->
                if (ignored == null) {
                    bubble
                } else {
                    bubble.copy(
                        ocrText = ignored.ocrText ?: bubble.ocrText,
                        ocrRawText = ignored.ocrRawText ?: bubble.ocrRawText,
                        ocrConfidence = ignored.ocrConfidence ?: bubble.ocrConfidence,
                    )
                }
            }
        }
        val rightToLeft = runCatching { detectionSettings.readingDirectionRtlNow() }
            .getOrDefault(false)
        val ordered = DetectionPostProcessor.assignReadingOrder(
            bubbles + manualPreserved,
            rightToLeft = rightToLeft,
        )
        val entities = ordered.map { DetectedBubbleEntity.fromDomain(it) }
        bubbleDao.deleteAutoByPage(pagePath)
        if (entities.isNotEmpty()) bubbleDao.insertAll(entities)
        trace.event(
            pageNumber,
            "koharu_bridge_result",
            fields = mapOf(
                "bubbles" to bubbles.size,
                "durationMs" to response.durationMs,
                "pageSize" to "${response.width}x${response.height}",
                "cleanCached" to (cleanBytes != null),
                "rightToLeft" to rightToLeft,
            ),
        )
        return PageAnalysisResult(
            chapterId = chapterId,
            pagePath = pagePath,
            pageIndex = pageIndex,
            detectorName = KOHARU_BRIDGE_DETECTOR_NAME,
            durationMs = System.currentTimeMillis() - startedAt,
            bubbles = ordered.sortedBy { it.readingOrder },
            diagnosticSummary = "",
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
        trace: TraceSession = TraceSession.NOOP,
        pageNumber: Int = 0,
    ): DetectedBubble? {
        val traceId = if (trace.enabled) {
            trace.traceId(pageNumber, BubbleId.stableId(pagePath, candidate.box))
        } else {
            ""
        }
        fun traceEvent(type: String, fields: Map<String, Any?>) {
            if (trace.enabled) trace.event(pageNumber, type, traceId = traceId, fields = fields)
        }
        traceEvent(
            "ocr_candidate_input",
            mapOf(
                "bubbleId" to candidate.id,
                "box" to candidate.box,
                "type" to candidate.type.name,
                "effectiveType" to candidate.effectiveType.name,
                "detectionSource" to candidate.detectionSource.name,
                "score" to candidate.score,
                "touchesTop" to candidate.touchesTop,
                "touchesBottom" to candidate.touchesBottom,
                "touchesInternalEdge" to candidate.touchesInternalEdge,
                "hasBubbleRegion" to candidate.hasBubbleRegion,
                "hintText" to hint?.textHint,
                "hintBox" to hint?.box,
                "insideHints" to insideHints.map { it.first },
            ),
        )
        var rawText: String
        val confidence: Float?
        var maxAngle = maxOf(
            hint?.maxLineAngleDeg ?: 0f,
            insideHints.maxOfOrNull { it.second.maxLineAngleDeg } ?: 0f,
        )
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
            kotlin.math.abs(maxAngle) < TextSkewEstimator.MIN_ANGLE_DEG &&
            candidate.detectionSource != DetectionSource.ONNX &&
            candidate.detectionSource != DetectionSource.ONNX_TEXT
        ) {
            rawText = hint.textHint
            confidence = null
            regionPoints = null
            traceEvent(
                "ocr_path",
                mapOf(
                    "path" to "fast_hint",
                    "hintText" to hint.textHint,
                    "reason" to "fallback_hint_without_digit_suspicion",
                    "padding" to null,
                    "cropSize" to null,
                ),
            )
        } else {
            val ocrPadding = if (candidate.detectionSource == DetectionSource.ONNX_TEXT ||
                candidate.detectionSource == DetectionSource.ONNX
            ) {
                0.03f
            } else {
                BubbleLeakGuard.PADDING_FRACTION
            }
            val padded = BubbleLeakGuard.clampPaddingAgainstNeighbors(
                candidate.box, allBoxes, pageWidth, pageHeight, paddingFraction = ocrPadding,
            )
            traceEvent(
                "ocr_path",
                mapOf(
                    "path" to "crop",
                    "padding" to ocrPadding,
                    "paddedBox" to padded,
                    "reason" to when {
                        hint?.textHint == null -> "no_hint_text"
                        hintSuspicious -> "hint_digit_suspicious"
                        else -> "onnx_source"
                    },
                ),
            )
            // Ham aday kırpımı ve padding'li kırpım (yalnız detaylı sayfalarda dosyaya yazılır).
            if (trace.enabled && trace.isDetailed(pageNumber)) {
                sliceProcessor.crop(pagePath, candidate.box)?.let { rawCrop ->
                    try {
                        trace.saveBitmap(pageNumber, traceId, "raw_crop", rawCrop)
                    } finally {
                        recycleOwned(rawCrop)
                    }
                }
            }
            val crop = sliceProcessor.crop(pagePath, padded) ?: Bitmap.createBitmap(
                padded.width.coerceAtLeast(32),
                padded.height.coerceAtLeast(32),
                Bitmap.Config.ARGB_8888,
            )
            traceEvent(
                "ocr_crop",
                mapOf(
                    "cropWidth" to crop.width,
                    "cropHeight" to crop.height,
                    "paddedWidth" to padded.width,
                    "paddedHeight" to padded.height,
                ),
            )
            trace.saveBitmap(pageNumber, traceId, "padded", crop)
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

                // Baberu açı döndürmez: ipucu açısı yoksa bağlı bileşen PCA ile eğim tahmin et.
                if (kotlin.math.abs(maxAngle) < 8f &&
                    localBox.width >= TextSkewEstimator.MIN_BOX_WIDTH &&
                    localBox.height >= TextSkewEstimator.MIN_BOX_HEIGHT
                ) {
                    val estimated = runCatching {
                        val cropPixels = IntArray(crop.width * crop.height)
                        crop.getPixels(cropPixels, 0, crop.width, 0, 0, crop.width, crop.height)
                        TextSkewEstimator.estimateAngleDeg(cropPixels, crop.width, crop.height, localBox)
                    }.getOrDefault(0f)
                    traceEvent(
                        "ocr_skew_estimated",
                        mapOf("angleDeg" to estimated, "threshold" to TextSkewEstimator.MIN_ANGLE_DEG),
                    )
                    if (kotlin.math.abs(estimated) >= TextSkewEstimator.MIN_ANGLE_DEG) {
                        maxAngle = estimated
                    }
                }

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
                        val neighborIou = candidate.box.iouWith(neighbor)
                        val neighborIoa = candidate.box.intersectionOverSmallerArea(neighbor)
                        if (neighborIou >= 0.50f || neighborIoa >= 0.70f) {
                            traceEvent(
                                "neighbor_mask",
                                mapOf(
                                    "neighbor" to neighbor,
                                    "iou" to neighborIou,
                                    "ioa" to neighborIoa,
                                    "applied" to false,
                                    "reason" to "iou_050_or_ioa_070_exempt",
                                ),
                            )
                            continue
                        }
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
                        if (interR <= interL || interB <= interT) {
                            traceEvent(
                                "neighbor_mask",
                                mapOf(
                                    "neighbor" to neighbor,
                                    "iou" to neighborIou,
                                    "ioa" to neighborIoa,
                                    "applied" to false,
                                    "reason" to "no_padded_intersection",
                                ),
                            )
                            continue
                        }
                        // Dikey üst-yay çakışması: komşu, aday genişliğinin %70+'ını
                        // yatayda kaplıyorsa bu ayrı bir sütun değil, üstteki yaydır;
                        // maskeleme adayın tepesini keser (I DIDN'T MEAN → LVIWNVIEAN).
                        val horizontalShare = (interR - interL).toFloat() /
                            candidate.box.width.coerceAtLeast(1)
                        if (horizontalShare >= 0.70f) {
                            traceEvent(
                                "neighbor_mask",
                                mapOf(
                                    "neighbor" to neighbor,
                                    "iou" to neighborIou,
                                    "ioa" to neighborIoa,
                                    "applied" to false,
                                    "reason" to "vertical_arc_overlap_ge_70",
                                    "horizontalShare" to horizontalShare,
                                ),
                            )
                            continue
                        }
                        val originalOverlap = candidate.box.intersectionAreaWith(neighbor) > 0L
                        val interArea = (interR - interL).toFloat() * (interB - interT).toFloat()
                        val neighArea = neighbor.area.coerceAtLeast(1).toFloat()
                        var applied = false
                        var skipReason: String? = null
                        if (!originalOverlap || interArea / neighArea > interArea / candArea) {
                            val cx0 = ((interL - padded.left) * scaleX).toInt().coerceIn(0, crop.width)
                            val cy0 = ((interT - padded.top) * scaleY).toInt().coerceIn(0, crop.height)
                            val cx1 = ((interR - padded.left) * scaleX).toInt().coerceIn(0, crop.width)
                            val cy1 = ((interB - padded.top) * scaleY).toInt().coerceIn(0, crop.height)
                            if (cx1 > cx0 && cy1 > cy0) {
                                val c = maskCanvas ?: Canvas(crop).also { maskCanvas = it }
                                c.drawRect(cx0.toFloat(), cy0.toFloat(), cx1.toFloat(), cy1.toFloat(), whitePaint)
                                applied = true
                            } else {
                                skipReason = "empty_local_rect"
                            }
                        } else {
                            skipReason = "neighbor_share_not_larger"
                        }
                        traceEvent(
                            "neighbor_mask",
                            mapOf(
                                "neighbor" to neighbor,
                                "iou" to neighborIou,
                                "ioa" to neighborIoa,
                                "originalOverlap" to originalOverlap,
                                "applied" to applied,
                                "reason" to skipReason,
                                "intersectionPx" to (interR - interL) * (interB - interT),
                            ),
                        )
                    }
                }
                trace.saveBitmap(pageNumber, traceId, "neighbor_masked", crop)

                // Kenar maskesi izole: hata OCR'ı engellemez. Maske yalnız hedef
                // dikdörtgeninin DIŞINDA boyanır; kenara değen harf silinmez.
                runCatching { BubbleLeakGuard.maskEdgeDarkContours(crop, protect = localBox) }
                    .onFailure { throwable ->
                        if (throwable is CancellationException) throw throwable
                        Log.w(TAG, "Kenar maskesi atlandı (kırpım OCR'ı engellenmez)", throwable)
                    }
                plainCopy = copyBitmapSafe(crop)
                trace.saveBitmap(pageNumber, traceId, "plain_copy", crop)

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
                    traceEvent(
                        "region_expand",
                        mapOf(
                            "attempted" to true,
                            "regionFound" to (region != null),
                            "hasWhiteOutline" to region?.hasWhiteOutline,
                            "pointCount" to region?.points?.size,
                            "reason" to if (region == null) "contour_rejected_or_edge" else null,
                        ),
                    )
                } else {
                    traceEvent(
                        "region_expand",
                        mapOf("attempted" to false, "reason" to "not_bubble_type",
                            "effectiveType" to candidate.effectiveType.name),
                    )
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
                        .also { masked ->
                            traceEvent(
                                "contour_mask",
                                mapOf("applied" to true, "sameBitmap" to (masked === crop)),
                            )
                            trace.saveBitmap(pageNumber, traceId, "contour_masked", masked)
                        }
                } else {
                    traceEvent(
                        "contour_mask",
                        mapOf("applied" to false, "reason" to "no_region_points"),
                    )
                    crop
                }
                try {
                    // Recycle edilmiş bitmap ML Kit'e gidemez; güvenli kopya alınır.
                    val safeOcrBitmap = if (ocrBitmap.isRecycled) copyBitmapSafe(ocrBitmap) else ocrBitmap
                    trace.saveBitmap(pageNumber, traceId, "final_to_mlkit", safeOcrBitmap)
                    var result = ocrEngine.recognize(safeOcrBitmap, sourceLang)
                    traceEvent(
                        "ocr_first_pass",
                        mapOf(
                            "text" to result.text,
                            "confidence" to result.confidence,
                            "lowConfidence" to result.isLowConfidence,
                            "effectivelyEmpty" to result.isEffectivelyEmpty,
                            "script" to result.script,
                            "ocrEngine" to result.engine,
                            "maxLineAngleDeg" to result.maxLineAngleDeg,
                            "maxLineHeightPx" to result.maxLineHeightPx,
                        ),
                    )
                    if ((OcrSecondPassSelector.needsSecondPass(result) || hintSuspicious) && withinBudget) {
                        result = secondPass(safeOcrBitmap, sourceLang, result, trace, traceId, pageNumber)
                        traceEvent(
                            "ocr_second_pass_selected",
                            mapOf("text" to result.text, "confidence" to result.confidence, "script" to result.script),
                        )
                    } else {
                        traceEvent(
                            "ocr_second_pass_skipped",
                            mapOf(
                                "needsSecondPass" to OcrSecondPassSelector.needsSecondPass(result),
                                "hintSuspicious" to hintSuspicious,
                                "withinBudget" to withinBudget,
                            ),
                        )
                    }
                    // Kontur maskesi metni yuttuysa maskesiz düz kırpımda tek hızlı
                    // yedek geçiş (bütçeye takılmaz). Düşük güvende çalışmaz: sızmış
                    // komşu metni temiz kontur sonucunu ezmesin.
                    if (result.isEffectivelyEmpty) {
                        plainCopy?.takeIf { !it.isRecycled }?.let { plain ->
                            trace.saveBitmap(pageNumber, traceId, "empty_fallback_plain", plain)
                            var fallback = ocrEngine.recognize(plain, sourceLang)
                            if (fallback.isEffectivelyEmpty) {
                                val paddedPlain = OcrVariants.paddedWhite(plain, 24)
                                try {
                                    trace.saveBitmap(pageNumber, traceId, "empty_fallback_padded", paddedPlain)
                                    val paddedResult = ocrEngine.recognize(paddedPlain, sourceLang)
                                    fallback = OcrSecondPassSelector.chooseBest(listOf(fallback, paddedResult))
                                        ?: fallback
                                } finally {
                                    recycleOwned(paddedPlain)
                                }
                            }
                            if (fallback.isEffectivelyEmpty && withinBudget) {
                                fallback = secondPass(plain, sourceLang, fallback, trace, traceId, pageNumber)
                            }
                            result = OcrSecondPassSelector.chooseBest(listOf(result, fallback)) ?: result
                            traceEvent(
                                "ocr_empty_fallback_selected",
                                mapOf(
                                    "fallbackText" to fallback.text,
                                    "fallbackConfidence" to fallback.confidence,
                                    "chosenText" to result.text,
                                    "chosenConfidence" to result.confidence,
                                ),
                            )
                        }
                    }
                    // Eğik yazı (kartvizit/tabela): -açı kadar döndürüp tekrar oku.
                    // Açı sonuçtan (Baberu/ML Kit) veya ipucu/tahminden gelebilir.
                    val deskewAngle = if (kotlin.math.abs(result.maxLineAngleDeg) >= TextSkewEstimator.MIN_ANGLE_DEG) {
                        result.maxLineAngleDeg
                    } else {
                        maxAngle
                    }
                    if (kotlin.math.abs(deskewAngle) >= TextSkewEstimator.MIN_ANGLE_DEG && withinBudget) {
                        val deskewSource = plainCopy?.takeIf { !it.isRecycled } ?: safeOcrBitmap
                        val deskewed = recognizeDeskewed(
                            deskewSource, sourceLang, deskewAngle, trace, traceId, pageNumber,
                        )
                        if (deskewed != null) {
                            val before = result
                            val best = OcrSecondPassSelector.chooseBest(listOf(result, deskewed)) ?: result
                            // Düzleştirilmiş okuma çöp değilse ve makul puan aldıysa onu tercih et.
                            val preferDeskew = !deskewed.text.isBlank() &&
                                OcrSecondPassSelector.score(deskewed) >=
                                OcrSecondPassSelector.score(best) * 0.85f
                            result = if (preferDeskew) deskewed else best
                            traceEvent(
                                "ocr_deskew_selected",
                                mapOf(
                                    "angleDeg" to deskewAngle,
                                    "deskewedText" to deskewed.text,
                                    "deskewedConfidence" to deskewed.confidence,
                                    "chosenText" to result.text,
                                    "chosenConfidence" to result.confidence,
                                ),
                            )
                        }
                    } else {
                        traceEvent(
                            "ocr_deskew_skipped",
                            mapOf(
                                "angleDeg" to deskewAngle,
                                "withinBudget" to withinBudget,
                                "reason" to if (withinBudget) "angle_below_10" else "budget",
                            ),
                        )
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
        traceEvent(
            "ocr_text_cleaned",
            mapOf(
                "rawText" to rawText,
                "cleaned" to cleaned,
                "changed" to (cleaned != rawText),
                "rawLength" to rawText.length,
                "cleanedLength" to cleaned.length,
            ),
        )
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
            val plausible = DetectionPolicy.isRescueTextPlausible(hintCleaned, sourceLang)
            traceEvent(
                "ocr_hint_rescue",
                mapOf(
                    "hintCount" to insideHints.size,
                    "dedupedCount" to dedupedHints.size,
                    "hintText" to hintText,
                    "hintCleaned" to hintCleaned,
                    "plausible" to plausible,
                    "used" to plausible,
                ),
            )
            if (plausible) {
                cleaned = hintCleaned
                rawText = hintText
                maxAngle = maxOf(maxAngle, dedupedHints.maxOfOrNull { it.second.maxLineAngleDeg } ?: 0f)
                maxLineHeight = maxOf(maxLineHeight, dedupedHints.maxOfOrNull { it.second.maxLineHeightPx } ?: 0)
            }
        }
        if (candidate.detectionSource == DetectionSource.MLKIT_RESCUE &&
            !DetectionPolicy.isRescueTextPlausible(cleaned, sourceLang)
        ) {
            traceEvent("candidate_rejected", mapOf("reason" to "rescue_text_implausible", "cleaned" to cleaned))
            return null
        }
        // Metinsiz (boş dilim kenarı şeritleri dahil) veya yalnızca noktalama/tepki
        // ("...", "...?", "!!") içeren otomatik kutular elenir; manuel kutular korunur.
        // Sayfa sınırındaki güçlü BUBBLE yarımı metinsiz de tutulur: stitchChapter
        // birleşim şeridinde bütün okur, hiçbir dikişe girmezse temizlenir.
        if (!candidate.isManual) {
            if (DetectionPolicy.isPunctuationOnly(cleaned)) {
                traceEvent("candidate_rejected", mapOf("reason" to "punctuation_only", "cleaned" to cleaned))
                return null
            }
            if (DetectionPolicy.isGarbageOcrText(cleaned)) {
                traceEvent("candidate_rejected", mapOf("reason" to "garbage_ocr_text", "cleaned" to cleaned))
                return null
            }
            if (cleaned.isBlank()) {
                val edgeHalfBubble = (candidate.touchesTop || candidate.touchesBottom) &&
                    candidate.effectiveType == BubbleType.BUBBLE &&
                    candidate.score >= DetectionPolicy.PRIMARY_CONFIDENCE
                traceEvent(
                    "candidate_blank",
                    mapOf(
                        "keptAsEdgeHalfBubble" to edgeHalfBubble,
                        "touchesTop" to candidate.touchesTop,
                        "touchesBottom" to candidate.touchesBottom,
                        "effectiveType" to candidate.effectiveType.name,
                        "score" to candidate.score,
                    ),
                )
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
        traceEvent(
            "sfx_classify",
            mapOf(
                "inputType" to candidate.effectiveType.name,
                "finalType" to finalType.name,
                "regionPresent" to regionPresent,
                "enclosedByBubble" to enclosedByBubble,
                "sfxCandidate" to sfxCandidate,
                "maxAngle" to maxAngle,
                "maxLineHeight" to maxLineHeight,
                "text" to cleaned,
            ),
        )

        // Arka plan filtresi: ipucu varlığı tek başına "bölge kanıtı" değildir;
        // yalnız gerçek kontur doğrulaması (adayın kendi bölgesi veya genişletme
        // başarısı) muaf tutar. Tabela/kartvizit metni ipucuyla da elenir.
        // İstatistikler eşleşen ipucundan, yoksa iç ipuçlarının en doygunundan alınır.
        val contourVerified = candidate.hasBubbleRegion || regionPoints != null
        val statsHint = hint ?: insideHints
            .maxByOrNull { it.second.fgSaturation ?: 0f }?.second

        val contactPrint = !candidate.isManual && OcrTextCleaner.containsContactPrint(rawText)
        val storedType = when {
            finalType == BubbleType.SFX -> BubbleType.SFX
            contactPrint -> BubbleType.FREE_TEXT
            else -> candidate.type
        }
        var bgByHint = false
        var bgByCrop = false
        val bgIgnored = run {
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
                isBubbleClass = candidate.effectiveType == BubbleType.BUBBLE,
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
            bgByHint = byHint
            bgByCrop = byCrop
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
        }
        val finalIgnored = candidate.isIgnored || bgIgnored
        traceEvent(
            "candidate_output",
            mapOf(
                "firstType" to candidate.type.name,
                "effectiveTypeBefore" to candidate.effectiveType.name,
                "finalType" to finalType.name,
                "storedType" to storedType.name,
                "contactPrint" to contactPrint,
                "contourVerified" to contourVerified,
                "statsSource" to when {
                    hint != null -> "hint"
                    statsHint != null -> "inside_hint"
                    else -> "crop"
                },
                "bgByHint" to bgByHint,
                "bgByCrop" to bgByCrop,
                "bgIgnored" to bgIgnored,
                "candidateWasIgnored" to candidate.isIgnored,
                "finalIgnored" to finalIgnored,
                "ignoreReason" to when {
                    candidate.isIgnored -> "previous_stage"
                    bgIgnored -> "background_decorative_text"
                    else -> null
                },
                "lowConfidence" to lowConfidence,
                "confidence" to confidence,
                "ocrText" to cleaned,
                "ocrRawText" to rawText,
                "regionPointsCount" to regionPoints?.size,
            ),
        )
        return candidate.copy(
            id = BubbleId.stableId(pagePath, candidate.box),
            type = storedType,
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
            isIgnored = finalIgnored,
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

    /** Kenar halkası örneklerinin medyan parlaklıktaki rengi (dönme dolgusu). */
    private fun dominantEdgeColor(source: Bitmap): Int {
        val samples = ArrayList<Int>()
        val stepX = maxOf(1, source.width / 24)
        val stepY = maxOf(1, source.height / 24)
        for (x in 0 until source.width step stepX) {
            samples += source.getPixel(x, 0)
            samples += source.getPixel(x, source.height - 1)
        }
        for (y in 0 until source.height step stepY) {
            samples += source.getPixel(0, y)
            samples += source.getPixel(source.width - 1, y)
        }
        if (samples.isEmpty()) return Color.WHITE
        return samples.sortedBy { MlKitBlockDetector.luminanceOf(it) }[samples.size / 2]
    }

    /** Eğik metni -açı kadar döndürüp OCR dener; geçici bitmap bırakılır. */
    private suspend fun recognizeDeskewed(
        source: Bitmap,
        sourceLang: SourceLang,
        angleDeg: Float,
        trace: TraceSession = TraceSession.NOOP,
        traceId: String = "",
        pageNumber: Int = 0,
    ): OcrResult? {
        // Kenar halkası medyan rengi zemin: dönme köşeleri beyaz değil zeminle dolsun.
        val edgeColor = runCatching { dominantEdgeColor(source) }.getOrDefault(Color.WHITE)
        val rotated = runCatching {
            val radians = Math.toRadians(-angleDeg.toDouble())
            val c = kotlin.math.abs(kotlin.math.cos(radians)).toFloat()
            val s = kotlin.math.abs(kotlin.math.sin(radians)).toFloat()
            val outW = kotlin.math.ceil(source.width * c + source.height * s).toInt().coerceAtLeast(1)
            val outH = kotlin.math.ceil(source.width * s + source.height * c).toInt().coerceAtLeast(1)
            val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawColor(edgeColor)
            val matrix = android.graphics.Matrix().apply {
                postRotate(-angleDeg)
                postTranslate((outW - source.width) / 2f, (outH - source.height) / 2f)
            }
            canvas.drawBitmap(source, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
            out
        }.getOrNull() ?: return null
        return try {
            trace.saveBitmap(pageNumber, traceId, "deskew_rotated", rotated)
            val result = ocrEngine.recognize(rotated, sourceLang)
            trace.event(
                pageNumber, "ocr_deskew_variant", traceId = traceId,
                fields = mapOf(
                    "angleDeg" to angleDeg,
                    "text" to result.text,
                    "confidence" to result.confidence,
                    "script" to result.script,
                ),
            )
            result
        } finally {
            if (rotated !== source) recycleOwned(rotated)
        }
    }

    /** Beyaz padding + ikili eşik + invert varyantlarıyla ikinci geçiş OCR. */
    private suspend fun secondPass(
        source: Bitmap,
        sourceLang: SourceLang,
        first: OcrResult,
        trace: TraceSession = TraceSession.NOOP,
        traceId: String = "",
        pageNumber: Int = 0,
    ): OcrResult {
        val candidates = mutableListOf(first)
        val pad = (minOf(source.width, source.height) * 0.18f).toInt().coerceAtLeast(8)
        val padded = OcrVariants.paddedWhite(source, pad)
        val variants = mutableListOf<Bitmap>()
        val variantNames = mutableListOf<String>()
        try {
            variants += padded
            variantNames += "padded_white"
            variants += OcrVariants.binaryThreshold(padded)
            variantNames += "binary_threshold"
            variants += OcrVariants.inverted(variants[1])
            variantNames += "inverted"
            // #53: koyu kırpımda max(R,G,B) invert varyantı (koyu renkli harfler).
            if (OcrVariants.meanLuminance(source) < 140f) {
                variants += OcrVariants.invertedMaxChannel(padded)
                variantNames += "inverted_max_channel"
            }
            variants.forEachIndexed { index, variant ->
                val result = ocrEngine.recognize(variant, sourceLang)
                candidates += result
                trace.event(
                    pageNumber, "ocr_second_pass_variant", traceId = traceId,
                    fields = mapOf(
                        "variant" to variantNames[index],
                        "text" to result.text,
                        "confidence" to result.confidence,
                        "script" to result.script,
                        "score" to OcrSecondPassSelector.score(result),
                    ),
                )
                trace.saveBitmap(pageNumber, traceId, "variant_${variantNames[index]}", variant)
            }
        } finally {
            variants.forEach { recycleOwned(it) }
        }
        val chosen = OcrSecondPassSelector.chooseBest(candidates) ?: first
        trace.event(
            pageNumber, "ocr_second_pass_chosen", traceId = traceId,
            fields = mapOf(
                "chosenText" to chosen.text,
                "chosenConfidence" to chosen.confidence,
                "candidateCount" to candidates.size,
                "variants" to variantNames,
            ),
        )
        return chosen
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
        trace: TraceSession = TraceSession.NOOP,
        pageNumber: Int = 0,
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
                    trace.event(
                        pageNumber, "slice_merge",
                        traceId = candidate.traceIdFor(pageNumber),
                        fields = mapOf(
                            "candidateId" to candidate.id, "candidateBox" to candidate.box,
                            "againstId" to existing.id, "againstBox" to existing.box,
                            "iou" to iou, "ioa" to ioa, "sameType" to sameType,
                            "decision" to "merged", "reason" to "same_type_iou",
                            "matchedBySeam" to false,
                        ),
                    )
                    matchIndex = i
                    matchedBySeam = false
                    break
                }
                if (ioa >= 0.80f &&
                    (sameType || DetectionPolicy.priorityRank(existing) >= DetectionPolicy.priorityRank(candidate))
                ) {
                    trace.event(
                        pageNumber, "slice_merge",
                        traceId = candidate.traceIdFor(pageNumber),
                        fields = mapOf(
                            "candidateId" to candidate.id, "candidateBox" to candidate.box,
                            "againstId" to existing.id, "againstBox" to existing.box,
                            "iou" to iou, "ioa" to ioa, "sameType" to sameType,
                            "decision" to "merged", "reason" to "ioa_080",
                            "matchedBySeam" to false,
                        ),
                    )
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
                        trace.event(
                            pageNumber, "slice_merge",
                            traceId = candidate.traceIdFor(pageNumber),
                            fields = mapOf(
                                "candidateId" to candidate.id, "candidateBox" to candidate.box,
                                "againstId" to existing.id, "againstBox" to existing.box,
                                "iou" to iou, "ioa" to ioa, "sameType" to sameType,
                                "decision" to "merged", "reason" to "cross_seam_half",
                                "horizOverlap" to horizOverlap, "verticalGap" to verticalGap,
                                "matchedBySeam" to true,
                            ),
                        )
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
    suspend fun stitchChapter(
        chapterId: Long,
        pageHeights: Map<Int, Int>,
        trace: TraceSession = TraceSession.NOOP,
    ) {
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

        val candidates = BoundaryStitchScorer.findPairs(
            bubbles,
            pageHeights,
            observer = stitchObserver(trace),
        )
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
            val splitWeights = parts.map { it.box.area.toFloat().coerceAtLeast(1f) }
            trace.event(
                candidate.lower.pageIndex + 1,
                "stitch_pair_persist",
                fields = mapOf(
                    "groupId" to groupId,
                    "lowerId" to candidate.lower.id,
                    "upperId" to candidate.upper.id,
                    "lowerPage" to candidate.lower.pageIndex,
                    "upperPage" to candidate.upper.pageIndex,
                    "score" to candidate.score,
                    "lowerBox" to candidate.lower.box,
                    "upperBox" to candidate.upper.box,
                    "lowerExtendedBox" to lowerBox,
                    "upperExtendedBox" to upperBox,
                    "lowerPageHeight" to lowerHeight,
                    "upperPageHeight" to upperHeight,
                    "existingCombined" to existingCombined,
                    "stripOcrText" to stripText,
                    "rawCombined" to rawCombined,
                    "combinedOcrText" to OcrTextCleaner.clean(rawCombined),
                    "splitterWeights" to splitWeights,
                    "splitterParts" to BoundaryTextSplitter.split(rawCombined, splitWeights),
                ),
            )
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
            trace.event(
                0,
                "stitch_passive_ids",
                fields = mapOf("passiveIds" to passiveIds.toList()),
            )
            val byId = bubbles.associateBy { it.id }
            for (id in passiveIds) {
                val bubble = byId[id] ?: continue
                if (!bubble.isIgnored && !bubble.isManual) {
                    bubbleDao.update(DetectedBubbleEntity.fromDomain(bubble.copy(isIgnored = true)))
                }
            }
        }
        discoverSeamStripStitches(chapterId, trace)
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
    private suspend fun discoverSeamStripStitches(
        chapterId: Long,
        trace: TraceSession = TraceSession.NOOP,
    ) {
        if (!onnxDetector.isModelAvailable() || detectionSettings.useFallbackDetectorNow()) {
            trace.event(0, "seam_strip_skipped", fields = mapOf(
                "reason" to if (!onnxDetector.isModelAvailable()) "onnx_unavailable" else "fallback_forced",
            ))
            return
        }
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
                trace.event(
                    lowerPage.index + 1,
                    "seam_strip_pair",
                    fields = mapOf(
                        "lowerPage" to lowerPage.index,
                        "upperPage" to upperPage.index,
                        "lowerWidth" to lowerW, "lowerHeight" to lowerH,
                        "upperWidth" to upperW, "upperHeight" to upperH,
                        "lowerBand" to lowerBand, "upperBand" to upperBand,
                        "stripWidth" to seamStrip.width,
                        "stripHeight" to seamStrip.height,
                        "seamY" to seamY,
                    ),
                )
                val allRaws = onnxDetector.detect(seamStrip)
                val rawCrossers = allRaws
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
                trace.event(
                    lowerPage.index + 1,
                    "seam_strip_detections",
                    fields = mapOf(
                        "rawDetections" to allRaws.map { raw ->
                            mapOf(
                                "box" to raw.box,
                                "type" to raw.type.name,
                                "score" to raw.score,
                                "classIndex" to raw.onnxClassIndex,
                                "crossesSeam" to (raw.box.top < seamY - 8 && raw.box.bottom > seamY + 8),
                                "kept" to rawCrossers.contains(raw),
                            )
                        },
                    ),
                )
                val crossers = mutableListOf<RawDetection>()
                for (raw in rawCrossers) {
                    val duplicate = crossers.firstOrNull { kept -> kept.box.iouWith(raw.box) >= 0.50f }
                    if (duplicate == null) {
                        crossers += raw
                    } else {
                        trace.event(
                            lowerPage.index + 1,
                            "seam_strip_crosser_rejected",
                            fields = mapOf(
                                "box" to raw.box, "score" to raw.score,
                                "reason" to "iou_dup",
                                "againstBox" to duplicate.box,
                                "iou" to duplicate.box.iouWith(raw.box),
                            ),
                        )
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
                    ) {
                        trace.event(
                            lowerPage.index + 1, "seam_strip_crosser_rejected",
                            fields = mapOf(
                                "stripBox" to stripBox, "lowerBox" to lowerBox, "upperBox" to upperBox,
                                "reason" to "degenerate_boxes",
                            ),
                        )
                        continue
                    }
                    if (alreadyStitched(existingStitches, lowerPage.originalPath, lowerBox) ||
                        alreadyStitched(existingStitches, upperPage.originalPath, upperBox)
                    ) {
                        trace.event(
                            lowerPage.index + 1, "seam_strip_crosser_rejected",
                            fields = mapOf(
                                "stripBox" to stripBox, "lowerBox" to lowerBox, "upperBox" to upperBox,
                                "reason" to "already_stitched",
                            ),
                        )
                        continue
                    }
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
                        trace.saveBitmap(
                            lowerPage.index + 1,
                            "p${lowerPage.index + 1}-seam-${stripBox.left}-${stripBox.top}",
                            "seam_strip_ocr_crop",
                            ocrCrop,
                            force = true,
                        )
                        val ocr = ocrEngine.recognize(ocrCrop, sourceLang)
                        rawText = ocr.text
                        cleanedText = OcrTextCleaner.clean(rawText)
                    } finally {
                        if (ocrCrop !== seamStrip) recycleOwned(ocrCrop)
                    }
                    trace.event(
                        lowerPage.index + 1, "seam_strip_ocr",
                        fields = mapOf(
                            "stripBox" to stripBox,
                            "rawText" to rawText,
                            "cleanedText" to cleanedText,
                            "acceptedAfterOcr" to !(cleanedText.isBlank() || DetectionPolicy.isPunctuationOnly(cleanedText)),
                        ),
                    )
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
                    if (existing) {
                        trace.event(
                            lowerPage.index + 1, "seam_strip_crosser_rejected",
                            fields = mapOf(
                                "reason" to "part_already_in_stitch",
                                "lowerBubbleId" to lowerBubble.id,
                                "upperBubbleId" to upperBubble.id,
                            ),
                        )
                        continue
                    }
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
                    trace.event(
                        lowerPage.index + 1, "seam_strip_stitch_persisted",
                        fields = mapOf(
                            "groupId" to stitchGroupId(lowerBubble.id, upperBubble.id),
                            "lowerBubbleId" to lowerBubble.id,
                            "upperBubbleId" to upperBubble.id,
                            "lowerBox" to lowerBox,
                            "upperBox" to upperBox,
                            "rawText" to rawText,
                            "cleanedText" to cleanedText,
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

    private fun DetectedBubble.traceIdFor(pageNumber: Int): String =
        "p$pageNumber-" + (id.ifBlank { BubbleId.stableId(pagePath, box) }).take(10)

    /** DetectionPostProcessor kararlarını JSONL'e çeviren salt-okuma adaptörü. */
    private fun detectionObserver(
        trace: TraceSession,
        pageNumber: Int,
    ): DetectionPostProcessor.StageTraceObserver? {
        if (!trace.enabled) return null
        return DetectionPostProcessor.StageTraceObserver { st ->
            trace.event(
                pageNumber,
                "detection_${st.stage}",
                traceId = st.candidateId.takeIf { it.isNotBlank() }?.let { "p$pageNumber-$it" },
                fields = mapOf(
                    "action" to st.action,
                    "candidateId" to st.candidateId,
                    "candidateBox" to st.candidateBox,
                    "againstId" to st.againstId,
                    "againstBox" to st.againstBox,
                    "iou" to st.iou,
                    "ioa" to st.ioa,
                    "candidatePriority" to st.candidatePriority,
                    "againstPriority" to st.againstPriority,
                    "reason" to st.reason,
                    "extra" to st.extra,
                ),
            )
        }
    }

    /** groupHintBoxes kararlarını JSONL'e çeviren salt-okuma adaptörü. */
    private fun hintGroupObserver(
        trace: TraceSession,
        pageNumber: Int,
        traceId: String,
    ): DetectionPolicy.HintGroupObserver? {
        if (!trace.enabled) return null
        return object : DetectionPolicy.HintGroupObserver {
            override fun onMerge(merge: DetectionPolicy.HintMerge) {
                trace.event(
                    pageNumber,
                    "hint_group_merge",
                    traceId = traceId,
                    fields = mapOf(
                        "incoming" to merge.incoming,
                        "current" to merge.current,
                        "gap" to merge.gap,
                        "threshold" to merge.threshold,
                        "horizontalOverlap" to merge.horizontalOverlap,
                        "horizontallyAligned" to merge.horizontallyAligned,
                        "merged" to merge.merged,
                    ),
                )
            }

            override fun onGroups(
                input: List<com.example.panelceviri.domain.analysis.BubbleBox>,
                output: List<com.example.panelceviri.domain.analysis.BubbleBox>,
            ) {
                trace.event(
                    pageNumber,
                    "hint_group_output",
                    traceId = traceId,
                    fields = mapOf("input" to input, "output" to output),
                )
            }
        }
    }

    /** BoundaryStitchScorer kapı sonuçlarını JSONL'e çeviren salt-okuma adaptörü. */
    private fun stitchObserver(trace: TraceSession): BoundaryStitchScorer.StitchTraceObserver? {
        if (!trace.enabled) return null
        return BoundaryStitchScorer.StitchTraceObserver { st ->
            trace.event(
                pageNumber = if (st.lowerPage >= 0) st.lowerPage + 1 else 0,
                type = "stitch_${st.stage}",
                fields = mapOf(
                    "lowerId" to st.lowerId,
                    "upperId" to st.upperId,
                    "lowerPage" to st.lowerPage,
                    "upperPage" to st.upperPage,
                    "gate" to st.gate,
                    "passed" to st.passed,
                    "score" to st.score,
                    "detail" to st.detail,
                ),
            )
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
         *
         * `Bitmap.createBitmap(source)` immutable kaynakta kaynağın KENDİSİNİ
         * döndürebilir; bu yüzden her zaman bağımsız ve mutable bir kopya üretilir.
         */
        internal fun copyBitmapSafe(source: Bitmap): Bitmap {
            if (source.isRecycled) {
                return Bitmap.createBitmap(
                    source.width.coerceAtLeast(32),
                    source.height.coerceAtLeast(32),
                    Bitmap.Config.ARGB_8888,
                )
            }
            return source.copy(Bitmap.Config.ARGB_8888, true)
                ?: Bitmap.createBitmap(
                    source.width.coerceAtLeast(1),
                    source.height.coerceAtLeast(1),
                    Bitmap.Config.ARGB_8888,
                )
        }
    }
}
