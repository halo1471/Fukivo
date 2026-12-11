package com.example.panelceviri.ui.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.panelceviri.data.download.CachedStreamPageSource
import com.example.panelceviri.data.download.ChapterDownloadManager
import com.example.panelceviri.data.download.DownloadPage
import com.example.panelceviri.data.download.ExtensionPageSource
import com.example.panelceviri.data.download.FetchResult
import com.example.panelceviri.data.download.hasCloudflareCause
import com.example.panelceviri.data.download.syntheticCachedPageList
import com.example.panelceviri.data.files.ChapterCacheKey
import com.example.panelceviri.data.files.ImageDimensions
import com.example.panelceviri.data.files.StreamPageCache
import com.example.panelceviri.data.analysis.ChapterAnalysisRepository
import com.example.panelceviri.data.render.RenderPatchGenerator
import com.example.panelceviri.domain.render.RenderLayerMode
import com.example.panelceviri.ml.typeset.TypesetLayoutEngine
import com.example.panelceviri.data.translation.TranslationGlossaryStore
import com.example.panelceviri.data.translation.TranslationProfileStore
import com.example.panelceviri.data.translation.TranslationSettingsStore
import com.example.panelceviri.domain.download.ChapterDownloadRequest
import com.example.panelceviri.domain.download.DownloadQueueKind
import com.example.panelceviri.domain.history.DebouncedHistoryRecorder
import com.example.panelceviri.domain.model.Chapter
import com.example.panelceviri.domain.model.Folder
import com.example.panelceviri.domain.model.ReadingHistory
import com.example.panelceviri.domain.reader.ChapterNavigator
import com.example.panelceviri.domain.reader.ReaderSeriesKey
import com.example.panelceviri.domain.reader.ReaderSettings
import com.example.panelceviri.domain.reader.ReaderSettingsOverride
import com.example.panelceviri.domain.reader.ReaderSettingsStore
import com.example.panelceviri.domain.reader.ReaderThemeMode
import com.example.panelceviri.domain.reader.readerSeriesKeyForLocalChapter
import com.example.panelceviri.domain.reader.readerSeriesKeyForSource
import com.example.panelceviri.domain.reader.resolveReaderSettings
import com.example.panelceviri.domain.reader.ReadingProgressStore
import com.example.panelceviri.domain.reader.StreamProgress
import com.example.panelceviri.domain.reader.StreamProgressStore
import com.example.panelceviri.domain.translation.EngineProfileSummary
import com.example.panelceviri.domain.translation.TranslationSettings
import com.example.panelceviri.domain.repository.LibraryRepository
import com.example.panelceviri.domain.repository.ReaderRepository
import com.example.panelceviri.domain.repository.ReadingHistoryKey
import com.example.panelceviri.domain.repository.ReadingHistoryRepository
import com.example.panelceviri.ui.mangadetail.DownloadedChapterIndex
import com.example.panelceviri.ui.mangadetail.DownloadedKey
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import java.util.UUID
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

@HiltViewModel
class ReaderViewModel @Inject constructor(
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
) : ViewModel() {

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
    private var generation: Long = 0L
    private var renderGeneration: Long = 0L

    private val inFlight = mutableSetOf<Int>()
    private val prefetchSemaphore = Semaphore(MAX_CONCURRENT_DOWNLOADS)
    private var streamPageList = listOf<DownloadPage>()
    private var streamRequest: StreamChapterRequest? = null
    private var cacheKey: ChapterCacheKey? = null
    private var localChapter: Chapter? = null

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
        _state.update { it.copy(cleanRead = clean) }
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
                it.copy(analysisError = "Sayfa henüz hazır değil; analiz edilemez.")
            }
            return
        }
        val repository = analysisRepository
        if (repository == null) {
            _state.update { it.copy(analysisError = "Sayfa analiz edilemedi (analiz hazır değil).") }
            return
        }
        val chapterId = current.chapterId.takeIf { it > 0 }
        _state.update {
            it.copy(
                cleanRead = false,
                analysisInProgress = true,
                analysisError = null,
                analysisPagePath = page.path,
                analysisPageIndex = page.index,
            )
        }
        viewModelScope.launch {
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
                        analysisDurationMs = result.durationMs,
                        analysisPagePath = result.pagePath,
                        analysisPageIndex = result.pageIndex,
                    )
                }
                if (_state.value.renderLayerMode != RenderLayerMode.ORIGINAL) {
                    ensureRenderItemsForCurrentPage()
                }
            } catch (cancellation: kotlinx.coroutines.CancellationException) {
                throw cancellation
            } catch (throwable: Throwable) {
                _state.update {
                    it.copy(
                        analysisInProgress = false,
                        analysisError = throwable.message ?: "Sayfa analiz edilemedi.",
                    )
                }
            }
        }
    }

    /** Katman açıkken daha önce analiz edilmiş sayfanın kutularını yükler. */
    fun loadAnalysisBubblesForPage(position: Int) {
        val repository = analysisRepository ?: return
        val current = _state.value
        val page = current.pages.getOrNull(position) ?: return
        if (page.path.isBlank() || current.analysisPagePath == page.path) return
        viewModelScope.launch {
            val bubbles = runCatching { repository.getBubblesByPage(page.path) }
                .getOrDefault(emptyList())
            _state.update { state ->
                if (state.analysisPagePath == page.path && !state.cleanRead) {
                    state
                } else if (bubbles.isEmpty()) {
                    state.copy(analysisBubbles = emptyList(), analysisPagePath = page.path)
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
        _state.update { it.copy(renderLayerMode = mode) }
        if (mode != RenderLayerMode.ORIGINAL) ensureRenderItemsForCurrentPage()
    }

    /** Basılı tutunca anlık orijinal gösterimi (bırakınca katman geri gelir). */
    fun setShowOriginalWhilePressed(shown: Boolean) {
        _state.update { it.copy(showOriginalWhilePressed = shown) }
    }

    /** Aktif sayfa için render öğelerini üretir/yükler (ağ çağrısı yok). */
    fun ensureRenderItemsForCurrentPage() {
        val generator = renderPatchGenerator ?: return
        val current = _state.value
        val page = current.pages.getOrNull(current.currentIndex) ?: return
        if (page.path.isBlank()) return
        renderItemsJob?.cancel()
        renderItemsJob = viewModelScope.launch {
            val bubbles = if (current.analysisPagePath == page.path && current.analysisBubbles.isNotEmpty()) {
                current.analysisBubbles
            } else {
                runCatching { analysisRepository?.getBubblesByPage(page.path) }
                    .getOrNull().orEmpty()
            }
            val settings = _state.value.translationSettings
            val generated = bubbles
                .filter { !it.isIgnored }
                .mapNotNull { bubble ->
                    runCatching { generator.generate(bubble, settings) }.getOrNull()
                }
            val adjustedInners = TypesetLayoutEngine.deoverlapInnerRects(
                generated.map { it.patch.innerBox },
            )
            val items = generated.mapIndexed { index, gen ->
                val inner = adjustedInners.getOrElse(index) { gen.patch.innerBox }
                TranslationRenderItem(
                    patchKey = gen.patch.patchKey,
                    patchBitmap = gen.patchBitmap,
                    cropRect = gen.cropRect,
                    innerRect = inner,
                    clipRect = gen.typeset?.clipRect ?: inner,
                    lines = gen.typeset?.lines ?: emptyList(),
                    fontSizeSp = gen.typeset?.fontSizeSp ?: gen.patch.fontSizeSp,
                    lineSpacing = gen.typeset?.lineSpacing ?: 1f,
                    isOverflow = gen.typeset?.isOverflow ?: false,
                )
            }
            val previous = _state.value.renderItems
            _state.update { state ->
                state.copy(renderItems = items, renderItemsPagePath = page.path)
            }
            val kept = items.map { it.patchBitmap }.toSet()
            previous.forEach { old ->
                if (old.patchBitmap !in kept && !old.patchBitmap.isRecycled) {
                    runCatching { old.patchBitmap.recycle() }
                }
            }
        }
    }

    /** Tek diyalogdan yapılan baloncuk düzenlemesini kaydeder. */
    fun saveBubbleEdit(bubble: com.example.panelceviri.domain.analysis.DetectedBubble) {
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
            current.copy(translationGlossary = current.translationGlossary + (cleanSource to cleanTarget))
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
                _state.update { it.copy(isLoading = false, error = "Bölüm bulunamadı") }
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

            _state.update {
                it.copy(
                    chapterId = chapterId,
                    chapterTitle = chapter.title,
                    pages = pages.map { page ->
                        ReaderPage(
                            id = page.id,
                            index = page.index,
                            path = page.originalPath,
                            width = page.width,
                            height = page.height,
                        )
                    },
                    currentIndex = restored,
                    restoredPosition = restored,
                    isLoading = false,
                    error = null,
                    hasNext = next != null,
                    hasPrevious = previous != null,
                    nextChapterId = next?.id,
                    previousChapterId = previous?.id,
                    fullscreen = it.settings.fullscreen,
                    toolbarVisible = !it.settings.fullscreen,
                )
            }
        }
    }

    fun loadStream(request: StreamChapterRequest) {
        cancelPrefetch()
        cancelRetry()
        val token = ++generation
        val loadRenderGeneration = ++renderGeneration
        loadJob?.cancel()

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
                chapterTitle = request.chapterName.ifBlank { request.mangaTitle }.ifBlank { "Bölüm" },
                pages = emptyList(),
                currentIndex = 0,
                restoredPosition = 0,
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
                        error = error.message ?: "Sayfa listesi alınamadı",
                        cloudflare = hasCloudflareCause(error),
                    )
                }
                return@launch
            }

            if (rawPages.isEmpty()) {
                if (token != generation || loadRenderGeneration != renderGeneration) return@launch
                _state.update { it.copy(isLoading = false, error = "Bölümde indirilecek sayfa bulunamadı") }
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
        val changed = _state.value.currentIndex != clamped
        if (changed) _state.update { it.copy(currentIndex = clamped) }

        when (_state.value.sourceKind) {
            ReaderSourceKind.LOCAL -> persistLocal(clamped)
            ReaderSourceKind.STREAM -> {
                persistStream(clamped)
                scheduleStreamPageLoads(clamped)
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
            ?: _state.value.chapterTitle.ifBlank { "Bölüm" }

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
        val request = streamRequest ?: error("Bu bölümü indir yalnızca stream bölümlerde kullanilir")
        if (_state.value.sourceKind != ReaderSourceKind.STREAM) error("Yerel bölüm zaten indirilmiş")

        val pageCount = _state.value.pageCount
        if (pageCount <= 0) error("Bölümde indirilecek sayfa bulunamadı")
        val key = cacheKey ?: error("Stream cache key olusmadi")
        val extensionDelegate = ExtensionPageSource(request.source, request.originalChapter)
        val fullCached = streamPageCache.hasCompleteCache(key, pageCount)
        val pageList = when {
            fullCached -> syntheticCachedPageList(pageCount)
            streamPageList.isNotEmpty() -> streamPageList
            else -> extensionDelegate.getPageList()
        }
        if (pageList.isEmpty()) error("Bölümde indirilecek sayfa bulunamadı")

        // Daha once indirilmis ayni kaynak + chapter kaydi varsa sessizce kopyalama.
        val alreadyDownloaded = repositoryHasDownloadedChapter(request)
        if (alreadyDownloaded) error("Bu bölüm zaten indirilmiş.")

        val cachedPageSource = CachedStreamPageSource(
            delegate = extensionDelegate,
            cache = streamPageCache,
            cacheKey = key,
            cachedPageList = pageList,
        )
        val chapterName = request.chapterName.ifBlank { "Bölüm" }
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
        if (queueId < 0L) error("Hedef klasör bulunamadı")
        return true
    }

    /** Foreground service kapisi ekran tarafindan kontrol edilir; burada sessiz drop yok. */
    fun foregroundGateMessage(): String = "Foreground service kapısı nedeniyle indirme başlatılamadı."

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
                ?: return markFailed(renderPosition, "Sayfa kaynağı bulunamadı", false)
            val result = cachedPageSource.fetch(sourcePage)
            if (token != generation) return false

            when (result) {
                is FetchResult.Success -> {
                    val renderFile = streamPageCache.findCachedPage(key, sourceIndex)
                    if (renderFile == null) return markFailed(renderPosition, "Önbellek sayfası bulunamadı", false)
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
            markFailed(renderPosition, error.message ?: "Bilinmeyen hata", hasCloudflareCause(error))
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
                message = message.ifBlank { "Yüklenemedi" },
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
