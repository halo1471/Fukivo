package com.fukivo.app.ui.reader

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fukivo.app.R
import com.fukivo.app.ui.locale.AppLocaleManager
import dagger.hilt.android.qualifiers.ApplicationContext
import com.fukivo.app.data.download.CachedStreamPageSource
import com.fukivo.app.data.download.ChapterDownloadManager
import com.fukivo.app.data.download.DownloadPage
import com.fukivo.app.data.download.ExtensionPageSource
import com.fukivo.app.data.download.FetchResult
import com.fukivo.app.data.download.hasCloudflareCause
import com.fukivo.app.data.download.syntheticCachedPageList
import com.fukivo.app.data.files.ChapterCacheKey
import com.fukivo.app.data.files.ImageDimensions
import com.fukivo.app.data.files.StreamPageCache
import com.fukivo.app.data.analysis.ChapterAnalysisRepository
import com.fukivo.app.data.analysis.ChapterWorkEngine
import com.fukivo.app.data.analysis.ChapterWorkSlot
import com.fukivo.app.data.analysis.paused
import com.fukivo.app.data.analysis.resumed
import com.fukivo.app.data.analysis.switchChapterWork
import com.fukivo.app.data.render.RenderPatchGenerator
import com.fukivo.app.domain.render.RenderEligibility
import com.fukivo.app.domain.render.RenderLayerMode
import com.fukivo.app.ml.typeset.TypesetLayoutEngine
import com.fukivo.app.data.translation.TranslatePageUseCase
import com.fukivo.app.data.translation.TranslationGlossaryStore
import com.fukivo.app.data.translation.TranslationProfileStore
import com.fukivo.app.data.translation.TranslationSettingsStore
import com.fukivo.app.data.translation.TranslatorResolver
import com.fukivo.app.domain.analysis.BoundaryTextSplitter
import com.fukivo.app.domain.analysis.DetectedBubble
import com.fukivo.app.domain.analysis.PageAnalysisResult
import com.fukivo.app.domain.analysis.StitchPart
import com.fukivo.app.domain.analysis.StitchedBubble
import com.fukivo.app.domain.model.ChapterStatus
import com.fukivo.app.domain.download.ChapterDownloadRequest
import com.fukivo.app.domain.download.DownloadQueueKind
import com.fukivo.app.domain.history.DebouncedHistoryRecorder
import com.fukivo.app.domain.model.Chapter
import com.fukivo.app.domain.model.Folder
import com.fukivo.app.domain.model.ReadingHistory
import com.fukivo.app.domain.reader.ChapterNavigator
import com.fukivo.app.domain.reader.ReaderSeriesKey
import com.fukivo.app.domain.reader.ReaderSettings
import com.fukivo.app.domain.reader.ReaderSettingsOverride
import com.fukivo.app.domain.reader.ReaderSettingsStore
import com.fukivo.app.domain.reader.ReaderThemeMode
import com.fukivo.app.domain.reader.readerSeriesKeyForLocalChapter
import com.fukivo.app.domain.reader.readerSeriesKeyForSource
import com.fukivo.app.domain.reader.resolveReaderSettings
import com.fukivo.app.domain.reader.ReadingProgressStore
import com.fukivo.app.domain.reader.StreamProgress
import com.fukivo.app.domain.reader.StreamProgressStore
import com.fukivo.app.domain.translation.EngineProfileSummary
import com.fukivo.app.domain.translation.TranslationSettings
import com.fukivo.app.domain.repository.LibraryRepository
import com.fukivo.app.domain.repository.ReaderRepository
import com.fukivo.app.domain.repository.ReadingHistoryKey
import com.fukivo.app.domain.repository.ReadingHistoryRepository
import com.fukivo.app.ui.mangadetail.DownloadedChapterIndex
import com.fukivo.app.ui.mangadetail.DownloadedKey
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import java.util.UUID
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Tam-sayfa Koharu PNG'sinin decode tavanları (piksel). */
internal const val MAX_FULL_RENDER_WIDTH = 1600
internal const val MAX_FULL_RENDER_HEIGHT = 4096

/**
 * Hedef tavanlara sığan 2'nin katı örnekleme oranı.
 * BitmapFactory `inSampleSize` yalnız 2'nin katlarını hızlı uygular.
 */
internal fun fullRenderSampleSize(
    width: Int,
    height: Int,
    maxWidth: Int = MAX_FULL_RENDER_WIDTH,
    maxHeight: Int = MAX_FULL_RENDER_HEIGHT,
): Int {
    if (width <= 0 || height <= 0) return 1
    var sample = 1
    while (width / sample > maxWidth || height / sample > maxHeight) sample *= 2
    return sample
}

/** Tam-sayfa Koharu render'ını sınırlı örneklemeyle decode eder (OOM koruması). */
internal fun decodeKoharuFullRender(path: String): android.graphics.Bitmap? = runCatching {
    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val options = android.graphics.BitmapFactory.Options().apply {
        inSampleSize = fullRenderSampleSize(bounds.outWidth, bounds.outHeight)
    }
    android.graphics.BitmapFactory.decodeFile(path, options)
}.getOrNull()

@HiltViewModel
class ReaderViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val readerRepository: ReaderRepository,
    private val readingProgressStore: ReadingProgressStore,
    private val streamProgressStore: StreamProgressStore,
    private val readerSettingsStore: ReaderSettingsStore,
    private val streamPageCache: StreamPageCache,
    private val downloadManager: ChapterDownloadManager,
    private val libraryRepository: LibraryRepository,
    private val historyRepository: ReadingHistoryRepository,
    private val translationSettingsStore: TranslationSettingsStore,
    private val translationProfileStore: TranslationProfileStore,
    private val translationGlossaryStore: TranslationGlossaryStore,
    private val analysisRepository: ChapterAnalysisRepository? = null,
    private val renderPatchGenerator: RenderPatchGenerator? = null,
    private val translatePageUseCase: TranslatePageUseCase? = null,
    private val translatorResolver: TranslatorResolver? = null,
    private val detectionSettings: com.fukivo.app.data.analysis.DetectionSettingsStore? = null,
    private val koharuCleanPageCache: com.fukivo.app.data.render.KoharuCleanPageCache? = null,
    private val koharuBridgeClient: com.fukivo.app.data.analysis.KoharuBridgeClient? = null,
) : ViewModel() {

    private fun str(id: Int, vararg args: Any): String =
        AppLocaleManager.localizedContext(context).getString(id, *args)

    /** Koharu köprüsü ayarı; okuyucudaki sheet için canlı akış. */
    val koharuBridgeEnabled: StateFlow<Boolean> =
        (detectionSettings?.koharuBridgeEnabled ?: kotlinx.coroutines.flow.flowOf(false))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** Tam mod açık mı; "Çevir" onay diyaloğundaki motor etiketi için. */
    val koharuBridgeFullPipeline: StateFlow<Boolean> =
        (detectionSettings?.koharuBridgeFullPipeline ?: kotlinx.coroutines.flow.flowOf(true))
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    private val _koharuHealth =
        MutableStateFlow<com.fukivo.app.data.analysis.KoharuHealthResult?>(null)
    val koharuHealth: StateFlow<com.fukivo.app.data.analysis.KoharuHealthResult?> =
        _koharuHealth.asStateFlow()

    private val _koharuRunning = MutableStateFlow(false)
    val koharuRunning: StateFlow<Boolean> = _koharuRunning.asStateFlow()

    private val _koharuMessage = MutableStateFlow<String?>(null)
    val koharuMessage: StateFlow<String?> = _koharuMessage.asStateFlow()

    private val _koharuMessageIsError = MutableStateFlow(false)
    val koharuMessageIsError: StateFlow<Boolean> = _koharuMessageIsError.asStateFlow()

    private val _koharuProgress =
        MutableStateFlow<com.fukivo.app.data.analysis.KoharuProgress?>(null)
    val koharuProgress: StateFlow<com.fukivo.app.data.analysis.KoharuProgress?> =
        _koharuProgress.asStateFlow()

    private val _koharuCompletion = MutableStateFlow<Pair<Int, Int>?>(null)
    val koharuCompletion: StateFlow<Pair<Int, Int>?> = _koharuCompletion.asStateFlow()

    private var koharuJob: Job? = null

    /** Aynı bölümde tek aktif motor: yerel sayfa işi veya Koharu. */
    private var activeWorkSlot: ChapterWorkSlot? = null

    /** Yeni iş için slotu alır; aynı bölümdeki diğer motorun iptalini döndürür. */
    private fun claimWork(chapterId: Long, engine: ChapterWorkEngine): ChapterWorkEngine? {
        if (chapterId <= 0L) return null
        val decision = switchChapterWork(activeWorkSlot, ChapterWorkSlot(chapterId, engine))
        activeWorkSlot = decision.slot
        return decision.engineToCancel
    }

    /** Yerel iş başlarken Koharu'yu iptal eder (tek aktif state). */
    private fun claimLocalWork(chapterId: Long) {
        if (claimWork(chapterId, ChapterWorkEngine.LOCAL) == ChapterWorkEngine.KOHARU) {
            cancelKoharuPipeline(chapterId)
        }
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
            runKoharuOperation(initial = paused.resumed()) { repository, id ->
                repository.runKoharuPipeline(
                    chapterId = id,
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
    private fun updateKoharuProgress(
        progress: com.fukivo.app.data.analysis.KoharuProgress,
    ) {
        val paused = _koharuProgress.value?.isPaused == true
        _koharuProgress.value = if (paused) {
            progress.copy(isPaused = true, isCancelling = false)
        } else {
            progress
        }
    }

    /** Okuyucudaki süren sayfa analizini iptal eder; ilerleme durumu hemen temizlenir. */
    fun cancelAnalysis() {
        _state.update { it.copy(analysisInProgress = false, analysisError = str(R.string.reader_vm_cancelled)) }
        analysisJob?.cancel()
    }

    /** Okuyucudaki süren sayfa çevirisini iptal eder; biten baloncuk çevirileri korunur. */
    fun cancelPageTranslation() {
        _state.update {
            it.copy(translatingPagePath = null, translationNotice = str(R.string.reader_vm_cancelled))
        }
        pageTranslationJob?.cancel()
    }

    /** Okuyucudan hizli erisim icin performans/pil modu (varsa). */
    val performanceMode: StateFlow<String> = (detectionSettings?.performanceMode
        ?: kotlinx.coroutines.flow.flowOf(
            com.fukivo.app.data.analysis.DetectionSettingsStore.DEFAULT_PERFORMANCE_MODE,
        ))
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            com.fukivo.app.data.analysis.DetectionSettingsStore.DEFAULT_PERFORMANCE_MODE,
        )

    fun setPerformanceMode(mode: String) {
        val store = detectionSettings ?: return
        viewModelScope.launch { runCatching { store.setPerformanceMode(mode) } }
    }

    // ------------------------------------------------------- Koharu PC köprüsü

    fun openKoharuBridgeSheet() {
        _koharuMessage.value = null
        _koharuMessageIsError.value = false
        _koharuCompletion.value = null
        refreshKoharuCompletion()
    }

    private fun refreshKoharuCompletion() {
        val chapterId = _state.value.chapterId
        val repository = analysisRepository
        if (chapterId <= 0L || repository == null) {
            _koharuCompletion.value = null
            return
        }
        viewModelScope.launch {
            _koharuCompletion.value = runCatching {
                repository.getKoharuCompletionSummary(
                    chapterId,
                    com.fukivo.app.data.render.KoharuCleanPageCache.STAGE_FULL,
                )
            }.getOrNull()
        }
    }

    fun refreshKoharuHealth() {
        val settings = detectionSettings ?: return
        val client = koharuBridgeClient ?: return
        viewModelScope.launch {
            val enabled = runCatching { settings.koharuBridgeEnabledNow() }.getOrDefault(false)
            if (!enabled) {
                _koharuHealth.value = null
                return@launch
            }
            val url = runCatching { settings.koharuBridgeUrlNow() }.getOrDefault("")
            val token = runCatching { settings.koharuBridgeTokenNow() }.getOrDefault("")
            _koharuHealth.value = runCatching {
                client.checkHealth(url, token)
            }.getOrNull()
        }
    }

    fun runKoharuPipeline(
        pageIndex: Int?,
        stages: Set<String>,
        skipCompleted: Boolean = true,
    ) {
        val other = claimWork(_state.value.chapterId, ChapterWorkEngine.KOHARU)
        if (other == ChapterWorkEngine.LOCAL) {
            analysisJob?.cancel()
            pageTranslationJob?.cancel()
        }
        runKoharuOperation { repository, chapterId ->
            repository.runKoharuPipeline(
                chapterId = chapterId,
                pageIndex = pageIndex,
                stages = stages,
                skipCompleted = skipCompleted,
                onProgress = { progress -> updateKoharuProgress(progress) },
            )
        }
    }

    fun clearKoharuDetection(pageIndex: Int?) {
        runKoharuOperation { repository, chapterId ->
            repository.clearKoharuDetection(chapterId, pageIndex)
        }
    }

    fun clearKoharuTranslations(pageIndex: Int?) {
        runKoharuOperation { repository, chapterId ->
            repository.clearKoharuTranslations(chapterId, pageIndex)
        }
    }

    private fun runKoharuOperation(
        initial: com.fukivo.app.data.analysis.KoharuProgress? = null,
        action: suspend (
            repository: ChapterAnalysisRepository,
            chapterId: Long,
        ) -> com.fukivo.app.data.analysis.KoharuOperationResult,
    ) {
        if (_koharuRunning.value) return
        if (_koharuProgress.value?.isPaused == true && initial == null) return
        val chapterId = _state.value.chapterId
        if (chapterId <= 0L) {
            _koharuMessage.value = str(R.string.reader_vm_koharu_requires_local_chapter)
            _koharuMessageIsError.value = true
            return
        }
        val repository = analysisRepository
        if (repository == null) {
            _koharuMessage.value = str(R.string.reader_vm_koharu_unavailable)
            _koharuMessageIsError.value = true
            return
        }
        viewModelScope.launch {
            _koharuRunning.value = true
            _koharuMessage.value = null
            _koharuMessageIsError.value = false
            _koharuProgress.value = initial
            try {
                val result = action(repository, chapterId)
                _koharuMessage.value = result.message
                _koharuMessageIsError.value = result.isError
            } catch (cancellation: CancellationException) {
                val progress = _koharuProgress.value
                if (progress?.isPaused == true) {
                    // Duraklatma: niyet korunur, kullanıcı "Devam et" ile sürer.
                    _koharuMessage.value = null
                } else {
                    val done = progress?.completedCount ?: 0
                    val total = progress?.totalCount ?: 0
                    _koharuMessage.value = str(R.string.common_cancelled_pages_saved, done, total)
                    _koharuMessageIsError.value = false
                }
                throw cancellation
            } catch (throwable: Throwable) {
                _koharuMessage.value = str(R.string.common_koharu_failed)
                _koharuMessageIsError.value = true
            } finally {
                if (_koharuProgress.value?.isPaused != true) _koharuProgress.value = null
                _koharuRunning.value = false
                koharuJob = null
                refreshKoharuCompletion()
                // İptal, duraklatma veya tamamlanma: aktif sayfa hemen tazelenir.
                refreshAfterKoharuOperation()
            }
        }
    }

    /** Koharu işlemi sonrası aktif sayfanın baloncuk ve render katmanını tazeler. */
    private fun refreshAfterKoharuOperation() {
        val snapshot = _state.value
        if (snapshot.pages.isEmpty()) return
        val position = snapshot.currentIndex.coerceIn(0, snapshot.pages.lastIndex)
        loadAnalysisBubblesForPage(position, force = true)
        renderGeneration += 1
        renderItemsJob?.cancel()
        renderItemsJob = null
        pendingRenderCenter = null
        _state.update { it.copy(renderItemsByPage = emptyMap()) }
        ensureRenderItemsForCurrentPage()
    }

    private val _state = MutableStateFlow(ReaderUiState())
    val state: StateFlow<ReaderUiState> = _state.asStateFlow()

    val folders: StateFlow<List<Folder>> = libraryRepository.observeAllFolders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Kullanici temasi yukleme sirasinda kaydedilmis progress'i ezemez. */
    private var themeLoaded = false

    private var loadJob: Job? = null
    private var prefetchJob: Job? = null
    private var retryJob: Job? = null
    private var progressSaveJob: Job? = null
    private var seriesSettingsJob: Job? = null
    private var translationGlossaryJob: Job? = null
    private var renderItemsJob: Job? = null

    @Volatile
    private var pendingRenderCenter: Int? = null
    private var pageTranslationJob: Job? = null
    private var analysisJob: Job? = null
    private var liveTranslateJob: Job? = null
    private val autoTranslatedPaths = mutableSetOf<String>()
    private var generation: Long = 0L
    private var renderGeneration: Long = 0L

    private val inFlight = mutableSetOf<Int>()
    private val prefetchSemaphore = Semaphore(MAX_CONCURRENT_DOWNLOADS)
    private var streamPageList = listOf<DownloadPage>()
    private var streamRequest: StreamChapterRequest? = null
    private var cacheKey: ChapterCacheKey? = null
    private var localChapter: Chapter? = null

    /** Son ilerleme yazımları; dispose/onCleared'da [flushReadingProgressNow] ile tamamlanır. */
    @Volatile
    private var pendingLocalProgress: Pair<Long, Int>? = null

    @Volatile
    private var pendingStreamProgress: StreamProgress? = null

    private val historyRecorder = DebouncedHistoryRecorder<ReadingHistory>(
        scope = viewModelScope,
        writer = { entry -> historyRepository.record(entry) },
    )

    init {
        viewModelScope.launch {
            val savedMode = readerSettingsStore.themeMode()
            if (!themeLoaded) _state.update { it.copy(themeMode = savedMode) }
        }
        viewModelScope.launch {
            readerSettingsStore.observeGlobal().collect { global ->
                _state.update { current ->
                    current.copy(
                        globalSettings = global,
                        settings = resolveReaderSettings(global, current.seriesOverride),
                    )
                }
            }
        }
        viewModelScope.launch {
            translationSettingsStore.settings.collect { settings ->
                _state.update { it.copy(translationSettings = settings) }
            }
        }
        viewModelScope.launch {
            translationProfileStore.summaries.collect { profiles ->
                _state.update { it.copy(translationProfiles = profiles) }
            }
        }
    }

    /**
     * Seri anahtarına bağlanır ve override akışını dinler. Eski anahtarın
     * akışı iptal edilir; [token] yükleme kuşağına ait değilse yayın yok sayılır.
     */
    private fun bindSeriesKey(key: ReaderSeriesKey?, token: Long) {
        seriesSettingsJob?.cancel()
        seriesSettingsJob = null
        translationGlossaryJob?.cancel()
        translationGlossaryJob = null
        _state.update { current ->
            current.copy(
                seriesKey = key,
                seriesOverride = null,
                settings = resolveReaderSettings(current.globalSettings, null),
                translationGlossary = emptyMap(),
            )
        }
        if (key == null) return
        translationGlossaryJob = viewModelScope.launch {
            translationGlossaryStore.observe(key).collect { glossary ->
                if (token != generation) return@collect
                _state.update { if (it.seriesKey == key) it.copy(translationGlossary = glossary) else it }
            }
        }
        seriesSettingsJob = viewModelScope.launch {
            var firstEmission = true
            readerSettingsStore.observeSeriesOverride(key).collect { override ->
                if (token != generation) return@collect
                _state.update { current ->
                    if (current.seriesKey != key) {
                        current
                    } else {
                        val resolved = resolveReaderSettings(current.globalSettings, override)
                        if (firstEmission) {
                            current.copy(
                                seriesOverride = override,
                                settings = resolved,
                                fullscreen = resolved.fullscreen,
                                toolbarVisible = !resolved.fullscreen,
                            )
                        } else {
                            current.copy(seriesOverride = override, settings = resolved)
                        }
                    }
                }
                firstEmission = false
            }
        }
    }

    /** Ayarlar sayfasından gelen yamayı kapsama göre kalıcılaştırır ve anında uygular. */
    fun updateReaderSettings(scope: ReaderSettingsScope, patched: ReaderSettings) {
        val previousEffective = _state.value.settings
        val normalizedPatched = patched.normalized()
        when (scope) {
            ReaderSettingsScope.GLOBAL -> {
                _state.update { current ->
                    current.copy(
                        globalSettings = normalizedPatched,
                        settings = resolveReaderSettings(normalizedPatched, current.seriesOverride),
                    )
                }
                viewModelScope.launch { runCatching { readerSettingsStore.saveGlobal(normalizedPatched) } }
            }

            ReaderSettingsScope.SERIES -> {
                val key = _state.value.seriesKey ?: return
                val merged = (_state.value.seriesOverride ?: ReaderSettingsOverride())
                    .mergedPatch(previousEffective, normalizedPatched)
                val effectiveOverride = merged.takeIf { !it.isEmpty() }
                _state.update { current ->
                    if (current.seriesKey == key) {
                        current.copy(
                            seriesOverride = effectiveOverride,
                            settings = resolveReaderSettings(current.globalSettings, effectiveOverride),
                        )
                    } else {
                        current
                    }
                }
                viewModelScope.launch {
                    runCatching { readerSettingsStore.saveSeriesOverride(key, effectiveOverride) }
                }
            }
        }
        if (normalizedPatched.fullscreen != previousEffective.fullscreen) {
            _state.update {
                it.copy(
                    fullscreen = normalizedPatched.fullscreen,
                    toolbarVisible = !normalizedPatched.fullscreen,
                )
            }
        }
    }

    /** Bu serinin tüm override'larını siler; genel ayarlar aynen kalır. */
    fun resetSeriesSettings() {
        val key = _state.value.seriesKey ?: return
        val previousFullscreen = _state.value.settings.fullscreen
        _state.update { current ->
            current.copy(
                seriesOverride = null,
                settings = resolveReaderSettings(current.globalSettings, null),
            )
        }
        if (_state.value.settings.fullscreen != previousFullscreen) {
            val fullscreen = _state.value.settings.fullscreen
            _state.update { it.copy(fullscreen = fullscreen, toolbarVisible = !fullscreen) }
        }
        viewModelScope.launch { runCatching { readerSettingsStore.resetSeries(key) } }
    }

    /** Genel okuyucu ayarlarını varsayılanlara döndürür. Tema tercihi korunur. */
    fun resetGlobalSettings() {
        val previousFullscreen = _state.value.settings.fullscreen
        _state.update { current ->
            current.copy(
                globalSettings = ReaderSettings.DEFAULTS,
                settings = resolveReaderSettings(ReaderSettings.DEFAULTS, current.seriesOverride),
            )
        }
        val defaults = ReaderSettings.DEFAULTS
        if (defaults.fullscreen != previousFullscreen &&
            _state.value.seriesOverride?.fullscreen == null
        ) {
            _state.update {
                it.copy(fullscreen = defaults.fullscreen, toolbarVisible = !defaults.fullscreen)
            }
        }
        viewModelScope.launch { runCatching { readerSettingsStore.resetGlobal() } }
    }

    /** Okuyucu ceviri tercihlerini gunceller (genel ayarlar). */
    fun updateTranslationSettings(transform: (TranslationSettings) -> TranslationSettings) {
        _state.update { it.copy(translationSettings = transform(it.translationSettings).normalized()) }
        viewModelScope.launch { runCatching { translationSettingsStore.update(transform) } }
    }

    fun setActiveTranslationProfile(profileId: String) {
        updateTranslationSettings { it.copy(activeProfileId = profileId) }
    }

    /** Temiz okuma ayrımı: Kitap ikonu true, satır ortası/analiz false gönderir. */
    fun setCleanRead(clean: Boolean) {
        val flipsToRendered = clean && _state.value.renderLayerMode == RenderLayerMode.ORIGINAL
        _state.update {
            it.copy(
                cleanRead = clean,
                // #41: Kitap ikonu (temiz okuma) varsayılan olarak "Yerleştirilmiş"
                // katmanı açar; basılı tutunca anlık orijinal gösterilir.
                renderLayerMode = if (clean && it.renderLayerMode == RenderLayerMode.ORIGINAL) {
                    RenderLayerMode.RENDERED
                } else {
                    it.renderLayerMode
                },
            )
        }
        // Bayrağı çevirmek yetmez; yamalar da üretilsin (sayfalar yüklüyse).
        if (flipsToRendered) ensureRenderItemsForCurrentPage()
    }

    /**
     * "Bu sayfayı analiz et (debug)": [position] ekranda en çok yer kaplayan
     * sayfanın konumu olmalıdır (bkz. resolveMostVisiblePageIndex). Hem yerel
     * hem stream (yerel önbellek dosya yolu) sayfalarında çalışır; chapterId
     * stream'de null'dır.
     */
    fun analyzePageAt(position: Int) {
        val current = _state.value
        val page = current.pages.getOrNull(position)
            ?: current.pages.getOrNull(current.currentIndex)
            ?: return
        if (page.path.isBlank() || page.pageState != ReaderPageState.READY) {
            _state.update {
                it.copy(analysisError = str(R.string.reader_vm_page_not_ready_analysis))
            }
            return
        }
        val repository = analysisRepository
        if (repository == null) {
            _state.update { it.copy(analysisError = str(R.string.reader_vm_analysis_unavailable)) }
            return
        }
        val chapterId = current.chapterId.takeIf { it > 0 }
        claimLocalWork(current.chapterId)
        _state.update {
            it.copy(
                cleanRead = false,
                analysisInProgress = true,
                analysisError = null,
                analysisPagePath = page.path,
                analysisPageIndex = page.index,
            )
        }
        analysisJob?.cancel()
        analysisJob = viewModelScope.launch {
            try {
                val result = repository.analyzePage(
                    chapterId = chapterId,
                    pagePath = page.path,
                    pageIndex = page.index,
                    pageWidth = page.width,
                    pageHeight = page.height,
                )
                _state.update {
                    it.copy(
                        analysisInProgress = false,
                        analysisBubbles = result.bubbles.filter { bubble -> !bubble.isIgnored },
                        analysisDetectorName = result.detectorName,
                        analysisDiagnostic = result.diagnosticSummary.takeIf { it.isNotBlank() },
                        analysisDurationMs = result.durationMs,
                        analysisPagePath = result.pagePath,
                        analysisPageIndex = result.pageIndex,
                    )
                }
                if (_state.value.renderLayerMode != RenderLayerMode.ORIGINAL) {
                    ensureRenderItemsForCurrentPage()
                }
            } catch (cancellation: kotlinx.coroutines.CancellationException) {
                _state.update {
                    it.copy(
                        analysisInProgress = false,
                        analysisError = str(R.string.reader_vm_cancelled),
                    )
                }
                throw cancellation
            } catch (throwable: Throwable) {
                _state.update {
                    it.copy(
                        analysisInProgress = false,
                        analysisError = throwable.message ?: str(R.string.reader_vm_analysis_failed),
                    )
                }
            }
        }
    }

    /** Katman açıkken daha önce analiz edilmiş sayfanın kutularını yükler. */
    fun loadAnalysisBubblesForPage(position: Int, force: Boolean = false) {
        val repository = analysisRepository ?: return
        val current = _state.value
        val page = current.pages.getOrNull(position) ?: return
        if (page.path.isBlank() || (!force && current.analysisPagePath == page.path)) return
        viewModelScope.launch {
            val bubbles = runCatching { repository.getBubblesByPage(page.path) }
                .getOrDefault(emptyList())
            _state.update { state ->
                if (!force && state.analysisPagePath == page.path && !state.cleanRead) {
                    state
                } else if (bubbles.isEmpty()) {
                    state.copy(
                        analysisBubbles = emptyList(),
                        analysisPagePath = page.path,
                        analysisPageIndex = page.index,
                    )
                } else {
                    state.copy(
                        analysisBubbles = bubbles.filter { it -> !it.isIgnored },
                        analysisPagePath = page.path,
                        analysisPageIndex = page.index,
                    )
                }
            }
        }
    }

    /** Katman anahtarı (10-b): cleanRead'den bağımsız çalışır. */
    fun setRenderLayerMode(mode: RenderLayerMode) {
        _state.update { it.copy(renderLayerMode = mode, showOriginalWhilePressed = false) }
        if (mode != RenderLayerMode.ORIGINAL) ensureRenderItemsForCurrentPage()
    }

    /** Basılı tutunca anlık orijinal gösterimi (bırakınca katman geri gelir). */
    fun setShowOriginalWhilePressed(shown: Boolean) {
        _state.update { it.copy(showOriginalWhilePressed = shown) }
    }

    /**
     * İleriye dönük ön-yükleme penceresi (current-2 .. current+5) yamalarını
     * üretir. Diskte güncel yama varsa inpaint atlanır (bkz. RenderPatchGenerator).
     *
     * Pencere dışına çıkan sayfalar haritadan **çıkarılır**;
     * bitmap'ler GC'ye bırakılır. Burada elle `recycle()` çağrılmaz: Compose
     * overlay'i hâlâ eski bitmap'i çiziyor olabilir.
     */
    fun ensureRenderItemsForCurrentPage() {
        if (renderPatchGenerator == null) return
        val snapshot = _state.value
        val pages = snapshot.pages
        if (pages.isEmpty()) return
        val center = snapshot.currentIndex.coerceIn(0, pages.lastIndex)
        // İptal-restart yok: aktif iş varken yalnız en güncel merkez işaretlenir;
        // iş sayfa sayfa yayınlayarak ilerler, arada kalan merkezler atlanır.
        pendingRenderCenter = center
        if (renderItemsJob?.isActive == true) return
        renderItemsJob = viewModelScope.launch(Dispatchers.Default) {
            while (true) {
                val currentCenter = pendingRenderCenter ?: break
                pendingRenderCenter = null
                val generation = renderGeneration
                val settings = _state.value.translationSettings
                val renderedOnly = _state.value.renderLayerMode == RenderLayerMode.RENDERED
                val window = orderedRenderWindow(currentCenter, pages.size)
                val keepPaths = window.mapNotNull { pages.getOrNull(it)?.path }.toSet()
                _state.update { state ->
                    if (generation != renderGeneration) state
                    else state.copy(
                        renderItemsByPage = state.renderItemsByPage.filterKeys { it in keepPaths },
                    )
                }
                produceRenderPositions(
                    positions = window,
                    pages = pages,
                    settings = settings,
                    renderedOnly = renderedOnly,
                    shouldContinue = {
                        generation == renderGeneration &&
                            (pendingRenderCenter == null || pendingRenderCenter == currentCenter)
                    },
                    onPageProduced = { path, items ->
                        _state.update { state ->
                            if (generation == renderGeneration) {
                                state.copy(renderItemsByPage = state.renderItemsByPage + (path to items))
                            } else {
                                state
                            }
                        }
                    },
                )
                if (pendingRenderCenter == null) break
            }
        }
    }

    /** İleri kaydırma öncelikli pencere sırası: merkez, +1..+5, sonra -1,-2. */
    private fun orderedRenderWindow(center: Int, pageCount: Int): List<Int> {
        val forward = (center..(center + 5)).filter { it in 0 until pageCount }
        val backward = (center - 1 downTo center - 2).filter { it in 0 until pageCount }
        return forward + backward
    }

    /** Verilen konumların yamalarını üretir; her sayfa hazır oldukça yayınlar. */
    private suspend fun produceRenderPositions(
        positions: List<Int>,
        pages: List<ReaderPage>,
        settings: TranslationSettings,
        renderedOnly: Boolean,
        shouldContinue: () -> Boolean,
        onPageProduced: (String, List<TranslationRenderItem>) -> Unit,
    ) {
        val generator = renderPatchGenerator ?: return
        val chapterId = _state.value.chapterId
        val stitches = if (chapterId > 0L) {
            runCatching { analysisRepository?.getStitchGroups(chapterId) }
                .getOrNull().orEmpty()
        } else {
            emptyList()
        }
        val stitchGroupsByPage = mutableMapOf<String, MutableList<StitchedBubble>>()
        stitches.forEach { stitch ->
            stitch.parts.map { it.pagePath }.distinct().forEach { path ->
                stitchGroupsByPage.getOrPut(path) { mutableListOf() }.add(stitch)
            }
        }
        val coveredBubbleIds = stitches.flatMap { stitch -> stitch.parts.map { it.bubbleId } }.toSet()
        // Aynı parçayı içeren ikinci grup (örn. lob + sınır dikişi çakışması)
        // metni kayık ikinci kez çizmesin: sayfa başına ilk grup kazanır.
        val claimedPartsByPage = mutableMapOf<String, MutableSet<String>>()

        for (position in positions) {
            if (!shouldContinue()) return
            val page = pages.getOrNull(position) ?: continue
            if (page.path.isBlank() || page.pageState != ReaderPageState.READY) continue
            val bubbles = runCatching { analysisRepository?.getBubblesByPage(page.path) }
                .getOrNull().orEmpty()
            // Koharu tam-sayfa render'ı hazırsa ve sayfada elle düzenleme yoksa:
            // tek yama olarak bitmiş sayfayı göster (metin çizimi yok).
            val fullRendered = koharuCleanPageCache?.getFullRendered(page.path)
            if (fullRendered != null &&
                bubbles.none {
                    it.isManual || it.isTranslationManual || !it.translateOverride.isNullOrBlank()
                }
            ) {
                val bitmap = runCatching {
                    decodeKoharuFullRender(fullRendered.absolutePath)
                }.getOrNull()
                if (bitmap != null) {
                    val fullPage = com.fukivo.app.domain.analysis.BubbleBox(
                        0, 0, page.width, page.height,
                    )
                    onPageProduced(
                        page.path,
                        listOf(
                            TranslationRenderItem(
                                patchKey = "koharu-full|${page.path}",
                                patchBitmap = bitmap,
                                cropRect = fullPage,
                                innerRect = fullPage,
                                clipRect = fullPage,
                                lines = emptyList(),
                                fontSizeSp = 0f,
                            ),
                        ),
                    )
                    continue
                }
            }
            val items = mutableListOf<TranslationRenderItem>()

            // 1) Birleşik gruplar: tek çeviri kelime sınırında parçalara bölünür.
            stitchGroupsByPage[page.path].orEmpty().forEach { stitch ->
                val pagePartIds = stitch.parts
                    .filter { it.pagePath == page.path }.map { it.bubbleId }
                val claimed = claimedPartsByPage.getOrPut(page.path) { mutableSetOf() }
                if (pagePartIds.any { it in claimed }) return@forEach
                claimed += pagePartIds
                val combined = stitch.translatedText?.takeIf { it.isNotBlank() } ?: return@forEach
                // Parçalar sayfalar arası olabilir: ait oldukları sayfadan çöz.
                // Temizleme, kenara uzatılmış parça kutularıyla yapılır.
                val parts = resolveReaderStitchParts(stitch.parts, bubbles) { bubbleId ->
                    analysisRepository?.getBubbleById(bubbleId)
                } ?: return@forEach
                val texts = BoundaryTextSplitter.split(combined, stitchWeights(parts))
                val generated = runCatching {
                    generator.generateForStitchParts(parts, texts, settings, stitch.groupId)
                }.getOrNull().orEmpty()
                items += buildRenderItems(generated.filter { it.patch.pagePath == page.path })
            }

            // 2) Tekil baloncuklar. Birleşik grubun parçaları mükerrer çizilmez.
            val singles = bubbles.filter { bubble ->
                !bubble.isIgnored &&
                    bubble.id !in coveredBubbleIds &&
                    RenderEligibility.hasDisplayText(bubble) &&
                    (!renderedOnly ||
                        !bubble.translatedText.isNullOrBlank() ||
                        !bubble.translateOverride.isNullOrBlank())
            }
            val generatedSingles = singles.mapNotNull { bubble ->
                runCatching { generator.generate(bubble, settings) }.getOrNull()
            }
            items += buildRenderItems(generatedSingles)
            onPageProduced(page.path, items)
        }
    }

    private fun buildRenderItems(
        generated: List<com.fukivo.app.data.render.GeneratedPatch>,
    ): List<TranslationRenderItem> {
        if (generated.isEmpty()) return emptyList()
        val adjustedInners = TypesetLayoutEngine.deoverlapInnerRects(
            generated.map { it.patch.innerBox },
        )
        return generated.mapIndexed { index, gen ->
            val origInner = gen.patch.innerBox
            val shiftedInner = adjustedInners.getOrElse(index) { origInner }
            val baseClip = gen.typeset?.clipRect ?: origInner
            val (finalInner, finalClip) = TypesetLayoutEngine.alignDeoverlappedBoxes(
                origInner = origInner,
                shiftedInner = shiftedInner,
                origClip = baseClip,
                cropRect = gen.cropRect,
            )
            TranslationRenderItem(
                patchKey = gen.patch.patchKey,
                patchBitmap = gen.patchBitmap,
                cropRect = gen.cropRect,
                innerRect = finalInner,
                clipRect = finalClip,
                lines = gen.typeset?.lines ?: emptyList(),
                fontSizeSp = gen.typeset?.fontSizeSp ?: gen.patch.fontSizeSp,
                lineSpacing = gen.typeset?.lineSpacing ?: 1f,
                isOverflow = gen.typeset?.isOverflow ?: false,
                textColor = gen.textColor,
                strokeColor = gen.strokeColor,
            )
        }
    }

    /**
     * Birleşik çeviriyi parçalara dağıtırken kullanılan ağırlıklar; yazıcı
     * yolundaki (TranslatePageUseCase) alan oranıyla birebir aynıdır ki
     * parça metinleri ve dolayısıyla inputHash'leri eşleşsin.
     */
    private fun stitchWeights(parts: List<DetectedBubble>): List<Float> =
        parts.map { it.box.area.toFloat().coerceAtLeast(1f) }

    /**
     * "Bu sayfayı çevir" (üst çubuk) / canlı otomatik çeviri tetikleyicisi.
     * Aktif katman "Orijinal" ise otomatik olarak "Yerleştirilmiş"e geçilir.
     * [auto] true ise kullanıcı ayarıyla arka planda çalışır ve bilgi balonu
     * göstermez; yine de istek yalnızca kullanıcı ayarı açıkken atılır.
     */
    fun translatePageAt(position: Int, auto: Boolean = false) {
        val current = _state.value
        val page = current.pages.getOrNull(position) ?: return
        if (page.path.isBlank() || page.pageState != ReaderPageState.READY) {
            if (!auto) _state.update { it.copy(translationNotice = str(R.string.reader_vm_page_not_ready)) }
            return
        }
        if (auto && page.path in autoTranslatedPaths) return
        autoTranslatedPaths += page.path
        claimLocalWork(current.chapterId)
        _state.update {
            it.copy(
                renderLayerMode = if (it.renderLayerMode == RenderLayerMode.ORIGINAL) {
                    RenderLayerMode.RENDERED
                } else {
                    it.renderLayerMode
                },
                translatingPagePath = page.path,
                translationNotice = null,
            )
        }
        val useCase = translatePageUseCase
        if (useCase == null) {
            _state.update {
                it.copy(translatingPagePath = null, translationNotice = str(R.string.reader_vm_translation_unavailable))
            }
            return
        }
        pageTranslationJob?.cancel()
        pageTranslationJob = viewModelScope.launch {
            try {
                if (translatorResolver != null && translatorResolver.resolve() == null) {
                    _state.update {
                        it.copy(
                            translationNotice = str(R.string.reader_vm_no_active_engine),
                        )
                    }
                    return@launch
                }
                val settings = _state.value.translationSettings
                val result = useCase.translatePage(
                    chapterId = _state.value.chapterId,
                    pagePath = page.path,
                    settings = settings,
                    glossary = _state.value.translationGlossary,
                    pageIndexHint = (page.index - 1).coerceAtLeast(0),
                )
                val notice = when {
                    result.needsTranslator ->
                        str(R.string.reader_vm_no_active_engine)

                    result.error != null -> result.error
                    result.translatedBubbles == 0 &&
                        result.translatedStitches == 0 &&
                        result.renderedPatches == 0 -> if (auto) null else str(R.string.reader_vm_no_bubbles_to_translate)
                    auto -> null
                    else -> str(R.string.reader_vm_page_translated)
                }
                if (notice != null) _state.update { it.copy(translationNotice = notice) }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (throwable: Throwable) {
                if (!auto) {
                    _state.update {
                        it.copy(translationNotice = throwable.message ?: str(R.string.reader_vm_translation_failed))
                    }
                }
            } finally {
                _state.update { it.copy(translatingPagePath = null) }
                loadAnalysisBubblesForPage(position)
                ensureRenderItemsForCurrentPage()
            }
        }
    }

    /** 4. sekmedeki "Canlı otomatik çeviri" anahtarı (varsayılan kapalı). */
    fun setLiveAutoTranslate(enabled: Boolean) {
        updateTranslationSettings { it.copy(liveAutoTranslate = enabled) }
        if (enabled) {
            val position = _state.value.currentIndex
            if (_state.value.pageCount > 0) translatePageAt(position, auto = true)
        }
    }

    fun clearTranslationNotice() {
        if (_state.value.translationNotice != null) {
            _state.update { it.copy(translationNotice = null) }
        }
    }

    /**
     * Görünür sayfa değiştiğinde canlı çeviri. Yalnızca kullanıcı ayarı açıksa
     * ve bölüm yerel (indirilmiş) ise çalışır; her sayfa ilk turda bir kez.
     */
    private fun maybeLiveTranslate(position: Int) {
        val state = _state.value
        if (!state.translationSettings.liveAutoTranslate) return
        if (state.sourceKind != ReaderSourceKind.LOCAL || state.chapterId <= 0L) return
        val page = state.pages.getOrNull(position) ?: return
        if (page.pageState != ReaderPageState.READY || page.path.isBlank()) return
        if (page.path in autoTranslatedPaths) return
        translatePageAt(position, auto = true)
    }

    /** Baloncuk çeviri sheet'i: elle düzenlenen metin otomatik çeviriyle ezilmez. */
    fun saveBubbleTranslation(bubble: DetectedBubble, text: String) {
        val repository = analysisRepository ?: return
        val trimmed = text.trim()
        val updated = bubble.copy(
            translatedText = trimmed.ifBlank { null },
            isTranslationManual = trimmed.isNotBlank(),
        )
        viewModelScope.launch {
            runCatching { repository.saveBubble(updated) }
            _state.update { state ->
                state.copy(
                    analysisBubbles = state.analysisBubbles.map { if (it.id == bubble.id) updated else it },
                )
            }
            ensureRenderItemsForCurrentPage()
        }
    }

    /** Baloncuk çevirisini temizler; otomatik çeviri yeniden doldurabilir. */
    fun clearBubbleTranslation(bubble: DetectedBubble) = saveBubbleTranslation(bubble, "")

    /** Sheet'teki tür / punto / temizleme / kaynak metin düzenlemelerini kaydeder. */
    fun updateBubblePipelineSettings(
        bubble: DetectedBubble,
        manualFontSizeSp: Float?,
        manualCleanMethod: com.fukivo.app.domain.render.CleanMethod?,
        manualType: com.fukivo.app.domain.analysis.BubbleType?,
        translateOverride: String?,
    ) {
        val repository = analysisRepository ?: return
        val updated = bubble.copy(
            manualFontSizeSp = manualFontSizeSp,
            manualCleanMethod = manualCleanMethod,
            manualType = manualType,
            translateOverride = translateOverride?.trim()?.ifBlank { null },
        )
        viewModelScope.launch {
            runCatching { repository.saveBubble(updated) }
            _state.update { state ->
                state.copy(
                    analysisBubbles = state.analysisBubbles.map { if (it.id == bubble.id) updated else it },
                )
            }
            ensureRenderItemsForCurrentPage()
        }
    }

    /** Geçici motorla yeniden çevir; [shorten] true ise "kısa tut" yönergesi eklenir. */
    fun retranslateBubble(
        bubble: DetectedBubble,
        shorten: Boolean,
        successNotice: String? = null,
    ) {
        val useCase = translatePageUseCase ?: return
        val position = _state.value.pages.indexOfFirst { it.path == bubble.pagePath }
        claimLocalWork(_state.value.chapterId)
        pageTranslationJob?.cancel()
        pageTranslationJob = viewModelScope.launch {
            _state.update { it.copy(translatingPagePath = bubble.pagePath, translationNotice = null) }
            try {
                val translated = useCase.retranslateBubble(
                    bubble = bubble,
                    settings = _state.value.translationSettings,
                    glossary = _state.value.translationGlossary,
                    shorten = shorten,
                )
                val notice = when {
                    translated == null ->
                        str(R.string.reader_vm_retranslate_failed)
                    successNotice != null -> successNotice
                    shorten -> str(R.string.reader_vm_retranslated_shortened)
                    else -> str(R.string.reader_vm_retranslated)
                }
                _state.update { it.copy(translationNotice = notice) }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (throwable: Throwable) {
                _state.update {
                    it.copy(translationNotice = throwable.message ?: str(R.string.reader_vm_retranslate_error))
                }
            } finally {
                _state.update { it.copy(translatingPagePath = null) }
                if (position >= 0) loadAnalysisBubblesForPage(position)
                ensureRenderItemsForCurrentPage()
            }
        }
    }

    /** Tek diyalogdan yapılan baloncuk düzenlemesini kaydeder. */
    fun saveBubbleEdit(bubble: com.fukivo.app.domain.analysis.DetectedBubble) {
        val repository = analysisRepository ?: return
        viewModelScope.launch {
            runCatching { repository.saveBubble(bubble) }
            _state.update { state ->
                state.copy(
                    analysisBubbles = state.analysisBubbles.map { existing ->
                        if (existing.id == bubble.id) bubble else existing
                    },
                )
            }
        }
    }

    fun clearAnalysisError() {
        _state.update { it.copy(analysisError = null) }
    }

    /** Seri sozlugune yeni terim ekler. */
    fun addGlossaryTerm(source: String, target: String) {
        val key = _state.value.seriesKey ?: return
        val cleanSource = source.trim()
        val cleanTarget = target.trim()
        if (cleanSource.isEmpty() || cleanTarget.isEmpty()) return
        _state.update { current ->
            current.copy(
                translationGlossary = current.translationGlossary + (cleanSource to cleanTarget),
                translationNotice = str(R.string.reader_vm_glossary_added, cleanSource, cleanTarget),
            )
        }
        viewModelScope.launch {
            runCatching { translationGlossaryStore.upsert(key, cleanSource, cleanTarget) }
        }
    }

    fun removeGlossaryTerm(source: String) {
        val key = _state.value.seriesKey ?: return
        _state.update { current ->
            current.copy(translationGlossary = current.translationGlossary - source)
        }
        viewModelScope.launch {
            runCatching { translationGlossaryStore.remove(key, source) }
        }
    }

    fun loadLocal(chapterId: Long) {
        cancelPrefetch()
        cancelRetry()
        val token = ++generation
        val loadRenderGeneration = ++renderGeneration
        loadJob?.cancel()
        // Bölüm değişimi: eski bölümün analiz/çeviri coroutine'i yeni state'e yazmasın.
        analysisJob?.cancel()
        pageTranslationJob?.cancel()
        resetStream()
        val resolvedInitial = resolveReaderSettings(_state.value.globalSettings, null)
        _state.update {
            it.copy(
                isLoading = true,
                error = null,
                chapterId = chapterId,
                readerKey = "local-$chapterId",
                sourceKind = ReaderSourceKind.LOCAL,
                pages = emptyList(),
                currentIndex = 0,
                restoredPosition = 0,
                isRestoringProgress = true,
                seriesKey = null,
                seriesOverride = null,
                settings = resolvedInitial,
                fullscreen = resolvedInitial.fullscreen,
                toolbarVisible = !resolvedInitial.fullscreen,
            )
        }
        bindSeriesKey(null, token)

        viewModelScope.launch(Dispatchers.IO) {
            val chapter = readerRepository.getChapter(chapterId)
            if (chapter == null) {
                if (token != generation || loadRenderGeneration != renderGeneration) return@launch
                _state.update { it.copy(isLoading = false, error = str(R.string.reader_vm_chapter_not_found)) }
                return@launch
            }
            localChapter = chapter

            val pages = readerRepository.getPages(chapterId)
            val siblings = readerRepository.getSiblingChapters(chapterId)
            val saved = readingProgressStore.lastIndex(chapterId)
            val restored = saved?.coerceIn(0, (pages.size - 1).coerceAtLeast(0)) ?: 0
            val next = ChapterNavigator.findNext(siblings, chapterId)
            val previous = ChapterNavigator.findPrevious(siblings, chapterId)
            if (token != generation || loadRenderGeneration != renderGeneration) return@launch
            bindSeriesKey(readerSeriesKeyForLocalChapter(chapter), token)

            // Çevrilmiş içerik varsa açılışta katman otomatik "Yerleştirilmiş" olur
            // (kitap ikonu/satır ortası fark etmez); sonradan elle seçim ezilmez.
            val hasTranslatedContent = try {
                val repo = analysisRepository
                repo != null && pages.isNotEmpty() && (
                    repo.getStitchGroups(chapterId).any { !it.translatedText.isNullOrBlank() } ||
                        pages.any { page ->
                            repo.getBubblesByPage(page.originalPath)
                                .any { !it.translatedText.isNullOrBlank() }
                        }
                    )
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                false
            }
            if (token != generation || loadRenderGeneration != renderGeneration) return@launch

            val finalMode = autoRenderLayerMode(hasTranslatedContent, _state.value.renderLayerMode)
            val readerPages = pages.map { page ->
                ReaderPage(
                    id = page.id,
                    index = page.index,
                    path = page.originalPath,
                    width = page.width,
                    height = page.height,
                )
            }
            // İlk kareden itibaren Türkçe: yalnız görünür sayfa (+sonraki) senkron üretilir;
            // kalan pencere arka planda kuyrukla gelir.
            val initialItems = mutableMapOf<String, List<TranslationRenderItem>>()
            if (finalMode != RenderLayerMode.ORIGINAL && readerPages.isNotEmpty()) {
                val initialPositions = listOf(restored, restored + 1)
                    .filter { it in readerPages.indices }
                produceRenderPositions(
                    positions = initialPositions,
                    pages = readerPages,
                    settings = _state.value.translationSettings,
                    renderedOnly = finalMode == RenderLayerMode.RENDERED,
                    shouldContinue = {
                        token == generation && loadRenderGeneration == renderGeneration
                    },
                    onPageProduced = { path, items -> initialItems[path] = items },
                )
            }
            if (token != generation || loadRenderGeneration != renderGeneration) return@launch

            _state.update {
                it.copy(
                    chapterId = chapterId,
                    chapterTitle = chapter.title,
                    pages = readerPages,
                    currentIndex = restored,
                    restoredPosition = restored,
                    isRestoringProgress = false,
                    isLoading = false,
                    error = null,
                    hasNext = next != null,
                    hasPrevious = previous != null,
                    nextChapterId = next?.id,
                    previousChapterId = previous?.id,
                    renderLayerMode = finalMode,
                    renderItemsByPage = initialItems,
                    fullscreen = it.settings.fullscreen,
                    toolbarVisible = !it.settings.fullscreen,
                )
            }
            if (_state.value.renderLayerMode != RenderLayerMode.ORIGINAL) {
                ensureRenderItemsForCurrentPage()
            }
        }
    }

    fun loadStream(request: StreamChapterRequest) {
        cancelPrefetch()
        cancelRetry()
        val token = ++generation
        val loadRenderGeneration = ++renderGeneration
        loadJob?.cancel()
        // Bölüm değişimi: eski bölümün analiz/çeviri coroutine'i yeni state'e yazmasın.
        analysisJob?.cancel()
        pageTranslationJob?.cancel()

        val key = ChapterCacheKey(sourceId = request.sourceId, chapterUrl = request.chapterUrl)
        resetStream(request, key)
        val resolvedInitial = resolveReaderSettings(_state.value.globalSettings, null)
        _state.update {
            it.copy(
                isLoading = true,
                error = null,
                chapterId = 0L,
                readerKey = "stream-${request.sourceId}-${request.chapterUrl}",
                sourceKind = ReaderSourceKind.STREAM,
                chapterTitle = request.chapterName.ifBlank { request.mangaTitle }
                    .ifBlank { str(R.string.notification_chapter_fallback) },
                pages = emptyList(),
                currentIndex = 0,
                restoredPosition = 0,
                isRestoringProgress = true,
                hasNext = false,
                hasPrevious = false,
                nextChapterId = null,
                previousChapterId = null,
                seriesKey = null,
                seriesOverride = null,
                settings = resolvedInitial,
                fullscreen = resolvedInitial.fullscreen,
                toolbarVisible = !resolvedInitial.fullscreen,
            )
        }
        bindSeriesKey(readerSeriesKeyForSource(request.sourceId, request.mangaUrl), token)

        loadJob = viewModelScope.launch(Dispatchers.IO) {
            val progress = runCatching { streamProgressStore.get(request.sourceId, request.chapterUrl) }.getOrNull()
            val keySource = key
            val savedPosition = progress?.lastPageIndex?.coerceAtLeast(0) ?: 0
            val fullCachePageCount = progress?.pageCount?.takeIf { it > 0 }
            if (fullCachePageCount != null && streamPageCache.hasCompleteCache(keySource, fullCachePageCount)) {
                val cachedPages = readCachedPages(keySource, fullCachePageCount)
                if (cachedPages != null) {
                    val restored = savedPosition.coerceIn(0, (cachedPages.size - 1).coerceAtLeast(0))
                    if (token != generation || loadRenderGeneration != renderGeneration) return@launch
                    _state.update {
                        it.copy(
                            pages = cachedPages,
                            currentIndex = restored,
                            restoredPosition = restored,
                            isRestoringProgress = false,
                            isLoading = false,
                            error = null,
                            fullscreen = it.settings.fullscreen,
                            toolbarVisible = !it.settings.fullscreen,
                        )
                    }
                    return@launch
                }
            }

            val extensionDelegate = ExtensionPageSource(request.source, request.originalChapter)
            val rawPages = try {
                extensionDelegate.getPageList()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (error: Throwable) {
                if (token != generation || loadRenderGeneration != renderGeneration) return@launch
                _state.update {
                    it.copy(
                        isLoading = false,
                        error = error.message ?: str(R.string.reader_vm_page_list_failed),
                        cloudflare = hasCloudflareCause(error),
                    )
                }
                return@launch
            }

            if (rawPages.isEmpty()) {
                if (token != generation || loadRenderGeneration != renderGeneration) return@launch
                _state.update { it.copy(isLoading = false, error = str(R.string.reader_vm_no_pages_to_download)) }
                return@launch
            }

            streamPageList = rawPages
            val pageCount = rawPages.size
            val restored = savedPosition.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
            if (token != generation || loadRenderGeneration != renderGeneration) return@launch
            _state.update {
                it.copy(
                    pages = List(pageCount) { index -> pendingPage(index) },
                    currentIndex = restored,
                    restoredPosition = restored,
                    isRestoringProgress = false,
                    isLoading = false,
                    error = null,
                    fullscreen = it.settings.fullscreen,
                    toolbarVisible = !it.settings.fullscreen,
                )
            }
        }
    }

    /** LazyColumn rendering konumu; aktif once 3. Pending sayfalar sabit yukseklikte. */
    fun onPageVisible(position: Int) {
        val pageCount = _state.value.pageCount
        if (pageCount <= 0) return
        val clamped = position.coerceIn(0, pageCount - 1)
        // Kaldığı yerden devam geri yüklemesi bitmeden ilerleme yazma:
        // ilk karedeki geçici konumlar kayıtlı ilerlemenin üzerine yazamaz.
        // Stream'de sayfa ön yüklemesi yine de sürsün.
        if (_state.value.isRestoringProgress) {
            if (_state.value.sourceKind == ReaderSourceKind.STREAM) {
                scheduleStreamPageLoads(clamped)
            }
            return
        }
        val changed = _state.value.currentIndex != clamped
        if (changed) _state.update { it.copy(currentIndex = clamped) }

        when (_state.value.sourceKind) {
            ReaderSourceKind.LOCAL -> persistLocal(clamped)
            ReaderSourceKind.STREAM -> {
                persistStream(clamped)
                scheduleStreamPageLoads(clamped)
            }
        }
        maybeLiveTranslate(clamped)
    }

    /** UI geri yükleme kaydırma adımlarını işaretler (mod değişimi vb.). */
    fun setRestoringProgress(restoring: Boolean) {
        if (_state.value.isRestoringProgress != restoring) {
            _state.update { it.copy(isRestoringProgress = restoring) }
        }
    }

    /**
     * Bekleyen ilerleme yazımlarını iptal edilemez şekilde tamamlar.
     * Ekran dispose'ında ve [onCleared]'da çağrılır; viewModelScope iptalinden etkilenmez.
     */
    fun flushReadingProgressNow() {
        val local = pendingLocalProgress
        val stream = pendingStreamProgress
        if (local == null && stream == null) return
        historyFlushScope.launch {
            withContext(NonCancellable) {
                if (local != null) {
                    runCatching { readingProgressStore.saveLastIndex(local.first, local.second) }
                }
                if (stream != null) {
                    runCatching { streamProgressStore.save(stream) }
                }
            }
        }
    }

    /** Hatali sayfa tekrar; tap retry + Cloudflare sonrasi retry. */
    fun retryPage(renderPosition: Int) {
        if (_state.value.sourceKind != ReaderSourceKind.STREAM) return
        val pageCount = _state.value.pageCount
        if (renderPosition !in 0 until pageCount) return

        cancelRetry()
        prefetchJob?.cancel()
        prefetchJob = null
        setRenderPage(renderPosition) { page ->
            page.copy(pageState = ReaderPageState.PENDING, cloudflare = false, message = null, path = "")
        }
        val token = generation
        retryJob = viewModelScope.launch(Dispatchers.IO) {
            ensureStreamPage(renderPosition, token, forceRetry = true)
        }
    }

    fun cancelPrefetch() {
        prefetchJob?.cancel()
        prefetchJob = null
        inFlight.clear()
    }

    private fun cancelRetry() {
        retryJob?.cancel()
        retryJob = null
    }

    fun cloudflareUrl(): String? =
        streamRequest?.source?.baseUrl?.takeIf { it.isNotBlank() }

    fun isStreamSourceAvailable(): Boolean = streamRequest?.source != null

    fun downloadTitle(): String =
        streamRequest?.mangaTitle?.takeIf { it.isNotBlank() }
            ?: _state.value.chapterTitle.ifBlank { str(R.string.notification_chapter_fallback) }

    fun createFolder(name: String, onCreated: (Long?) -> Unit) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            onCreated(null)
            return
        }
        viewModelScope.launch {
            val folder = runCatching { libraryRepository.createFolder(null, trimmed) }.getOrNull()
            onCreated(folder?.id)
        }
    }

    suspend fun downloadToFolder(folderId: Long, userAgent: String): Boolean {
        val request = streamRequest ?: error(str(R.string.reader_vm_download_stream_only))
        if (_state.value.sourceKind != ReaderSourceKind.STREAM) error(str(R.string.reader_vm_local_chapter_downloaded))

        val pageCount = _state.value.pageCount
        if (pageCount <= 0) error(str(R.string.reader_vm_no_pages_to_download))
        val key = cacheKey ?: error(str(R.string.reader_vm_cache_key_missing))
        val extensionDelegate = ExtensionPageSource(request.source, request.originalChapter)
        val fullCached = streamPageCache.hasCompleteCache(key, pageCount)
        val pageList = when {
            fullCached -> syntheticCachedPageList(pageCount)
            streamPageList.isNotEmpty() -> streamPageList
            else -> extensionDelegate.getPageList()
        }
        if (pageList.isEmpty()) error(str(R.string.reader_vm_no_pages_to_download))

        // Daha once indirilmis ayni kaynak + chapter kaydi varsa sessizce kopyalama.
        val alreadyDownloaded = repositoryHasDownloadedChapter(request)
        if (alreadyDownloaded) error(str(R.string.reader_vm_chapter_already_downloaded))

        val cachedPageSource = CachedStreamPageSource(
            delegate = extensionDelegate,
            cache = streamPageCache,
            cacheKey = key,
            cachedPageList = pageList,
        )
        val chapterName = request.chapterName.ifBlank { str(R.string.notification_chapter_fallback) }
        val originalChapter = request.originalChapter
        val downloadRequest = ChapterDownloadRequest(
            id = UUID.randomUUID().toString(),
            chapterName = chapterName,
            folderId = folderId,
            pageUrl = request.chapterUrl,
            pageTitle = request.mangaTitle.ifBlank { chapterName },
            userAgent = userAgent,
            images = emptyList(),
            sourceId = request.sourceId,
            mangaUrl = request.mangaUrl,
            chapterUrl = request.chapterUrl,
            kind = DownloadQueueKind.STREAM_CACHED,
            sourceRuntimeId = request.sourceRuntimeId,
            chapterRelativeUrl = runCatching { originalChapter.url }.getOrNull()
                ?.takeIf { it.isNotBlank() },
            chapterMemo = runCatching { originalChapter.memo.toString() }.getOrNull(),
        )

        val queueId = downloadManager.enqueueAwaiting(downloadRequest, cachedPageSource)
        if (queueId < 0L) error(str(R.string.reader_vm_folder_not_found))
        return true
    }

    /** Foreground service kapisi ekran tarafindan kontrol edilir; burada sessiz drop yok. */
    fun foregroundGateMessage(): String = str(R.string.reader_vm_foreground_gate)

    private suspend fun repositoryHasDownloadedChapter(request: StreamChapterRequest): Boolean {
        val mangaUrl = request.mangaUrl
        val downloaded = libraryRepository.observeDownloadedChapters(mangaUrl).first()
        val matcher = DownloadedChapterIndex(downloaded)
        return matcher.contains(request.sourceId, request.chapterUrl) ||
            downloaded.any { chapter ->
                chapter.sourceId == request.sourceId && chapter.chapterUrl == request.chapterUrl
            }
    }

    private fun scheduleStreamPageLoads(renderPosition: Int) {
        if (_state.value.sourceKind != ReaderSourceKind.STREAM) return
        cancelPrefetch()
        val token = generation
        prefetchJob = viewModelScope.launch(Dispatchers.IO) {
            // Constraint: aktif sayfa once, ardindan ileriye 3 sayfa; max3 concurrent.
            val orderedTargets = streamPrefetchRenderPositions(
                renderPosition = renderPosition,
                pageCount = _state.value.pageCount,
                prefetchAhead = PREFETCH_AHEAD,
            )
            if (orderedTargets.isEmpty()) return@launch
            ensureStreamPage(orderedTargets.first(), token)
            coroutineScope {
                orderedTargets.drop(1).map { targetRenderPosition ->
                    async {
                        prefetchSemaphore.withPermit {
                            ensureStreamPage(targetRenderPosition, token)
                        }
                    }
                }.awaitAll()
            }
        }
    }

    private suspend fun ensureStreamPage(
        renderPosition: Int,
        token: Long,
        forceRetry: Boolean = false,
    ): Boolean {
        if (token != generation || _state.value.sourceKind != ReaderSourceKind.STREAM) return false
        val currentPages = _state.value.pages
        if (renderPosition !in currentPages.indices) return false

        val currentPage = currentPages[renderPosition]
        if (currentPage.pageState == ReaderPageState.READY && File(currentPage.path).isFile) return true
        if (currentPage.pageState == ReaderPageState.FAILED && !forceRetry) return false

        val key = cacheKey ?: return false
        val sourceIndex = sourceIndexForRender(renderPosition)
        val cached = streamPageCache.findCachedPage(key, sourceIndex)
        if (cached != null) {
            markCached(renderPosition, cached)
            return true
        }

        if (!inFlight.add(renderPosition)) return false
        setRenderPage(renderPosition) { it.copy(pageState = ReaderPageState.PENDING, cloudflare = false, message = null) }

        return try {
            val request = streamRequest ?: return false
            val extensionDelegate = ExtensionPageSource(request.source, request.originalChapter)
            val cachedPageSource = CachedStreamPageSource(extensionDelegate, streamPageCache, key)
            val sourcePage = streamPageList.getOrNull(renderPosition)
                ?: return markFailed(renderPosition, str(R.string.reader_vm_page_source_missing), false)
            val result = cachedPageSource.fetch(sourcePage)
            if (token != generation) return false

            when (result) {
                is FetchResult.Success -> {
                    val renderFile = streamPageCache.findCachedPage(key, sourceIndex)
                    if (renderFile == null) {
                        return markFailed(renderPosition, str(R.string.reader_vm_cache_page_missing), false)
                    }
                    markCached(renderPosition, renderFile)
                    true
                }

                is FetchResult.Failure -> markFailed(renderPosition, result.reason, result.cloudflare)
            }
        } catch (cancellation: CancellationException) {
            if (token == generation && _state.value.sourceKind == ReaderSourceKind.STREAM) {
                setRenderPage(renderPosition) { page ->
                    page.copy(pageState = ReaderPageState.PENDING, cloudflare = false, message = null)
                }
            }
            throw cancellation
        } catch (error: Throwable) {
            if (token != generation) return false
            markFailed(renderPosition, error.message ?: str(R.string.reader_vm_unknown_error), hasCloudflareCause(error))
        } finally {
            inFlight.remove(renderPosition)
        }
    }

    private suspend fun readCachedPages(key: ChapterCacheKey, pageCount: Int): List<ReaderPage>? {
        val pages = mutableListOf<ReaderPage>()
        repeat(pageCount) { renderIndex ->
            val file = streamPageCache.findCachedPage(key, renderIndex) ?: return null
            val widthHeight = runCatching { ImageDimensions.read(file) }.getOrDefault(0 to 0)
            pages += ReaderPage(
                id = -(renderIndex + 1L),
                index = renderIndex + 1,
                path = file.absolutePath,
                width = widthHeight.first,
                height = widthHeight.second,
                pageState = ReaderPageState.READY,
            )
        }
        return pages
    }

    private fun markCached(renderPosition: Int, file: File) {
        val (width, height) = runCatching { ImageDimensions.read(file) }.getOrDefault(0 to 0)
        setRenderPage(renderPosition) { page ->
            page.copy(
                pageState = ReaderPageState.READY,
                path = file.absolutePath,
                width = width,
                height = height,
                cloudflare = false,
                message = null,
            )
        }
    }

    private fun markFailed(renderPosition: Int, message: String, cloudflare: Boolean): Boolean {
        setRenderPage(renderPosition) { page ->
            page.copy(
                pageState = ReaderPageState.FAILED,
                path = "",
                cloudflare = cloudflare,
                message = message.ifBlank { str(R.string.reader_vm_load_failed) },
            )
        }
        return false
    }

    private fun setRenderPage(renderPosition: Int, transform: (ReaderPage) -> ReaderPage) {
        _state.update { current ->
            if (renderPosition !in current.pages.indices) return@update current
            val pages = current.pages.toMutableList()
            pages[renderPosition] = transform(pages[renderPosition])
            current.copy(pages = pages.toList())
        }
    }

    private fun pendingPage(renderIndex: Int) = ReaderPage(
        id = -(renderIndex + 1L),
        index = renderIndex + 1,
        path = "",
        width = 0,
        height = 0,
        pageState = ReaderPageState.PENDING,
    )

    private fun sourceIndexForRender(renderPosition: Int): Int {
        val sourcePage = streamPageList.getOrNull(renderPosition) as? DownloadPage.Extension
        return sourcePage?.page?.index?.takeIf { it >= 0 } ?: renderPosition
    }

    private fun persistLocal(position: Int) {
        val chapterId = _state.value.chapterId
        if (chapterId == 0L) return
        val clamped = position.coerceAtLeast(0)
        val pageCount = _state.value.pageCount
        val chapter = localChapter
        pendingLocalProgress = chapterId to clamped
        viewModelScope.launch {
            readingProgressStore.saveLastIndex(chapterId, clamped)
            if (chapter != null && pageCount > 0) {
                val folderName = runCatching {
                    libraryRepository.getFolder(chapter.folderId)?.name
                }.getOrNull()
                historyRecorder.submit(
                    chapter.toHistoryEntry(
                        lastPageIndex = clamped.coerceIn(0, pageCount - 1),
                        pageCount = pageCount,
                        mangaTitle = folderName?.takeIf { it.isNotBlank() } ?: chapter.title,
                    ),
                )
            }
        }
    }

    private fun persistStream(renderPosition: Int) {
        val request = streamRequest ?: return
        val pageCount = _state.value.pageCount
        if (pageCount <= 0) return
        val lastPageIndex = renderPosition.coerceIn(0, pageCount - 1)
        val progress = StreamProgress(
            sourceId = request.sourceId,
            chapterUrl = request.chapterUrl,
            mangaUrl = request.mangaUrl,
            lastPageIndex = lastPageIndex,
            pageCount = pageCount,
            completed = lastPageIndex == pageCount - 1,
            updatedAt = System.currentTimeMillis(),
        )
        pendingStreamProgress = progress
        progressSaveJob?.cancel()
        progressSaveJob = viewModelScope.launch { streamProgressStore.save(progress) }
        historyRecorder.submit(request.toHistoryEntry(lastPageIndex, pageCount))
    }

    private fun Chapter.toHistoryEntry(
        lastPageIndex: Int,
        pageCount: Int,
        mangaTitle: String,
    ): ReadingHistory = ReadingHistory(
        id = 0,
        entryKey = ReadingHistoryKey.forChapter(sourceId, chapterUrl, id),
        isLocal = true,
        chapterId = id,
        sourceId = sourceId,
        sourceRuntimeId = null,
        mangaUrl = mangaUrl,
        chapterUrl = chapterUrl,
        relativeUrl = null,
        mangaTitle = mangaTitle,
        chapterName = title,
        coverUrl = null,
        chapterNumber = -1f,
        dateUpload = 0,
        scanlator = null,
        chapterMemo = null,
        lastPageIndex = lastPageIndex,
        pageCount = pageCount,
        readAt = System.currentTimeMillis(),
    )

    private fun StreamChapterRequest.toHistoryEntry(
        lastPageIndex: Int,
        pageCount: Int,
    ): ReadingHistory {
        val original = originalChapter
        return ReadingHistory(
            id = 0,
            entryKey = ReadingHistoryKey.forChapter(sourceId, chapterUrl, null),
            isLocal = false,
            chapterId = null,
            sourceId = sourceId,
            sourceRuntimeId = sourceRuntimeId,
            mangaUrl = mangaUrl,
            chapterUrl = chapterUrl,
            relativeUrl = runCatching { original.url }.getOrNull(),
            mangaTitle = mangaTitle.ifBlank { chapterName },
            chapterName = chapterName,
            coverUrl = runCatching { manga.thumbnail_url }.getOrNull(),
            chapterNumber = runCatching { original.chapter_number }.getOrDefault(-1f),
            dateUpload = runCatching { original.date_upload }.getOrDefault(0L),
            scanlator = runCatching { original.scanlator }.getOrNull(),
            chapterMemo = runCatching { original.memo.toString() }.getOrNull(),
            lastPageIndex = lastPageIndex,
            pageCount = pageCount,
            readAt = System.currentTimeMillis(),
        )
    }

    private fun resetStream() {
        streamPageList = emptyList()
        streamRequest = null
        cacheKey = null
        localChapter = null
    }

    private fun resetStream(request: StreamChapterRequest, key: ChapterCacheKey) {
        streamPageList = emptyList()
        streamRequest = request
        cacheKey = key
        localChapter = null
    }

    /** Okuyucuyu aydınlık/karanlık mod arasında değiştirir ve tercihi saklar. */
    fun toggleTheme(currentlyDark: Boolean) {
        themeLoaded = true
        val newMode = if (currentlyDark) ReaderThemeMode.LIGHT else ReaderThemeMode.DARK
        _state.update { it.copy(themeMode = newMode) }
        viewModelScope.launch { readerSettingsStore.setThemeMode(newMode) }
    }

    /**
     * Tek dokunus: arac cubugunu ve tam ekrani birlikte degistirir.
     * Tam ekrana gecerken arac cubugu gizlenir, cikarken geri gelir.
     */
    fun toggleChrome() {
        val newFullscreen = !_state.value.fullscreen
        _state.update {
            it.copy(
                fullscreen = newFullscreen,
                toolbarVisible = !newFullscreen,
            )
        }
    }

    override fun onCleared() {
        // Bekleyen gecmis kaydi iptal edilen viewModelScope yerine bagimsiz
        // kapsamda `NonCancellable` ile tamamlanir.
        historyRecorder.flushOnClear(historyFlushScope)
        flushReadingProgressNow()
        cancelPrefetch()
        cancelRetry()
        loadJob?.cancel()
        progressSaveJob?.cancel()
        renderGeneration += 1
        super.onCleared()
    }

    private companion object {
        const val PREFETCH_AHEAD = 3
        const val MAX_CONCURRENT_DOWNLOADS = 3
        val historyFlushScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}

/**
 * Açılışta otomatik katman kararı: çevrilmiş içerik varsa ve kullanıcı bu
 * oturumda başka seçim yapmadıysa (hâlâ ORIGINAL) katman RENDERED olur;
 * elle seçilmiş CLEANED/RENDERED korunur.
 */
internal fun autoRenderLayerMode(
    hasTranslatedContent: Boolean,
    current: RenderLayerMode,
): RenderLayerMode =
    if (hasTranslatedContent && current == RenderLayerMode.ORIGINAL) {
        RenderLayerMode.RENDERED
    } else {
        current
    }

/**
 * Birleşik (stitched) parçaları ait oldukları sayfalardaki baloncuklarla
 * çözer: önce o anki sayfa listesine, yoksa ID ile veritabanına bakar.
 * Her parça parça kutusuyla (kenara uzatılmış) döner; biri bulunamazsa null.
 */
internal suspend fun resolveReaderStitchParts(
    parts: List<StitchPart>,
    currentPageBubbles: List<DetectedBubble>,
    bubbleById: suspend (String) -> DetectedBubble?,
): List<DetectedBubble>? {
    val resolved = mutableListOf<DetectedBubble>()
    parts.forEachIndexed { index, part ->
        val bubble = currentPageBubbles.firstOrNull { it.id == part.bubbleId }
            ?: bubbleById(part.bubbleId)
            ?: return null
        // Uzatılmış parça kutusu sayfa kenarına değiyor; bayraklar da taşınsın.
        resolved += bubble.withBox(part.box).copy(
            touchesTop = bubble.touchesTop || part.box.top == 0 || index == parts.lastIndex,
            touchesBottom = bubble.touchesBottom || index == 0,
        )
    }
    return resolved
}
