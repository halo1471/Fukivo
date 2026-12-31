package com.fukivo.app.ui.library

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fukivo.app.R
import com.fukivo.app.ui.locale.AppLocaleManager
import dagger.hilt.android.qualifiers.ApplicationContext
import com.fukivo.app.domain.library.InvalidMoveException
import com.fukivo.app.extension.ExtensionManager
import com.fukivo.app.domain.library.LibraryTree
import com.fukivo.app.domain.repository.LibraryRepository
import com.fukivo.app.data.analysis.ChapterWorkEngine
import com.fukivo.app.data.analysis.ChapterWorkSlot
import com.fukivo.app.data.analysis.DetectionSettingsStore
import com.fukivo.app.data.analysis.KoharuBridgeClient
import com.fukivo.app.data.analysis.KoharuHealthResult
import com.fukivo.app.data.analysis.KoharuOperationResult
import com.fukivo.app.data.analysis.KoharuProgress
import com.fukivo.app.data.analysis.LocalStageProgressStore
import com.fukivo.app.data.analysis.TranslationQueueMode
import com.fukivo.app.data.analysis.paused
import com.fukivo.app.data.analysis.resumed
import com.fukivo.app.data.analysis.switchChapterWork
import com.fukivo.app.domain.model.Chapter
import com.fukivo.app.domain.model.ChapterStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class LibraryViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: LibraryRepository,
    private val extensionManager: ExtensionManager,
    private val translationQueue: com.fukivo.app.data.analysis.ChapterTranslationQueue,
    private val analysisRepository: com.fukivo.app.data.analysis.ChapterAnalysisRepository,
    private val detectionSettings: DetectionSettingsStore,
    private val koharuBridgeClient: KoharuBridgeClient,
) : ViewModel() {

    private fun str(id: Int, vararg args: Any): String =
        AppLocaleManager.localizedContext(context).getString(id, *args)

    private val currentFolderId = MutableStateFlow<Long?>(null)
    private val selectedFolderIds = MutableStateFlow<Set<Long>>(emptySet())
    private val selectedChapterIds = MutableStateFlow<Set<Long>>(emptySet())
    private val notice = MutableStateFlow<LibraryNotice?>(null)
    private val stageProgress = MutableStateFlow<Map<Long, ChapterStageProgress>>(emptyMap())

    private val chapters = currentFolderId.flatMapLatest { folderId ->
        if (folderId == null) flowOf(emptyList()) else repository.observeChapters(folderId)
    }

    private val baseUiState = combine(
        repository.observeAllFolders(),
        repository.observeChapterCovers(),
        currentFolderId,
        selectedFolderIds,
        chapters,
    ) { allFolders, covers, currentId, selectedIds, chapterList ->
        val currentFolder = allFolders.firstOrNull { it.id == currentId }
        val validSelection = selectedIds.filterTo(mutableSetOf()) { id ->
            allFolders.any { it.id == id }
        }

        LibraryUiState(
            currentFolderId = currentFolder?.id,
            currentParentId = currentFolder?.parentId,
            breadcrumb = LibraryTree.breadcrumb(allFolders, currentFolder?.id),
            folders = LibraryTree.children(allFolders, currentFolder?.id),
            chapters = chapterList,
            allFolders = allFolders,
            selectedFolderIds = validSelection,
            chapterCovers = covers.associate { it.chapterId to it.path },
            folderCovers = covers.groupBy { it.folderId }
                .mapNotNull { (folderId, items) -> items.firstOrNull()?.let { folderId to it.path } }
                .toMap(),
            isLoaded = true,
        )
    }

    val uiState = combine(
        combine(baseUiState, selectedChapterIds, notice) { currentState, chapterIds, currentNotice ->
            val validIds = chapterIds.filterTo(mutableSetOf()) { id ->
                currentState.chapters.any { it.id == id }
            }
            currentState.copy(selectedChapterIds = validIds, notice = currentNotice)
        },
        extensionManager.extensions,
        extensionManager.loading,
        translationQueue.entries,
        stageProgress,
    ) { currentState, extensions, loading, entries, progress ->
        currentState.copy(
            installedPackageNames = extensions.mapTo(linkedSetOf()) { it.pkgName },
            sourceScanReady = !loading,
            queueEntries = entries,
            partialProgress = progress,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = LibraryUiState(),
    )

    init {
        // Kalıcı sayfa işaretçilerinden "Devam et (X/Y)" ipucu; uygulama
        // yeniden açıldığında da kısmi ilerleme görünür kalır.
        viewModelScope.launch {
            // Açılış toparlaması: önceki süreçten kalan ölü "çalışıyor" kayıtlarını temizle.
            runCatching { translationQueue.recoverOrphanedRuns() }
            combine(chapters, translationQueue.entries) { chapterList, entries ->
                chapterList to entries.keys
            }.collect { (chapterList, queuedIds) ->
                refreshStageProgress(chapterList, queuedIds)
            }
        }
    }

    private suspend fun refreshStageProgress(
        chapterList: List<Chapter>,
        queuedIds: Set<Long>,
    ) {
        val progress = buildMap {
            for (chapter in chapterList) {
                if (chapter.id in queuedIds) continue
                val analyze = runCatching {
                    analysisRepository.getStageProgressSummary(
                        chapter.id,
                        LocalStageProgressStore.STAGE_ANALYZE,
                    )
                }.getOrNull() ?: continue
                val translate = runCatching {
                    analysisRepository.getStageProgressSummary(
                        chapter.id,
                        LocalStageProgressStore.STAGE_TRANSLATE,
                    )
                }.getOrNull() ?: (0 to analyze.second)
                val analyzePartial = analyze.first in 1 until analyze.second
                val translatePartial = translate.first in 1 until translate.second
                val chapterAnalyzed = chapter.status == ChapterStatus.ANALYZED ||
                    chapter.status == ChapterStatus.TRANSLATED ||
                    chapter.status == ChapterStatus.TRANSLATING
                val chosen = when {
                    translatePartial && chapterAnalyzed -> ChapterStageProgress(
                        LocalStageProgressStore.STAGE_TRANSLATE,
                        translate.first,
                        translate.second,
                    )
                    analyzePartial -> ChapterStageProgress(
                        LocalStageProgressStore.STAGE_ANALYZE,
                        analyze.first,
                        analyze.second,
                    )
                    translatePartial -> ChapterStageProgress(
                        LocalStageProgressStore.STAGE_TRANSLATE,
                        translate.first,
                        translate.second,
                    )
                    else -> null
                }
                if (chosen != null) put(chapter.id, chosen)
            }
        }
        stageProgress.value = progress
    }

    fun openFolder(folderId: Long?) {
        currentFolderId.value = folderId
        selectedFolderIds.value = emptySet()
        selectedChapterIds.value = emptySet()
    }

    fun toggleSelection(folderId: Long) {
        selectedChapterIds.value = emptySet()
        selectedFolderIds.update { selected ->
            if (folderId in selected) selected - folderId else selected + folderId
        }
    }

    fun clearSelection() {
        selectedFolderIds.value = emptySet()
        selectedChapterIds.value = emptySet()
    }

    fun toggleChapterSelection(chapterId: Long) {
        selectedFolderIds.value = emptySet()
        selectedChapterIds.update { selected ->
            if (chapterId in selected) selected - chapterId else selected + chapterId
        }
    }

    fun clearChapterSelection() {
        selectedChapterIds.value = emptySet()
    }

    /** Bölüm listesindeki tüm bölümleri tek tıkla seçer; hepsi seçiliyse kaldırır. */
    fun toggleSelectAllChapters() {
        val ids = uiState.value.chapters.mapTo(linkedSetOf()) { it.id }
        selectedFolderIds.value = emptySet()
        selectedChapterIds.update { current ->
            if (ids.isNotEmpty() && current.containsAll(ids)) emptySet() else ids
        }
    }

    fun createFolder(name: String) {
        perform {
            repository.createFolder(currentFolderId.value, name)
        }
    }

    fun renameFolder(folderId: Long, newName: String) {
        perform {
            repository.renameFolder(folderId, newName)
        }
    }

    fun moveFolders(folderIds: Set<Long>, targetParentId: Long?) {
        if (folderIds.isEmpty()) return
        perform {
            repository.moveFolders(folderIds, targetParentId)
            selectedFolderIds.value = emptySet()
        }
    }

    fun deleteFolders(folderIds: Set<Long>) {
        if (folderIds.isEmpty()) return
        perform {
            repository.deleteFolders(folderIds)
            selectedFolderIds.value = selectedFolderIds.value - folderIds
        }
    }

    /** Bölüm aksiyonları: analiz/çeviri kuyruğuna gönderir (TRANSLATE gerçek hattı çalıştırır). */
    fun scanChapter(chapterId: Long) = enqueueTranslation(chapterId, com.fukivo.app.data.analysis.TranslationQueueMode.SCAN)

    fun translateChapter(chapterId: Long) = enqueueTranslation(chapterId, com.fukivo.app.data.analysis.TranslationQueueMode.TRANSLATE)

    /** Tek bölümde yerel algıla + çevir; aynı bölümdeki eski işi iptal eder. */
    fun analyzeAndTranslateChapter(chapterId: Long) {
        analyzeAndTranslateChapters(listOf(chapterId))
    }

    /** Seçili bölümleri sırayla yerel algıla + çevir kuyruğuna alır. */
    fun analyzeAndTranslateChapters(chapterIds: List<Long>) {
        if (chapterIds.isEmpty()) return
        viewModelScope.launch {
            var added = 0
            chapterIds.forEach { chapterId ->
                if (claimWork(chapterId, ChapterWorkEngine.LOCAL) == ChapterWorkEngine.KOHARU) {
                    cancelKoharuPipeline(chapterId)
                }
                try {
                    translationQueue.cancel(chapterId)
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: Throwable) {
                    // Önceki iş zaten bitmiş olabilir; yeni zincir yine de başlasın.
                }
                val ok = try {
                    translationQueue.enqueue(
                        chapterId,
                        com.fukivo.app.data.analysis.TranslationQueueMode.ANALYZE_AND_TRANSLATE,
                    )
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (_: Throwable) {
                    false
                }
                if (ok) added++
            }
            if (added > 0) {
                notice.value = LibraryNotice.BulkAnalyzeTranslateSummary(added)
            } else {
                notice.value = LibraryNotice.AlreadyQueued
            }
        }
    }

    fun bulkAnalyzeAndTranslateChapters() {
        val ids = uiState.value.chapters
            .filter { it.id in selectedChapterIds.value }
            .map { it.id }
        analyzeAndTranslateChapters(ids)
    }

    fun clearChapterTranslation(chapterId: Long) =
        enqueueTranslation(chapterId, com.fukivo.app.data.analysis.TranslationQueueMode.CLEAR_TRANSLATION)

    fun clearChapterDetection(chapterId: Long) =
        enqueueTranslation(chapterId, com.fukivo.app.data.analysis.TranslationQueueMode.CLEAR_DETECTION)

    /**
     * Süren analiz/çeviri işini iptal eder. Kuyruk girişi hemen kaldırılır
     * (ilerleme çubuğu kapanır); o ana kadar kaydedilen sayfalar korunur.
     */
    fun cancelChapterWork(chapterId: Long) {
        val entry = uiState.value.queueEntries[chapterId]
        viewModelScope.launch {
            runCatching { translationQueue.cancel(chapterId) }
            notice.value = LibraryNotice.WorkCancelled(
                completed = entry?.completedPages ?: 0,
                total = entry?.totalPages ?: 0,
            )
        }
    }

    /** Çalışan analiz/çeviri işini duraklatır; giriş "Devam et" için korunur. */
    fun pauseChapterWork(chapterId: Long) {
        viewModelScope.launch {
            val paused = runCatching { translationQueue.pause(chapterId) }.getOrDefault(false)
            if (paused) {
                val current = translationQueue.entries.value[chapterId]
                notice.value = LibraryNotice.WorkPaused(
                    completed = current?.completedPages ?: 0,
                    total = current?.totalPages ?: 0,
                )
            }
        }
    }

    /**
     * Duraklatılmış işi sürdürür. Kuyruk girişi yoksa kalıcı işaretçilerden
     * kalan aşamayı (analiz/çeviri) kaldığı yerden yeniden başlatır.
     */
    fun resumeChapterWork(chapterId: Long) {
        if (claimWork(chapterId, ChapterWorkEngine.LOCAL) == ChapterWorkEngine.KOHARU) {
            cancelKoharuPipeline(chapterId)
        }
        viewModelScope.launch {
            val entry = uiState.value.queueEntries[chapterId]
            val started = if (entry?.paused == true) {
                runCatching { translationQueue.resume(chapterId) }.getOrDefault(false)
            } else {
                val stage = uiState.value.partialProgress[chapterId]?.stage
                val mode = if (stage == LocalStageProgressStore.STAGE_TRANSLATE) {
                    TranslationQueueMode.TRANSLATE
                } else {
                    TranslationQueueMode.SCAN
                }
                runCatching { translationQueue.enqueue(chapterId, mode) }.getOrDefault(false)
            }
            if (!started) notice.value = LibraryNotice.AlreadyQueued
        }
    }

    /** Webtoon ise sayfaları akıllı dilimler; sonuç Snackbar ile bildirilir. */
    fun restitchChapter(chapterId: Long) {
        viewModelScope.launch {
            val pages = runCatching { analysisRepository.restitchChapter(chapterId) }.getOrDefault(0)
            notice.value = LibraryNotice.SmartStitchSummary(pages)
        }
    }

    // ------------------------------------------------------- Koharu PC köprüsü

    /** Koharu köprüsü ayarı; sheet'te "Köprü kapalı" bilgisi için canlı akış. */
    val koharuBridgeEnabled: StateFlow<Boolean> = detectionSettings.koharuBridgeEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val _koharuHealth = MutableStateFlow<KoharuHealthResult?>(null)
    val koharuHealth: StateFlow<KoharuHealthResult?> = _koharuHealth.asStateFlow()

    private val _koharuRunning = MutableStateFlow(false)
    val koharuRunning: StateFlow<Boolean> = _koharuRunning.asStateFlow()

    private val _koharuMessage = MutableStateFlow<String?>(null)
    val koharuMessage: StateFlow<String?> = _koharuMessage.asStateFlow()

    private val _koharuMessageIsError = MutableStateFlow(false)
    val koharuMessageIsError: StateFlow<Boolean> = _koharuMessageIsError.asStateFlow()

    private val _koharuProgress = MutableStateFlow<KoharuProgress?>(null)
    val koharuProgress: StateFlow<KoharuProgress?> = _koharuProgress.asStateFlow()

    private val _koharuCompletion = MutableStateFlow<Pair<Int, Int>?>(null)
    val koharuCompletion: StateFlow<Pair<Int, Int>?> = _koharuCompletion.asStateFlow()

    private var koharuJob: Job? = null

    /** Aynı bölümde tek aktif motor: yerel kuyruk veya Koharu. */
    private var activeWorkSlot: ChapterWorkSlot? = null

    /** Yeni iş için slotu alır; aynı bölümdeki diğer motorun iptalini döndürür. */
    private fun claimWork(chapterId: Long, engine: ChapterWorkEngine): ChapterWorkEngine? {
        val decision = switchChapterWork(activeWorkSlot, ChapterWorkSlot(chapterId, engine))
        activeWorkSlot = decision.slot
        return decision.engineToCancel
    }

    /**
     * Duraklat: aktif Job iptal edilir (HTTP isteği anında kesilir), tamamlanan
     * sayfalar ve `.done` işaretleri korunur; durum "Duraklatıldı · X/Y" kalır.
     */
    fun pauseKoharuPipeline(chapterId: Long) {
        val current = _koharuProgress.value ?: return
        if (current.chapterId != chapterId || current.isPaused) return
        _koharuProgress.value = current.paused()
        koharuJob?.cancel()
    }

    /** Duraklatılmış işi aynı aşamalar ve sayfa kapsamıyla kaldığı yerden sürdürür. */
    fun resumeKoharuPipeline(chapterId: Long) {
        val paused = _koharuProgress.value ?: return
        if (paused.chapterId != chapterId || !paused.isPaused) return
        viewModelScope.launch {
            // Duraklatma iptali tamamlanmadan yeni iş başlatma; aksi halde eski
            // Job'un finally'si yeni durumu ezebilir.
            koharuJob?.join()
            if (_koharuProgress.value?.isPaused != true) return@launch
            runKoharuOperation(chapterId, initial = paused.resumed()) {
                analysisRepository.runKoharuPipeline(
                    chapterId = chapterId,
                    pageIndex = paused.pageIndex,
                    stages = paused.stageSet.ifEmpty { setOf("detect", "recognize", "inpaint", "translate") },
                    skipCompleted = true,
                    onProgress = { progress -> updateKoharuProgress(progress) },
                )
            }
        }
    }

    /** İptal: Job durdurulur, bar kapanır; `.done` işaretleri korunur. */
    fun cancelKoharuPipeline(chapterId: Long) {
        val current = _koharuProgress.value
        if (current != null && current.chapterId != chapterId) return
        if (koharuJob == null) {
            _koharuProgress.value = null
            return
        }
        _koharuProgress.update { it?.copy(isCancelling = true, isPaused = false) }
        koharuJob?.cancel()
    }

    /** Geriye dönük: bölüm kimliği bilinmeyen çağrılar için iptal. */
    fun cancelKoharu() {
        val chapterId = _koharuProgress.value?.chapterId
        if (chapterId != null) cancelKoharuPipeline(chapterId) else koharuJob?.cancel()
    }

    /** Duraklatma anında gelen geç progress olayı PAUSED durumunu ezmesin. */
    private fun updateKoharuProgress(progress: KoharuProgress) {
        val paused = _koharuProgress.value?.isPaused == true
        _koharuProgress.value = if (paused) {
            progress.copy(isPaused = true, isCancelling = false)
        } else {
            progress
        }
    }

    /** Sheet açılışında eski mesajı temizler; ilerleme özetini tazeler. */
    fun openKoharuBridgeSheet(chapterId: Long) {
        _koharuMessage.value = null
        _koharuMessageIsError.value = false
        _koharuCompletion.value = null
        refreshKoharuCompletion(chapterId)
    }

    private fun refreshKoharuCompletion(chapterId: Long) {
        viewModelScope.launch {
            _koharuCompletion.value = runCatching {
                analysisRepository.getKoharuCompletionSummary(
                    chapterId,
                    com.fukivo.app.data.render.KoharuCleanPageCache.STAGE_FULL,
                )
            }.getOrNull()
        }
    }

    fun refreshKoharuHealth() {
        viewModelScope.launch {
            val enabled = runCatching { detectionSettings.koharuBridgeEnabledNow() }
                .getOrDefault(false)
            if (!enabled) {
                _koharuHealth.value = null
                return@launch
            }
            val url = runCatching { detectionSettings.koharuBridgeUrlNow() }.getOrDefault("")
            val token = runCatching { detectionSettings.koharuBridgeTokenNow() }.getOrDefault("")
            _koharuHealth.value = runCatching {
                koharuBridgeClient.checkHealth(url, token)
            }.getOrNull()
        }
    }

    fun runKoharuPipeline(
        chapterId: Long,
        pageIndex: Int?,
        stages: Set<String>,
        skipCompleted: Boolean = true,
    ) {
        val other = claimWork(chapterId, ChapterWorkEngine.KOHARU)
        runKoharuOperation(chapterId) {
            // Aynı bölümde yerel iş varsa tek aktif state kalması için iptal et;
            // ortak marker'lar sayesinde ilerleme sıfırlanmaz.
            if (other == ChapterWorkEngine.LOCAL) translationQueue.cancel(chapterId)
            analysisRepository.runKoharuPipeline(
                chapterId = chapterId,
                pageIndex = pageIndex,
                stages = stages,
                skipCompleted = skipCompleted,
                onProgress = { progress -> updateKoharuProgress(progress) },
            )
        }
    }

    fun clearKoharuDetection(chapterId: Long, pageIndex: Int?) {
        runKoharuOperation(chapterId) {
            analysisRepository.clearKoharuDetection(chapterId, pageIndex)
        }
    }

    fun clearKoharuTranslations(chapterId: Long, pageIndex: Int?) {
        runKoharuOperation(chapterId) {
            analysisRepository.clearKoharuTranslations(chapterId, pageIndex)
        }
    }

    private fun runKoharuOperation(
        chapterId: Long,
        initial: KoharuProgress? = null,
        action: suspend () -> KoharuOperationResult,
    ) {
        if (_koharuRunning.value) return
        if (_koharuProgress.value?.isPaused == true && initial == null) return
        koharuJob = viewModelScope.launch {
            _koharuRunning.value = true
            _koharuMessage.value = null
            _koharuMessageIsError.value = false
            _koharuProgress.value = initial
            try {
                val result = action()
                _koharuMessage.value = result.message
                _koharuMessageIsError.value = result.isError
                notice.value = LibraryNotice.KoharuResult(result.message, result.isError)
            } catch (cancellation: CancellationException) {
                val progress = _koharuProgress.value
                if (progress?.isPaused == true) {
                    // Duraklatma: niyet korunur, kullanıcı "Devam et" ile sürer.
                    _koharuMessage.value = null
                } else {
                    val done = progress?.completedCount ?: 0
                    val total = progress?.totalCount ?: 0
                    val message = str(R.string.common_cancelled_pages_saved, done, total)
                    _koharuMessage.value = message
                    _koharuMessageIsError.value = false
                    notice.value = LibraryNotice.KoharuResult(message, false)
                }
                throw cancellation
            } catch (throwable: Throwable) {
                _koharuMessage.value = str(R.string.common_koharu_failed)
                _koharuMessageIsError.value = true
            } finally {
                if (_koharuProgress.value?.isPaused != true) _koharuProgress.value = null
                _koharuRunning.value = false
                koharuJob = null
                refreshKoharuCompletion(chapterId)
            }
        }
    }

    /**
     * Seçili bölümleri toplu tarar; zaten ANALYZED/TRANSLATED olanları atlar.
     * Hepsi atlanmışsa kuyruğa hiçbir şey eklemez ve özet Snackbar gösterir.
     */
    fun bulkScanChapters() {
        val partition = partitionBulkScan(uiState.value.chapters, selectedChapterIds.value.toSet())
        viewModelScope.launch {
            val queued = enqueueMany(
                partition.toQueue,
                com.fukivo.app.data.analysis.TranslationQueueMode.SCAN,
            )
            notice.value = LibraryNotice.BulkScanSummary(queued, partition.skippedCount)
        }
    }

    /**
     * Seçili bölümleri toplu çeviri kuyruğuna alır; zaten TRANSLATED olanları
     * atlar. ANALYZED bölümler OCR yeniden çalıştırılmadan doğrudan çeviriye gider.
     */
    fun bulkTranslateChapters() {
        val partition = partitionBulkTranslate(uiState.value.chapters, selectedChapterIds.value.toSet())
        viewModelScope.launch {
            val queued = enqueueMany(
                partition.toQueue,
                com.fukivo.app.data.analysis.TranslationQueueMode.TRANSLATE,
            )
            notice.value = LibraryNotice.BulkTranslateSummary(queued, partition.skippedCount)
        }
    }

    fun bulkDeleteChapters() {
        val ids = selectedChapterIds.value.toSet()
        if (ids.isEmpty()) return
        perform {
            repository.deleteChapters(ids)
            selectedChapterIds.value = emptySet()
        }
    }

    /** Toplu çeviri temizleme: OCR/kutular korunur; çeviri + render yamaları gider, bölüm ANALYZED olur. Temizleme sonrası seçim temizlenir. */
    fun bulkClearTranslations() {
        val ids = selectedChapterIds.value.toSet()
        if (ids.isEmpty()) return
        enqueueChapters(ids, com.fukivo.app.data.analysis.TranslationQueueMode.CLEAR_TRANSLATION)
        selectedChapterIds.value = emptySet()
    }

    /** Toplu algılama (OCR) temizleme: baloncuk/sınır/yama verileri sıfırlanır, bölüm RAW olur. Temizleme sonrası seçim temizlenir. */
    fun bulkClearDetection() {
        val ids = selectedChapterIds.value.toSet()
        if (ids.isEmpty()) return
        enqueueChapters(ids, com.fukivo.app.data.analysis.TranslationQueueMode.CLEAR_DETECTION)
        selectedChapterIds.value = emptySet()
    }

    private fun enqueueTranslation(
        chapterId: Long,
        mode: com.fukivo.app.data.analysis.TranslationQueueMode,
    ) {
        if (claimWork(chapterId, ChapterWorkEngine.LOCAL) == ChapterWorkEngine.KOHARU) {
            cancelKoharuPipeline(chapterId)
        }
        viewModelScope.launch {
            val added = runCatching { translationQueue.enqueue(chapterId, mode) }.getOrDefault(false)
            if (!added) notice.value = LibraryNotice.AlreadyQueued
        }
    }

    private fun enqueueChapters(
        chapterIds: Collection<Long>,
        mode: com.fukivo.app.data.analysis.TranslationQueueMode,
    ) {
        if (chapterIds.isEmpty()) return
        viewModelScope.launch {
            enqueueMany(chapterIds, mode)
        }
    }

    /** Verilen bölümleri kuyruğa alır; gerçekten eklenen sayısı döner (kuyruk tekilleştirmesi sonrası). */
    private suspend fun enqueueMany(
        chapterIds: Collection<Long>,
        mode: com.fukivo.app.data.analysis.TranslationQueueMode,
    ): Int {
        var added = 0
        chapterIds.forEach { chapterId ->
            val ok = runCatching { translationQueue.enqueue(chapterId, mode) }.getOrDefault(false)
            if (ok) added++
        }
        return added
    }

    fun renameChapter(chapterId: Long, newName: String) {
        perform {
            repository.renameChapter(chapterId, newName)
        }
    }

    fun deleteChapter(chapterId: Long) {
        perform {
            repository.deleteChapter(chapterId)
        }
    }

    fun moveChapters(chapterIds: Set<Long>, targetParentId: Long?) {
        if (chapterIds.isEmpty()) return
        perform {
            repository.moveChapters(chapterIds, targetParentId)
            selectedChapterIds.value = emptySet()
        }
    }

    fun clearNotice() {
        notice.value = null
    }

    private fun perform(action: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                action()
            } catch (_: InvalidMoveException) {
                notice.value = LibraryNotice.InvalidMove
            } catch (_: Throwable) {
                notice.value = LibraryNotice.OperationFailed
            }
        }
    }
}
