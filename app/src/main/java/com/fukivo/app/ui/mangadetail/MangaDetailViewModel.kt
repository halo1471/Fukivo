package com.fukivo.app.ui.mangadetail

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil.ImageLoader
import com.fukivo.app.R
import com.fukivo.app.data.download.ChapterDownloadManager
import com.fukivo.app.data.download.ChapterDownloadService
import com.fukivo.app.data.download.DownloadQueueEvent
import com.fukivo.app.domain.download.DownloadQueueStatus
import com.fukivo.app.domain.download.DownloadState
import com.fukivo.app.domain.library.chapterUrlsAboveSelection
import com.fukivo.app.domain.model.Folder
import com.fukivo.app.domain.model.LibraryCategory
import com.fukivo.app.domain.model.SourceChapterDraft
import com.fukivo.app.domain.model.TrackedManga
import com.fukivo.app.domain.model.TrackedMangaDraft
import com.fukivo.app.domain.reader.StreamProgressStore
import com.fukivo.app.domain.repository.LibraryRepository
import com.fukivo.app.domain.repository.TrackedLibraryRepository
import com.fukivo.app.extension.ExtensionManager
import com.fukivo.app.extension.HostEnvironment
import com.fukivo.app.extension.HostExtension
import com.fukivo.app.ui.locale.AppLocaleManager
import com.fukivo.app.ui.reader.StreamChapterRequest
import com.fukivo.app.ui.sourcebrowse.SourceImageLoaderProvider
import com.fukivo.app.ui.sourcebrowse.toSourceBrowseError
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Headers

/**
 * Seri detay ekrani: `getMangaUpdate` ile bilgi + bolum listesi, Room'dan
 * reaktif "indirildi" rozetleri ve secili bolumlerin mevcut indirme hattina
 * eklenmesi.
 */
@HiltViewModel
class MangaDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val manager: ExtensionManager,
    private val repository: LibraryRepository,
    private val trackedLibraryRepository: TrackedLibraryRepository,
    private val downloadManager: ChapterDownloadManager,
    private val streamProgressStore: StreamProgressStore,
    private val imageLoaderProvider: SourceImageLoaderProvider,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    private fun str(id: Int, vararg args: Any): String =
        AppLocaleManager.localizedContext(context).getString(id, *args)

    private val sourceId: Long = savedStateHandle.get<Long>("sourceId") ?: 0L
    private val mangaUrlArg: String = savedStateHandle.get<String>("mangaUrl").orEmpty()
    private val initialTitle: String = savedStateHandle.get<String>("title").orEmpty()
    private val initialThumbnailUrl: String? =
        savedStateHandle.get<String>("thumbnailUrl")?.takeIf { it.isNotBlank() }

    private val _state = MutableStateFlow(
        MangaDetailState(
            initialTitle = initialTitle,
            initialThumbnailUrl = initialThumbnailUrl,
            info = MangaInfoUi(title = initialTitle, thumbnailUrl = initialThumbnailUrl),
        ),
    )
    val state: StateFlow<MangaDetailState> = _state.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val _imageLoader = MutableStateFlow<ImageLoader?>(null)
    val imageLoader: StateFlow<ImageLoader?> = _imageLoader.asStateFlow()

    private val _coverHeaders = MutableStateFlow(Headers.Builder().build())
    val coverHeaders: StateFlow<Headers> = _coverHeaders.asStateFlow()

    val folders: StateFlow<List<Folder>> = repository.observeAllFolders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val libraryCategories: StateFlow<List<LibraryCategory>> =
        trackedLibraryRepository.observeCategories()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private var source: Source? = null
    private var httpSource: HttpSource? = null

    /** `ChapterEntity.sourceId` ile ayni format: uzanti paket adi. */
    private var sourceKey: String = ""
    private var loadedManga: SManga? = null
    private var loadedMangaUrl: String = ""
    private var loadedChapters: List<LoadedChapter> = emptyList()
    private var sourceRuntimeId: Long = 0L

    private var loadJob: Job? = null
    private var downloadedJob: Job? = null
    private var streamProgressJob: Job? = null
    private var trackedJob: Job? = null

    private val trackedRequestIds = mutableSetOf<String>()
    private val requestChapterUrls = mutableMapOf<String, String>()
    private val queuedUrls = mutableSetOf<String>()

    init {
        load()
        viewModelScope.launch {
            downloadManager.state.collect { download -> onDownloadState(download) }
        }
        viewModelScope.launch {
            downloadManager.downloadCoordinator.events.collect { event -> onQueueEvent(event) }
        }
        viewModelScope.launch {
            downloadManager.downloadCoordinator.items.collect { items ->
                if (sourceKey.isBlank() || loadedMangaUrl.isBlank()) return@collect
                val activeUrls = items.filter { item ->
                    item.sourceId == sourceKey &&
                        item.mangaUrl == loadedMangaUrl &&
                        !item.chapterUrl.isNullOrBlank() &&
                        item.status in ACTIVE_QUEUE_STATUSES
                }.mapNotNull { it.chapterUrl }.toSet()
                queuedUrls.clear()
                queuedUrls.addAll(activeUrls)
            }
        }
        viewModelScope.launch {
            manager.extensions.collect { extensions ->
                _state.update { current ->
                    current.copy(installedPackageNames = extensions.mapTo(linkedSetOf()) { it.pkgName })
                }
            }
        }
        viewModelScope.launch {
            manager.loading.collect { loading ->
                _state.update { it.copy(sourceScanReady = !loading) }
            }
        }
    }

    // ---------------------------------------------------------------------
    // Yukleme
    // ---------------------------------------------------------------------

    fun load() {
        loadJob?.cancel()
        downloadedJob?.cancel()
        _state.update { MangaDetailReducer.loadStarted(it) }

        loadJob = viewModelScope.launch {
            try {
                val resolved = resolveSource()
                if (resolved == null) {
                    val cached = trackedLibraryRepository.findCached(sourceId, mangaUrlArg)
                    _state.update { current ->
                        val fallbackTitle = cached?.title.orEmpty().ifBlank { current.initialTitle }
                        val fallbackCover = cached?.coverUrl ?: current.initialThumbnailUrl
                        MangaDetailReducer.notFound(
                            current.copy(
                                initialTitle = fallbackTitle,
                                initialThumbnailUrl = fallbackCover,
                                info = current.info.copy(
                                    title = fallbackTitle,
                                    thumbnailUrl = fallbackCover,
                                ),
                            ),
                        )
                    }
                    return@launch
                }

                val (found, pkgName) = resolved
                source = found
                httpSource = found as? HttpSource
                sourceKey = pkgName
                sourceRuntimeId = sourceId
                prepareImageAssets(found)

                val loaded = withContext(Dispatchers.IO) {
                    MangaDetailLoader.load(
                        source = found,
                        mangaUrl = mangaUrlArg,
                        initialTitle = initialTitle,
                        initialThumbnailUrl = initialThumbnailUrl,
                    )
                }

                loadedManga = loaded.manga
                loadedMangaUrl = loaded.mangaUrl
                loadedChapters = loaded.chapters
                _state.update { current ->
                    MangaDetailReducer.chaptersLoaded(
                        state = current,
                        info = loaded.info,
                        chapters = loaded.chapters.map { it.ui },
                        downloadedIndex = DownloadedChapterIndex(emptyList()),
                        sourceId = pkgName,
                        canDownload = found is HttpSource,
                    )
                }
                observeDownloaded(loaded.mangaUrl)
                observeTracked(loaded.mangaUrl)
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (throwable: Throwable) {
                _state.update { MangaDetailReducer.loadFailed(it, throwable.toSourceBrowseError()) }
            }
        }
    }

    fun retry() = load()

    fun manualVerificationUrl(): String? =
        httpSource?.baseUrl?.takeIf { it.isNotBlank() }

    private suspend fun resolveSource(): Pair<Source, String>? {
        manager.loading.first { !it }
        var found = findSource(manager.extensions.value)
        if (found == null) {
            manager.loadNow()
            found = findSource(manager.extensions.value)
        }
        return found
    }

    private fun findSource(extensions: List<HostExtension>): Pair<Source, String>? =
        extensions.asSequence()
            .mapNotNull { extension ->
                extension.sources.firstOrNull { it.id == sourceId }
                    ?.let { source -> source to extension.pkgName }
            }
            .firstOrNull()

    private suspend fun prepareImageAssets(found: Source) = withContext(Dispatchers.IO) {
        _coverHeaders.value = (found as? HttpSource)?.headers ?: Headers.Builder().build()
        _imageLoader.value = imageLoaderProvider.imageLoader(found)
    }

    private fun observeDownloaded(mangaUrl: String) {
        downloadedJob?.cancel()
        downloadedJob = viewModelScope.launch {
            repository.observeDownloadedChapters(mangaUrl).collectLatest { chapters ->
                val index = DownloadedChapterIndex(chapters)
                _state.update {
                    MangaDetailReducer.downloadedChanged(it, index, sourceKey)
                }
            }
        }

        streamProgressJob?.cancel()
        streamProgressJob = viewModelScope.launch {
            streamProgressStore.observeAll().collectLatest { progress ->
                val byChapter = progress.associateBy { item ->
                    DownloadedKey(sourceId = item.sourceId, chapterUrl = item.chapterUrl)
                }
                _state.update { it.copy(streamProgress = byChapter) }
            }
        }
    }

    /**
     * Takip durumunu izler. Seri zaten takipteyse mevcut bolumler `discoveredAt = 0`
     * ile taban cizgisi olarak eklenir; boylece ilk acilista sahte "yeni bolum"
     * olusmaz. Arka plan guncellemesi gercek yeni bolumleri `discoveredAt = simdi`
     * ile ekler.
     */
    private fun observeTracked(mangaUrl: String) {
        trackedJob?.cancel()
        trackedJob = viewModelScope.launch {
            trackedLibraryRepository.observeByKey(sourceKey, mangaUrl).collectLatest { manga ->
                if (manga != null && loadedChapters.isNotEmpty()) {
                    runCatching {
                        trackedLibraryRepository.syncChapters(
                            mangaId = manga.id,
                            chapters = loadedChapters.map { it.toDraft() },
                            discoveredAt = 0L,
                        )
                    }
                }
                _state.update { current ->
                    current.copy(
                        libraryMangaId = manga?.id,
                        isTracked = manga != null,
                    )
                }
            }
        }
    }

    // ---------------------------------------------------------------------
    // Takip / okundu
    // ---------------------------------------------------------------------

    fun addToLibrary(categoryIds: Set<Long>) {
        val manga = loadedManga ?: return
        if (sourceKey.isBlank() || loadedMangaUrl.isBlank()) return
        viewModelScope.launch {
            val draft = TrackedMangaDraft(
                sourceId = sourceKey,
                sourceRuntimeId = sourceRuntimeId,
                mangaUrl = loadedMangaUrl,
                relativeUrl = runCatching { manga.url }.getOrDefault(mangaUrlArg),
                title = _state.value.title.ifBlank { initialTitle }
                    .ifBlank { str(R.string.mangadetail_series_fallback) },
                coverUrl = _state.value.info.thumbnailUrl,
                author = _state.value.info.author,
                description = _state.value.info.description,
                status = runCatching { manga.status }.getOrDefault(0),
                genres = _state.value.info.genres,
            )
            runCatching {
                val mangaId = trackedLibraryRepository.addManga(draft, categoryIds)
                if (loadedChapters.isNotEmpty()) {
                    trackedLibraryRepository.syncChapters(
                        mangaId = mangaId,
                        chapters = loadedChapters.map { it.toDraft() },
                        discoveredAt = 0L,
                    )
                }
                _state.update { it.copy(libraryMangaId = mangaId, isTracked = true) }
            }.onFailure {
                _messages.tryEmit(str(R.string.mangadetail_add_failed))
            }
        }
    }

    fun removeFromLibrary() {
        val mangaId = _state.value.libraryMangaId ?: return
        viewModelScope.launch {
            runCatching {
                trackedLibraryRepository.removeManga(mangaId)
                _state.update { it.copy(libraryMangaId = null, isTracked = false) }
            }.onFailure { _messages.tryEmit(str(R.string.mangadetail_remove_failed)) }
        }
    }

    fun markSelectedRead(read: Boolean) {
        val mangaId = _state.value.libraryMangaId ?: return
        val urls = _state.value.selectedUrls
        if (urls.isEmpty()) return
        viewModelScope.launch {
            runCatching {
                trackedLibraryRepository.setReadByUrls(mangaId, urls, read)
                _messages.tryEmit(
                    if (read) {
                        str(R.string.mangadetail_selected_read)
                    } else {
                        str(R.string.mangadetail_selected_unread)
                    },
                )
            }
        }
    }

    /** Gorunen listede en ustteki secili bolum dahil ondan oncekileri okundu sayar. */
    fun markAboveSelectionRead() {
        val mangaId = _state.value.libraryMangaId ?: return
        val current = _state.value
        if (current.selectedUrls.isEmpty()) return
        val visibleUrls = visibleChapters(current).map { it.absoluteUrl }
        val targets = chapterUrlsAboveSelection(visibleUrls, current.selectedUrls)
        if (targets.isEmpty()) return
        viewModelScope.launch {
            runCatching {
                trackedLibraryRepository.setReadByUrls(mangaId, targets, true)
                _messages.tryEmit(str(R.string.mangadetail_count_read, targets.size))
            }
        }
    }

    fun markAllRead(read: Boolean) {
        val mangaId = _state.value.libraryMangaId ?: return
        viewModelScope.launch {
            runCatching {
                trackedLibraryRepository.setReadForManga(mangaId, read)
                _messages.tryEmit(
                    if (read) {
                        str(R.string.mangadetail_all_read)
                    } else {
                        str(R.string.mangadetail_all_unread)
                    },
                )
            }
        }
    }

    fun markChapterRead(absoluteUrl: String) {
        val mangaId = _state.value.libraryMangaId ?: return
        if (absoluteUrl.isBlank()) return
        viewModelScope.launch {
            runCatching {
                trackedLibraryRepository.setReadByUrls(mangaId, setOf(absoluteUrl), true)
            }
        }
    }

    private fun LoadedChapter.toDraft(): SourceChapterDraft = SourceChapterDraft(
        chapterUrl = ui.absoluteUrl,
        relativeUrl = ui.relativeUrl,
        name = ui.name,
        chapterNumber = ui.chapterNumber,
        dateUpload = ui.dateUpload,
        scanlator = ui.scanlator,
        chapterMemo = runCatching { chapter.memo.toString() }.getOrNull(),
    )

    // ---------------------------------------------------------------------
    // Secim / siralama
    // ---------------------------------------------------------------------

    fun toggleSort() = _state.update { MangaDetailReducer.toggleSort(it) }

    fun toggleScanlator(key: String) =
        _state.update { MangaDetailReducer.toggleScanlator(it, key) }

    fun clearScanlatorFilter() = _state.update { MangaDetailReducer.clearScanlatorFilter(it) }

    fun toggleSelection(absoluteUrl: String) =
        _state.update { MangaDetailReducer.toggleSelection(it, absoluteUrl) }

    fun selectAll() = _state.update { MangaDetailReducer.selectAll(it) }

    fun selectUndownloaded() = _state.update { MangaDetailReducer.selectUndownloaded(it) }

    fun clearSelection() = _state.update { MangaDetailReducer.clearSelection(it) }

    /** Indirilmemis bolum icin original SChapter + memo korunarak stream ac. */
    fun openStream(absoluteUrl: String): StreamChapterRequest? {
        if (manager.loading.value || sourceKey.isBlank()) return null
        val sourceStillInstalled = manager.extensions.value.any { extension ->
            extension.pkgName == sourceKey && extension.sources.any { it.id == sourceRuntimeId }
        }
        if (!sourceStillInstalled) return null

        val http = httpSource ?: return null
        val manga = loadedManga ?: return null
        val loadedChapter = loadedChapters.firstOrNull { it.ui.absoluteUrl == absoluteUrl } ?: return null
        val originalChapter = loadedChapter.chapter
        val chapterName = runCatching { originalChapter.name }.getOrDefault("").ifBlank { loadedChapter.ui.name }
        val mangaTitle = runCatching { manga.title }.getOrDefault("").ifBlank { initialTitle }
            .ifBlank { str(R.string.common_chapter) }
        val mangaUrl = loadedMangaUrl.ifBlank { runCatching { http.getMangaUrl(manga) }.getOrDefault("") }
        val chapterUrl = loadedChapter.ui.absoluteUrl.ifBlank {
            runCatching { http.getChapterUrl(originalChapter) }.getOrDefault("")
        }
        if (sourceKey.isBlank() || chapterUrl.isBlank()) return null
        markChapterRead(chapterUrl)

        return StreamChapterRequest(
            sourceId = sourceKey,
            sourceRuntimeId = sourceRuntimeId,
            source = http,
            manga = manga,
            originalChapter = originalChapter,
            chapterUrl = chapterUrl,
            mangaUrl = mangaUrl,
            mangaTitle = mangaTitle,
            chapterName = chapterName.ifBlank { loadedChapter.ui.name }
                .ifBlank { str(R.string.common_chapter) },
        )
    }

    // ---------------------------------------------------------------------
    // Indirme
    // ---------------------------------------------------------------------

    fun createFolder(name: String, onCreated: (Long?) -> Unit) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) {
            onCreated(null)
            return
        }
        viewModelScope.launch {
            val folder = runCatching { repository.createFolder(null, trimmed) }.getOrNull()
            onCreated(folder?.id)
        }
    }

    fun download(folderId: Long?) {
        val current = _state.value
        if (current.status != MangaDetailStatus.READY) return

        if (folderId == null) {
            _messages.tryEmit(str(R.string.mangadetail_select_folder_first))
            return
        }
        if (current.selectedUrls.isEmpty()) {
            _messages.tryEmit(str(R.string.mangadetail_select_chapter_first))
            return
        }

        val http = httpSource
        val manga = loadedManga
        if (http == null || manga == null || !current.canDownload) {
            _messages.tryEmit(str(R.string.mangadetail_source_no_download))
            return
        }

        val downloadedUrls = current.chapters
            .filter { it.downloadedChapterId != null }
            .mapTo(mutableSetOf()) { it.absoluteUrl }

        val pending = MangaDownloadPlanner.pending(
            chapters = loadedChapters,
            selectedUrls = current.selectedUrls,
            downloadedUrls = downloadedUrls,
            queuedUrls = queuedUrls,
        )
        if (pending.isEmpty()) {
            // Bos plan: servisi baslatma ve kuyrugu sifirlama.
            _messages.tryEmit(str(R.string.mangadetail_already_downloaded_or_queued))
            return
        }

        val plan = MangaDownloadPlanner.plan(
            source = http,
            manga = manga,
            chapters = pending,
            folderId = folderId,
            sourceId = sourceKey,
            userAgent = HostEnvironment.webViewUserAgent,
        )
        if (plan.isEmpty()) {
            _messages.tryEmit(str(R.string.mangadetail_already_downloaded_or_queued))
            return
        }

        downloadManager.reset()
        ChapterDownloadService.start(context)
        viewModelScope.launch {
            var enqueuedCount = 0
            plan.forEach { planned ->
                val queueId = runCatching {
                    downloadManager.enqueueAwaiting(planned.request, planned.pageSource)
                }.getOrDefault(-1L)
                if (queueId > 0L) {
                    enqueuedCount += 1
                    val trackedId = queueId.toString()
                    trackedRequestIds += trackedId
                    val chapterUrl = planned.request.chapterUrl.orEmpty()
                    requestChapterUrls[trackedId] = chapterUrl
                    if (chapterUrl.isNotBlank()) queuedUrls += chapterUrl
                }
            }
            _state.update { MangaDetailReducer.selectionCleared(it) }
            _messages.tryEmit(
                if (enqueuedCount > 0) {
                    str(R.string.mangadetail_enqueued_count, enqueuedCount)
                } else {
                    str(R.string.mangadetail_already_downloaded_or_queued)
                },
            )
        }
    }

    fun cancelDownload() {
        downloadManager.cancel()
    }

    fun retryFailed() {
        ChapterDownloadService.start(context)
        downloadManager.retryFailed()
    }

    fun saveWithoutFailures() {
        ChapterDownloadService.start(context)
        downloadManager.saveWithoutFailures()
    }

    fun dismissDownload() {
        trackedRequestIds.clear()
        requestChapterUrls.clear()
        queuedUrls.clear()
        downloadManager.reset()
        _state.update { MangaDetailReducer.withDownload(it, null) }
    }

    private fun onDownloadState(download: DownloadState) {
        val visible = download.takeIf {
            it.requestId != null && it.requestId in trackedRequestIds
        }
        _state.update { MangaDetailReducer.withDownload(it, visible) }
    }

    private fun onQueueEvent(event: DownloadQueueEvent) {
        val trackedId = event.itemId.toString()
        if (trackedId !in trackedRequestIds) return
        trackedRequestIds.remove(trackedId)
        requestChapterUrls.remove(trackedId)?.let { queuedUrls.remove(it) }
        when (event) {
            is DownloadQueueEvent.Completed ->
                _messages.tryEmit(str(R.string.mangadetail_saved_chapter, event.chapterName))

            is DownloadQueueEvent.Failed ->
                _messages.tryEmit(event.message ?: str(R.string.mangadetail_download_failed))

            is DownloadQueueEvent.Cancelled ->
                _messages.tryEmit(str(R.string.mangadetail_download_cancelled))
        }
    }

    private fun clearTrackedDownloads() {
        trackedRequestIds.clear()
        requestChapterUrls.clear()
        queuedUrls.clear()
    }

    private companion object {
        val ACTIVE_QUEUE_STATUSES = setOf(
            DownloadQueueStatus.PENDING,
            DownloadQueueStatus.DOWNLOADING,
            DownloadQueueStatus.PAUSED,
            DownloadQueueStatus.PARTIAL,
        )
    }
}
