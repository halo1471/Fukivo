package com.example.panelceviri.data.download

import android.content.Context
import android.util.Log
import androidx.room.withTransaction
import com.example.panelceviri.data.files.ChapterCacheKey
import com.example.panelceviri.data.files.ChapterSaver
import com.example.panelceviri.data.files.ChapterStaging
import com.example.panelceviri.data.files.Hashing
import com.example.panelceviri.data.files.ImageDimensions
import com.example.panelceviri.data.files.StagedPage
import com.example.panelceviri.data.files.StreamPageCache
import com.example.panelceviri.data.local.DownloadQueueDao
import com.example.panelceviri.data.local.PanelCeviriDatabase
import com.example.panelceviri.data.local.entity.DownloadQueueEntity
import com.example.panelceviri.data.settings.DownloadSettingsStore
import com.example.panelceviri.domain.download.ChapterDownloadRequest
import com.example.panelceviri.domain.download.DownloadPhase
import com.example.panelceviri.domain.download.DownloadQueueItem
import com.example.panelceviri.domain.download.DownloadQueueKind
import com.example.panelceviri.domain.download.DownloadQueueStatus
import com.example.panelceviri.domain.download.DownloadState
import com.example.panelceviri.domain.download.PageFailure
import com.example.panelceviri.domain.download.downloadBytesPerSecond
import com.example.panelceviri.domain.download.moveDownloadQueueItem
import com.example.panelceviri.domain.repository.LibraryRepository
import com.example.panelceviri.extension.ExtensionManager
import dagger.hilt.android.qualifiers.ApplicationContext
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.online.HttpSource
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** Uzanti kaynağını kalıcı kuyruk öğesinden çözer (testte sahte ile değiştirilebilir). */
fun interface DownloadSourceResolver {
    fun resolve(sourceId: String, sourceRuntimeId: Long?): HttpSource?
}

class ExtensionManagerDownloadSourceResolver @Inject constructor(
    private val manager: ExtensionManager,
) : DownloadSourceResolver {

    override fun resolve(sourceId: String, sourceRuntimeId: Long?): HttpSource? =
        manager.extensions.value
            .firstOrNull { it.pkgName == sourceId }
            ?.sources
            ?.firstOrNull { sourceRuntimeId == null || it.id == sourceRuntimeId } as? HttpSource
}

sealed interface DownloadQueueEvent {
    val itemId: Long
    val chapterName: String

    data class Completed(
        override val itemId: Long,
        override val chapterName: String,
        val savedChapterId: Long,
    ) : DownloadQueueEvent

    data class Failed(
        override val itemId: Long,
        override val chapterName: String,
        val message: String?,
    ) : DownloadQueueEvent

    data class Cancelled(
        override val itemId: Long,
        override val chapterName: String,
    ) : DownloadQueueEvent
}

/**
 * Room tabanlı kalıcı indirme koordinatörü.
 *
 * Mevcut yürütme hattını (staging, SHA-256, saver, önbellek kopyalama) korur;
 * kuyruk durumu, sıralama, duraklatma ve kurtarma kalıcıdır. Ön planda başlayan
 * işler FGS ile arka planda sürer; yeni FGS yalnızca ön plandayken başlatılır.
 */
@Singleton
class DownloadCoordinator @Inject constructor(
    private val database: PanelCeviriDatabase,
    private val queueDao: DownloadQueueDao,
    private val libraryRepository: LibraryRepository,
    private val fetcher: ImageFetcher,
    private val staging: ChapterStaging,
    private val saver: ChapterSaver,
    private val sourceResolver: DownloadSourceResolver,
    private val streamPageCache: StreamPageCache,
    private val downloadSettingsStore: DownloadSettingsStore,
    private val wifiAvailability: WifiAvailability,
    @ApplicationContext private val context: Context,
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val now: () -> Long = { System.currentTimeMillis() }

    private val speedById = MutableStateFlow<Map<Long, Long>>(emptyMap())

    private val _events = MutableSharedFlow<DownloadQueueEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<DownloadQueueEvent> = _events.asSharedFlow()

    private val _legacyState = MutableStateFlow(DownloadState())
    /** Eski ekranlar için odak öğesinin aggregate durumu. */
    val legacyState: StateFlow<DownloadState> = _legacyState.asStateFlow()

    val items: StateFlow<List<DownloadQueueItem>> = combine(
        queueDao.observeAll(),
        speedById,
        downloadSettingsStore.wifiOnly,
        wifiAvailability.isOnWifi,
    ) { entities, speeds, wifiOnly, wifi ->
        val waiting = wifiOnly && !wifi
        entities.map { entity ->
            entity.toDomain(
                speedBytesPerSecond = speeds[entity.id] ?: 0L,
                waitingForWifi = waiting && entity.status.toQueueStatus() in WAITING_STATUSES,
            )
        }
    }.catch { error ->
        Log.w(TAG, "İndirme kuyruğu akışı hatası", error)
        emit(emptyList())
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    private val sessionsLock = Any()
    private val sessions = linkedMapOf<Long, DownloadSession>()
    private val retainedPageSources = mutableMapOf<Long, PageSource>()
    private val pendingModes = mutableMapOf<Long, ExecutionMode>()

    private val scheduleMutex = Mutex()
    private val enqueueMutex = Mutex()
    private val recoveryMutex = Mutex()

    @Volatile
    private var recovered = false

    @Volatile
    private var sessionActive = false

    @Volatile
    private var latestSnapshot: SchedulerSnapshot? = null

    @Volatile
    private var terminalLegacyState: DownloadState? = null

    @Volatile
    private var lastLegacyEnqueuedId: Long? = null

    private data class SchedulerSnapshot(
        val entities: List<DownloadQueueEntity>,
        val wifiOnly: Boolean,
        val maxConcurrent: Int,
        val foreground: Boolean,
        val wifi: Boolean,
    )

    private enum class ExecutionMode { FRESH, RETRY_FAILED }

    private enum class CancelReason { NONE, PAUSE, WIFI, CANCEL, FOLDER_GONE }

    private class DownloadSession(val queueId: Long) {
        val cancelRequested = AtomicBoolean(false)

        @Volatile
        var cancelReason: CancelReason = CancelReason.NONE

        @Volatile
        var job: Job? = null

        @Volatile
        var saving: Boolean = false
    }

    init {
        scope.launch {
            combine(
                queueDao.observeAll(),
                downloadSettingsStore.wifiOnly,
                downloadSettingsStore.maxConcurrentChapters,
                ForegroundTracker.isInForegroundFlow,
                wifiAvailability.isOnWifi,
            ) { entities, wifiOnly, maxConcurrent, foreground, wifi ->
                SchedulerSnapshot(
                    entities = entities,
                    wifiOnly = wifiOnly,
                    maxConcurrent = maxConcurrent.coerceIn(
                        DownloadSettingsStore.MIN_CONCURRENT_CHAPTERS,
                        DownloadSettingsStore.MAX_CONCURRENT_CHAPTERS,
                    ),
                    foreground = foreground,
                    wifi = wifi,
                )
            }.catch { error ->
                Log.w(TAG, "Zamanlayıcı akışı hatası", error)
            }.collect { snapshot ->
                latestSnapshot = snapshot
                onSnapshot(snapshot)
            }
        }
    }

    // ---------------------------------------------------------------------
    // Kuyruk oku / yaz
    // ---------------------------------------------------------------------

    /**
     * Bölümü kalıcı kuyruğa ekler. Aynı (sourceId, chapterUrl) aktif durumda
     * zaten kuyruktaysa mevcut öğe kimliği döner ve çift satır oluşmaz.
     * Hedef klasör yoksa -1 döner.
     */
    suspend fun enqueue(request: ChapterDownloadRequest, pageSource: PageSource? = null): Long =
        enqueueMutex.withLock {
            withContext(Dispatchers.IO) {
                val folderId = request.folderId ?: return@withContext -1L
                val folderNames = runCatching {
                    libraryRepository.getFolderPathNames(folderId)
                }.getOrNull()
                if (folderNames.isNullOrEmpty()) return@withContext -1L

                val kind = request.kind ?: inferKind(request, pageSource)
                val sourceId = request.sourceId?.takeIf { it.isNotBlank() }
                val chapterUrl = request.chapterUrl?.takeIf { it.isNotBlank() }
                if (kind != DownloadQueueKind.CAPTURE && sourceId != null && chapterUrl != null) {
                    val existing = queueDao.getActiveBySourceChapter(
                        sourceId = sourceId,
                        chapterUrl = chapterUrl,
                        statuses = ACTIVE_STATUS_NAMES,
                    )
                    if (existing != null) return@withContext existing.id
                }

                val timestamp = now()
                val order = queueDao.getMaxQueueOrder() + QUEUE_ORDER_STEP
                val entity = DownloadQueueEntity(
                    kind = kind.name,
                    status = DownloadQueueStatus.PENDING.name,
                    queueOrder = order,
                    folderId = folderId,
                    chapterName = request.chapterName,
                    pageUrl = request.pageUrl,
                    pageTitle = request.pageTitle,
                    userAgent = request.userAgent,
                    sourceId = sourceId,
                    sourceRuntimeId = request.sourceRuntimeId,
                    mangaUrl = request.mangaUrl,
                    chapterUrl = chapterUrl,
                    chapterRelativeUrl = request.chapterRelativeUrl,
                    chapterMemo = request.chapterMemo,
                    captureImagesJson = if (kind == DownloadQueueKind.CAPTURE) {
                        encodeCaptureImages(request.images)
                    } else {
                        null
                    },
                    downloadedPages = 0,
                    totalPages = if (kind == DownloadQueueKind.CAPTURE) request.images.size else 0,
                    createdAt = timestamp,
                    updatedAt = timestamp,
                )
                val id = queueDao.insert(entity)
                if (pageSource != null) {
                    synchronized(sessionsLock) { retainedPageSources[id] = pageSource }
                }
                terminalLegacyState = null
                scheduleNow()
                id
            }
        }

    fun enqueueLegacy(request: ChapterDownloadRequest, pageSource: PageSource? = null) {
        scope.launch {
            val id = runCatching { enqueue(request, pageSource) }.getOrDefault(-1L)
            if (id > 0L) lastLegacyEnqueuedId = id
        }
    }

    suspend fun pauseAll() {
        ensureRecovered()
        synchronized(sessionsLock) {
            sessions.values.forEach { session ->
                if (session.cancelReason == CancelReason.NONE) session.cancelReason = CancelReason.PAUSE
                session.cancelRequested.set(true)
            }
        }
        withContext(Dispatchers.IO) {
            queueDao.setStatusForStatuses(
                statuses = listOf(DownloadQueueStatus.PENDING.name),
                newStatus = DownloadQueueStatus.PAUSED.name,
                updatedAt = now(),
            )
        }
    }

    suspend fun resumeAll() {
        ensureRecovered()
        withContext(Dispatchers.IO) {
            queueDao.setStatusForStatuses(
                statuses = listOf(DownloadQueueStatus.PAUSED.name),
                newStatus = DownloadQueueStatus.PENDING.name,
                updatedAt = now(),
            )
        }
        scheduleNow()
    }

    suspend fun pauseItem(itemId: Long) {
        ensureRecovered()
        synchronized(sessionsLock) {
            sessions[itemId]?.let { session ->
                if (session.cancelReason == CancelReason.NONE) {
                    session.cancelReason = CancelReason.PAUSE
                }
                session.cancelRequested.set(true)
            }
        }
        withContext(Dispatchers.IO) {
            val entity = queueDao.getById(itemId) ?: return@withContext
            if (entity.status == DownloadQueueStatus.PENDING.name) {
                queueDao.setStatus(itemId, DownloadQueueStatus.PAUSED.name, now())
            }
        }
    }

    suspend fun resumeItem(itemId: Long) {
        ensureRecovered()
        withContext(Dispatchers.IO) {
            val entity = queueDao.getById(itemId) ?: return@withContext
            if (entity.status == DownloadQueueStatus.PAUSED.name ||
                entity.status == DownloadQueueStatus.FAILED.name
            ) {
                queueDao.update(
                    entity.copy(
                        status = DownloadQueueStatus.PENDING.name,
                        failedPagesJson = null,
                        errorMessage = null,
                        updatedAt = now(),
                    ),
                )
            }
        }
        scheduleNow()
    }

    /** PARTIAL öğede yalnız hatalı sayfaları; FAILED öğede tam bölümü yeniden dener. */
    suspend fun retryItem(itemId: Long) {
        ensureRecovered()
        withContext(Dispatchers.IO) {
            val entity = queueDao.getById(itemId) ?: return@withContext
            when (entity.status.toQueueStatus()) {
                DownloadQueueStatus.PARTIAL -> {
                    synchronized(sessionsLock) { pendingModes[itemId] = ExecutionMode.RETRY_FAILED }
                    queueDao.setStatus(itemId, DownloadQueueStatus.PENDING.name, now())
                }

                DownloadQueueStatus.FAILED -> queueDao.update(
                    entity.copy(
                        status = DownloadQueueStatus.PENDING.name,
                        failedPagesJson = null,
                        errorMessage = null,
                        updatedAt = now(),
                    ),
                )

                else -> Unit
            }
        }
        scheduleNow()
    }

    /** PARTIAL öğenin başarılı sayfalarını kütüphaneye kaydeder. */
    suspend fun saveItemWithoutFailures(itemId: Long) {
        ensureRecovered()
        val entity = withContext(Dispatchers.IO) { queueDao.getById(itemId) } ?: return
        if (entity.status.toQueueStatus() != DownloadQueueStatus.PARTIAL) return
        synchronized(sessionsLock) { if (sessions.containsKey(itemId)) return }
        val item = entity.toDomain()
        val tempDirectory = staging.tempDirectoryFor(itemId)
        val successes = withContext(Dispatchers.IO) { staging.scanStagedPages(tempDirectory) }
        val folderNames = runCatching { libraryRepository.getFolderPathNames(item.folderId) }
            .getOrNull()
        if (folderNames.isNullOrEmpty()) {
            cancelFolderGone(item)
            return
        }
        if (successes.isEmpty()) {
            withContext(Dispatchers.IO) {
                queueDao.setStatusWithError(
                    itemId,
                    DownloadQueueStatus.FAILED.name,
                    "Kaydedilecek sayfa yok",
                    now(),
                )
            }
            return
        }
        val session = DownloadSession(itemId)
        terminalLegacyState = null
        saveItem(
            session = session,
            item = item,
            folderNames = folderNames,
            tempDirectory = tempDirectory,
            successes = successes,
            total = item.totalPages.coerceAtLeast(successes.size),
        )
        scheduleNow()
    }

    /** Öğeyi ve staging'ini siler; kütüphane Chapter/Page kayıtlarına dokunmaz. */
    suspend fun cancelItem(itemId: Long) {
        ensureRecovered()
        val session = synchronized(sessionsLock) { sessions[itemId] }
        var hadSession = false
        if (session != null) {
            hadSession = true
            if (session.cancelReason == CancelReason.NONE) {
                session.cancelReason = CancelReason.CANCEL
            }
            session.cancelRequested.set(true)
            runCatching { session.job?.join() }
        }
        withContext(Dispatchers.IO) {
            val entity = queueDao.getById(itemId)
            staging.delete(staging.tempDirectoryFor(itemId))
            queueDao.deleteById(itemId)
            synchronized(sessionsLock) {
                retainedPageSources.remove(itemId)
                pendingModes.remove(itemId)
            }
            speedById.update { it - itemId }
            if (!hadSession && entity != null) {
                _events.tryEmit(
                    DownloadQueueEvent.Cancelled(itemId, entity.chapterName),
                )
            }
        }
    }

    fun cancelActiveLaunch() {
        scope.launch {
            val ids = synchronized(sessionsLock) { sessions.keys.toList() }
            ids.forEach { cancelItem(it) }
        }
    }

    suspend fun clearCompleted() {
        ensureRecovered()
        withContext(Dispatchers.IO) { queueDao.deleteCompleted() }
    }

    suspend fun moveItemTo(itemId: Long, targetIndex: Int) {
        ensureRecovered()
        withContext(Dispatchers.IO) {
            val all = queueDao.getAllOnce().map { it.toDomain() }
            val moved = moveDownloadQueueItem(all, itemId, targetIndex)
            val timestamp = now()
            database.withTransaction {
                moved.forEachIndexed { index, item ->
                    queueDao.setQueueOrder(item.id, index * QUEUE_ORDER_STEP, timestamp)
                }
            }
        }
    }

    suspend fun moveItemToFront(itemId: Long) = moveItemTo(itemId, 0)

    suspend fun moveItemToEnd(itemId: Long) {
        val count = withContext(Dispatchers.IO) { queueDao.getAllOnce().size }
        moveItemTo(itemId, (count - 1).coerceAtLeast(0))
    }

    /** Hedef klasörü silinmiş öğeyi satır+staging temizliğiyle iptal eder. */
    private suspend fun cancelFolderGone(item: DownloadQueueItem) {
        withContext(Dispatchers.IO) {
            staging.delete(staging.tempDirectoryFor(item.id))
            queueDao.deleteById(item.id)
        }
        speedById.update { it - item.id }
        _events.tryEmit(DownloadQueueEvent.Cancelled(item.id, item.chapterName))
    }

    // ---------------------------------------------------------------------
    // Legacy facade desteği
    // ---------------------------------------------------------------------

    fun hasServiceWork(): Boolean {
        val running = synchronized(sessionsLock) { sessions.isNotEmpty() }
        if (running) return true
        if (!sessionActive) return false
        val snapshot = latestSnapshot ?: return false
        return snapshot.entities.any { it.status == DownloadQueueStatus.PENDING.name }
    }

    fun resetLegacy() {
        terminalLegacyState = null
        val snapshot = latestSnapshot
        val queued = snapshot?.entities?.count {
            it.status == DownloadQueueStatus.PENDING.name || it.status == DownloadQueueStatus.PAUSED.name
        } ?: 0
        _legacyState.value = DownloadState(queuedCount = queued)
    }

    fun retryLatestPartialLaunch() {
        scope.launch {
            val item = items.value.firstOrNull { it.status == DownloadQueueStatus.PARTIAL }
                ?: items.value.firstOrNull { it.status == DownloadQueueStatus.FAILED }
            if (item != null) retryItem(item.id)
        }
    }

    fun saveLatestPartialLaunch() {
        scope.launch {
            val item = items.value.firstOrNull { it.status == DownloadQueueStatus.PARTIAL } ?: return@launch
            saveItemWithoutFailures(item.id)
        }
    }

    fun cancelLegacyLaunch() {
        scope.launch {
            val legacyId = lastLegacyEnqueuedId
            val legacyItem = legacyId?.let { id -> items.value.firstOrNull { it.id == id } }
            if (legacyId != null && legacyItem != null && !legacyItem.isActive) {
                cancelItem(legacyId)
            } else {
                cancelActiveLaunch()
            }
        }
    }

    fun scheduleNow() {
        scope.launch {
            val snapshot = latestSnapshot ?: return@launch
            schedule(snapshot)
        }
    }

    // ---------------------------------------------------------------------
    // Kurtarma
    // ---------------------------------------------------------------------

    /** Açılış kurtarması: DOWNLOADING → PENDING (staging temiz), PARTIAL doğrulama. */
    suspend fun recoverOnStartup() = ensureRecovered()

    private suspend fun ensureRecovered() {
        if (!recovered) {
            recoveryMutex.withLock {
                if (!recovered) {
                    withContext(Dispatchers.IO) {
                        val entities = queueDao.getAllOnce()
                        val downloading = entities.filter {
                            it.status == DownloadQueueStatus.DOWNLOADING.name
                        }
                        if (downloading.isNotEmpty()) {
                            queueDao.resetDownloadingToPending(now())
                            downloading.forEach { entity ->
                                // Tek satır silme hatası kurtarmanın kalanını durdurmamalı.
                                runCatching { staging.delete(staging.tempDirectoryFor(entity.id)) }
                            }
                        }
                        queueDao.getAllOnce()
                            .filter { it.status == DownloadQueueStatus.PARTIAL.name }
                            .forEach { entity ->
                                val tempDirectory = staging.tempDirectoryFor(entity.id)
                                val successes = staging.scanStagedPages(tempDirectory)
                                val failures = decodeFailures(entity.failedPagesJson)
                                val expected = (1..entity.totalPages).filterNot { page ->
                                    failures.any { it.index == page }
                                }
                                val valid = entity.totalPages > 0 &&
                                    successes.map { it.index } == expected
                                if (!valid) {
                                    queueDao.update(
                                        entity.copy(
                                            status = DownloadQueueStatus.PENDING.name,
                                            downloadedPages = 0,
                                            totalPages = 0,
                                            failedPagesJson = null,
                                            errorMessage = null,
                                            updatedAt = now(),
                                        ),
                                    )
                                    runCatching { staging.delete(tempDirectory) }
                                }
                            }
                    }
                    recovered = true
                }
            }
        }
        // DB değişmese bile (ör. yalnızca PENDING öğeler varken) zamanlayıcıyı uyandır.
        scheduleNow()
    }

    // ---------------------------------------------------------------------
    // Zamanlama
    // ---------------------------------------------------------------------

    private suspend fun onSnapshot(snapshot: SchedulerSnapshot) {
        val entityIds = snapshot.entities.mapTo(mutableSetOf()) { it.id }
        synchronized(sessionsLock) {
            sessions.forEach { (id, session) ->
                if (id !in entityIds && session.cancelReason == CancelReason.NONE) {
                    // Satır klasör silme CASCADE'iyle kayboldu; işi iptal et.
                    session.cancelReason = CancelReason.FOLDER_GONE
                    session.cancelRequested.set(true)
                }
            }
        }
        if (snapshot.wifiOnly && !snapshot.wifi) {
            synchronized(sessionsLock) {
                sessions.values.forEach { session ->
                    if (session.cancelReason == CancelReason.NONE) {
                        session.cancelReason = CancelReason.WIFI
                    }
                    session.cancelRequested.set(true)
                }
            }
        }
        publishLegacy(snapshot)
        schedule(snapshot)
    }

    private suspend fun schedule(snapshot: SchedulerSnapshot) {
        scheduleMutex.withLock {
            if (!recovered) {
                scope.launch { runCatching { ensureRecovered() } }
                return@withLock
            }
            val runningCount = synchronized(sessionsLock) { sessions.size }
            val foreground = snapshot.foreground
            if (!foreground && !sessionActive) return@withLock

            if (snapshot.wifiOnly && !snapshot.wifi) {
                if (runningCount == 0) sessionActive = false
                return@withLock
            }

            val slots = snapshot.maxConcurrent - runningCount
            if (slots <= 0) return@withLock
            val pending = snapshot.entities.filter {
                it.status == DownloadQueueStatus.PENDING.name
            }
            if (pending.isEmpty()) {
                if (runningCount == 0) sessionActive = false
                return@withLock
            }

            if (foreground) {
                sessionActive = true
                ChapterDownloadService.start(context)
            }
            pending.take(slots).forEach { entity ->
                val alreadyRunning = synchronized(sessionsLock) { sessions.containsKey(entity.id) }
                if (alreadyRunning) return@forEach
                val mode = synchronized(sessionsLock) {
                    pendingModes.remove(entity.id) ?: ExecutionMode.FRESH
                }
                val retained = synchronized(sessionsLock) { retainedPageSources[entity.id] }
                val session = DownloadSession(entity.id)
                synchronized(sessionsLock) { sessions[entity.id] = session }
                session.job = scope.launch {
                    runItem(entity.id, mode, retained, session)
                }
            }
        }
    }

    // ---------------------------------------------------------------------
    // Yürütme
    // ---------------------------------------------------------------------

    private suspend fun runItem(
        queueId: Long,
        mode: ExecutionMode,
        retainedPageSource: PageSource?,
        session: DownloadSession,
    ) {
        try {
            val entity = withContext(Dispatchers.IO) { queueDao.getById(queueId) }
            if (entity == null) {
                staging.delete(staging.tempDirectoryFor(queueId))
                return
            }
            val item = entity.toDomain()
            withContext(Dispatchers.IO) {
                queueDao.setStatusWithError(queueId, DownloadQueueStatus.DOWNLOADING.name, null, now())
            }
            terminalLegacyState = null

            val folderNames = try {
                libraryRepository.getFolderPathNames(item.folderId)
            } catch (error: Throwable) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                return failItem(queueId, error.message ?: "Hedef klasör okunamadı")
            }
            if (folderNames.isEmpty()) {
                cancelFolderGone(item)
                return
            }

            val pageSource = try {
                buildPageSource(item, retainedPageSource)
            } catch (error: Throwable) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                return failItem(queueId, error.message ?: "Sayfa kaynağı kurulamadı")
            }

            val pages = try {
                pageSource.getPageList()
            } catch (error: Throwable) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                return failItem(queueId, error.message ?: "Sayfa listesi alınamadı")
            }
            if (pages.isEmpty()) {
                return failItem(queueId, "Bölümde indirilecek sayfa bulunamadı")
            }

            val tempDirectory = staging.tempDirectoryFor(queueId)
            val total = pages.size
            val scanned = withContext(Dispatchers.IO) { staging.scanStagedPages(tempDirectory) }
            val allItems = pages.mapIndexed { position, page ->
                DownloadItem(position = position + 1, page = page)
            }

            val successes = mutableListOf<StagedPage>()
            val failures = mutableListOf<PageFailure>()
            val itemsToDownload: List<DownloadItem>
            if (mode == ExecutionMode.RETRY_FAILED) {
                val failedIndices = item.failures.mapTo(mutableSetOf()) { it.index }
                val expectedSuccessIndices = (1..total).filterNot { it in failedIndices }
                val scannedIndices = scanned.map { it.index }
                if (scannedIndices == expectedSuccessIndices) {
                    successes.addAll(scanned)
                    itemsToDownload = allItems.filter { it.position in failedIndices }
                } else {
                    // Staging güvenilmezse tam yeniden indir.
                    itemsToDownload = allItems
                }
            } else {
                successes.addAll(scanned.filter { it.index in 1..total })
                val successIndices = successes.mapTo(mutableSetOf()) { it.index }
                itemsToDownload = allItems.filter { it.position !in successIndices }
            }

            updateProgress(queueId, successes.size, total, failures)
            publishLegacyForItem(item, total, successes.size, failures, saving = false)

            downloadItems(
                session = session,
                pageSource = pageSource,
                tempDirectory = tempDirectory,
                items = itemsToDownload,
                successes = successes,
                failures = failures,
                queueId = queueId,
                total = total,
            )

            val folderNowExists = runCatching {
                libraryRepository.getFolderPathNames(item.folderId)
            }.getOrNull()?.isNotEmpty() == true
            if (!folderNowExists && session.cancelReason == CancelReason.NONE) {
                session.cancelReason = CancelReason.FOLDER_GONE
                session.cancelRequested.set(true)
            }

            if (session.cancelRequested.get()) {
                handleCancelOutcome(queueId, item, session, tempDirectory, successes.size, total)
                return
            }

            if (failures.isEmpty()) {
                saveItem(
                    session = session,
                    item = item,
                    folderNames = folderNames,
                    tempDirectory = tempDirectory,
                    successes = successes.toList(),
                    total = total,
                )
            } else {
                withContext(Dispatchers.IO) {
                    val current = queueDao.getById(queueId)
                    if (current != null) {
                        queueDao.update(
                            current.copy(
                                status = DownloadQueueStatus.PARTIAL.name,
                                downloadedPages = successes.size,
                                totalPages = total,
                                failedPagesJson = encodeFailures(failures),
                                errorMessage = "Bazı sayfalar indirilemedi",
                                updatedAt = now(),
                            ),
                        )
                    }
                }
                terminalLegacyState = item.toLegacyState(
                    total = total,
                    completed = successes.size,
                    failures = failures.toList(),
                    speed = 0L,
                    phase = DownloadPhase.PARTIAL,
                )
                publishLegacyNow()
            }
        } catch (cancellation: kotlinx.coroutines.CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            failItem(queueId, error.message ?: "İndirme başarısız")
        } finally {
            synchronized(sessionsLock) {
                sessions.remove(queueId)
                pendingModes.remove(queueId)
            }
            // PARTIAL/PAUSED/PENDING (Wi-Fi) sonuçlarında sayfa kaynağı aynı
            // süreçte tekrar deneme için korunur; diğer uç durumlarda bırakılır.
            val currentStatus = runCatching { queueDao.getById(queueId)?.status }.getOrNull()
            val keepRetained = currentStatus == DownloadQueueStatus.PARTIAL.name ||
                currentStatus == DownloadQueueStatus.PAUSED.name ||
                currentStatus == DownloadQueueStatus.PENDING.name
            if (!keepRetained) {
                synchronized(sessionsLock) { retainedPageSources.remove(queueId) }
            }
            speedById.update { it - queueId }
            scheduleNow()
        }
    }

    private suspend fun handleCancelOutcome(
        queueId: Long,
        item: DownloadQueueItem,
        session: DownloadSession,
        tempDirectory: File,
        completed: Int,
        total: Int,
    ) {
        when (session.cancelReason) {
            CancelReason.WIFI -> withContext(Dispatchers.IO) {
                val current = queueDao.getById(queueId)
                if (current != null) {
                    queueDao.update(
                        current.copy(
                            status = DownloadQueueStatus.PENDING.name,
                            downloadedPages = completed,
                            totalPages = total,
                            failedPagesJson = null,
                            errorMessage = null,
                            updatedAt = now(),
                        ),
                    )
                }
            }

            CancelReason.PAUSE -> withContext(Dispatchers.IO) {
                val current = queueDao.getById(queueId)
                if (current != null) {
                    queueDao.update(
                        current.copy(
                            status = DownloadQueueStatus.PAUSED.name,
                            downloadedPages = completed,
                            totalPages = total,
                            failedPagesJson = null,
                            errorMessage = null,
                            updatedAt = now(),
                        ),
                    )
                }
            }

            CancelReason.CANCEL, CancelReason.FOLDER_GONE, CancelReason.NONE -> {
                withContext(Dispatchers.IO) {
                    staging.delete(tempDirectory)
                    queueDao.deleteById(queueId)
                }
                _events.tryEmit(DownloadQueueEvent.Cancelled(queueId, item.chapterName))
            }
        }
    }

    private suspend fun failItem(queueId: Long, message: String) {
        val entity = withContext(Dispatchers.IO) { queueDao.getById(queueId) }
        withContext(Dispatchers.IO) {
            queueDao.setStatusWithError(queueId, DownloadQueueStatus.FAILED.name, message, now())
        }
        if (entity != null) {
            val item = entity.toDomain()
            terminalLegacyState = DownloadState(
                requestId = queueId.toString(),
                chapterName = item.chapterName,
                total = item.totalPages,
                completed = item.downloadedPages,
                failed = item.failures.size,
                phase = DownloadPhase.FAILED,
                message = message,
                queuedCount = pendingQueuedCount(),
            )
            publishLegacyNow()
            _events.tryEmit(DownloadQueueEvent.Failed(queueId, item.chapterName, message))
        }
    }

    private suspend fun saveItem(
        session: DownloadSession,
        item: DownloadQueueItem,
        folderNames: List<String>,
        tempDirectory: File,
        successes: List<StagedPage>,
        total: Int,
    ) {
        session.saving = true
        publishLegacyForItem(item, total, successes.size, item.failures, saving = true)
        try {
            val result = saver.save(
                request = item.toRequest(),
                folderNames = folderNames,
                tempDirectory = tempDirectory,
                successes = successes,
                total = total,
            )
            withContext(Dispatchers.IO) {
                val current = queueDao.getById(item.id)
                if (current != null) {
                    queueDao.update(
                        current.copy(
                            status = DownloadQueueStatus.COMPLETED.name,
                            downloadedPages = result.pageCount,
                            totalPages = total,
                            failedPagesJson = null,
                            errorMessage = null,
                            updatedAt = now(),
                        ),
                    )
                }
            }
            terminalLegacyState = DownloadState(
                requestId = item.id.toString(),
                chapterName = item.chapterName,
                total = result.pageCount,
                completed = result.pageCount,
                failed = 0,
                phase = DownloadPhase.DONE,
                missingIndices = result.missingIndices,
                savedChapterId = result.chapterId,
                savedPageCount = result.pageCount,
                queuedCount = pendingQueuedCount(),
            )
            publishLegacyNow()
            _events.tryEmit(
                DownloadQueueEvent.Completed(item.id, item.chapterName, result.chapterId),
            )
        } catch (error: Throwable) {
            if (error is kotlinx.coroutines.CancellationException) throw error
            withContext(Dispatchers.IO) { staging.delete(tempDirectory) }
            val folderExists = runCatching {
                libraryRepository.getFolderPathNames(item.folderId)
            }.getOrNull()?.isNotEmpty() == true
            if (!folderExists) {
                withContext(Dispatchers.IO) { queueDao.deleteById(item.id) }
                _events.tryEmit(DownloadQueueEvent.Cancelled(item.id, item.chapterName))
            } else {
                val message = error.message ?: "Bölüm kaydedilemedi"
                withContext(Dispatchers.IO) {
                    queueDao.setStatusWithError(item.id, DownloadQueueStatus.FAILED.name, message, now())
                }
                terminalLegacyState = DownloadState(
                    requestId = item.id.toString(),
                    chapterName = item.chapterName,
                    total = total,
                    completed = successes.size,
                    phase = DownloadPhase.FAILED,
                    message = message,
                    queuedCount = pendingQueuedCount(),
                )
                publishLegacyNow()
                _events.tryEmit(DownloadQueueEvent.Failed(item.id, item.chapterName, message))
            }
        } finally {
            session.saving = false
        }
    }

    private suspend fun downloadItems(
        session: DownloadSession,
        pageSource: PageSource,
        tempDirectory: File,
        items: List<DownloadItem>,
        successes: MutableList<StagedPage>,
        failures: MutableList<PageFailure>,
        queueId: Long,
        total: Int,
    ) {
        if (items.isEmpty()) return
        val semaphore = Semaphore(MAX_PARALLEL_PAGE_DOWNLOADS)
        val mutex = Mutex()
        val bytesDownloaded = java.util.concurrent.atomic.AtomicLong(0L)
        val startedAt = System.nanoTime()
        val initialItem = withContext(Dispatchers.IO) { queueDao.getById(queueId) }
        val chapterName = initialItem?.chapterName.orEmpty()

        coroutineScope {
            items.forEach { item ->
                launch {
                    semaphore.withPermit {
                        if (session.cancelRequested.get()) return@withPermit
                        val outcome = try {
                            fetchAndStage(pageSource, tempDirectory, item)
                        } catch (error: Throwable) {
                            if (error is kotlinx.coroutines.CancellationException) throw error
                            StageOutcome.Failure(error.message ?: "Bilinmeyen hata")
                        }
                        mutex.withLock {
                            when (outcome) {
                                is StageOutcome.Success -> {
                                    successes.add(outcome.page)
                                    bytesDownloaded.addAndGet(outcome.byteCount.toLong())
                                }

                                is StageOutcome.Failure ->
                                    failures.add(PageFailure(item.position, outcome.reason))
                            }
                            val elapsedMs = ((System.nanoTime() - startedAt) / 1_000_000L)
                                .coerceAtLeast(1L)
                            val speed = downloadBytesPerSecond(bytesDownloaded.get(), elapsedMs)
                            speedById.update { it + (queueId to speed) }
                            updateProgress(queueId, successes.size, total, failures)
                            _legacyState.value = DownloadState(
                                requestId = queueId.toString(),
                                chapterName = chapterName,
                                total = total,
                                completed = successes.size,
                                failed = failures.size,
                                phase = DownloadPhase.DOWNLOADING,
                                bytesPerSecond = speed,
                                failures = failures.toList(),
                                missingIndices = failures.map { it.index },
                                queuedCount = pendingQueuedCount(),
                            )
                        }
                    }
                }
            }
        }
    }

    private suspend fun fetchAndStage(
        pageSource: PageSource,
        tempDirectory: File,
        item: DownloadItem,
    ): StageOutcome {
        val result = pageSource.fetch(item.page)
        return when (result) {
            is FetchResult.Failure -> StageOutcome.Failure(result.reason)
            is FetchResult.Success -> withContext(Dispatchers.IO) {
                val file = File(
                    tempDirectory,
                    "raw-${"%04d".format(item.position)}.${result.format.extension}",
                )
                file.writeBytes(result.bytes)
                val (width, height) = ImageDimensions.read(file)
                StageOutcome.Success(
                    page = StagedPage(
                        index = item.position,
                        file = file,
                        format = result.format,
                        width = width,
                        height = height,
                        hash = Hashing.sha256(result.bytes),
                    ),
                    byteCount = result.bytes.size,
                )
            }
        }
    }

    private suspend fun updateProgress(
        queueId: Long,
        downloaded: Int,
        total: Int,
        failures: List<PageFailure>,
    ) {
        withContext(Dispatchers.IO) {
            val current = queueDao.getById(queueId) ?: return@withContext
            queueDao.update(
                current.copy(
                    downloadedPages = downloaded,
                    totalPages = total,
                    failedPagesJson = if (failures.isEmpty()) null else encodeFailures(failures),
                    updatedAt = now(),
                ),
            )
        }
    }

    // ---------------------------------------------------------------------
    // Sayfa kaynağı kurulumu
    // ---------------------------------------------------------------------

    private suspend fun buildPageSource(item: DownloadQueueItem, retained: PageSource?): PageSource {
        if (retained != null) return retained
        return when (item.kind) {
            DownloadQueueKind.CAPTURE -> CapturePageSource(
                fetcher = fetcher,
                images = decodeCaptureImages(item.captureImagesJson),
                pageUrl = item.pageUrl,
                userAgent = item.userAgent,
            )

            DownloadQueueKind.EXTENSION -> {
                val source = resolveRequiredSource(item)
                ExtensionPageSource(source, buildChapter(item))
            }

            DownloadQueueKind.STREAM_CACHED -> {
                val source = resolveRequiredSource(item)
                val delegate = ExtensionPageSource(source, buildChapter(item))
                val cacheKey = ChapterCacheKey(
                    sourceId = item.sourceId.orEmpty(),
                    chapterUrl = item.chapterUrl.orEmpty(),
                )
                val cachedList = if (item.totalPages > 0 &&
                    streamPageCache.hasCompleteCache(cacheKey, item.totalPages)
                ) {
                    syntheticCachedPageList(item.totalPages)
                } else {
                    null
                }
                CachedStreamPageSource(delegate, streamPageCache, cacheKey, cachedList)
            }
        }
    }

    private fun resolveRequiredSource(item: DownloadQueueItem): HttpSource {
        val sourceId = item.sourceId ?: throw IllegalStateException("Kaynak eklentisi kurulu değil")
        return sourceResolver.resolve(sourceId, item.sourceRuntimeId)
            ?: throw IllegalStateException("Kaynak eklentisi kurulu değil")
    }

    private fun buildChapter(item: DownloadQueueItem): SChapter = SChapter.create().apply {
        url = item.chapterRelativeUrl?.takeIf { it.isNotBlank() }
            ?: item.chapterUrl?.takeIf { it.isNotBlank() }
            ?: item.pageUrl
        name = item.chapterName
        memo = parseChapterMemo(item.chapterMemo)
    }

    private fun parseChapterMemo(raw: String?): JsonObject = runCatching {
        Json.parseToJsonElement(raw.orEmpty()).jsonObject
    }.getOrDefault(JsonObject(emptyMap()))

    private fun inferKind(request: ChapterDownloadRequest, pageSource: PageSource?): DownloadQueueKind =
        request.kind ?: when {
            request.images.isNotEmpty() -> DownloadQueueKind.CAPTURE
            pageSource is CachedStreamPageSource -> DownloadQueueKind.STREAM_CACHED
            pageSource is ExtensionPageSource -> DownloadQueueKind.EXTENSION
            else -> DownloadQueueKind.CAPTURE
        }

    private fun DownloadQueueItem.toRequest(): ChapterDownloadRequest = ChapterDownloadRequest(
        id = id.toString(),
        chapterName = chapterName,
        folderId = folderId,
        pageUrl = pageUrl,
        pageTitle = pageTitle,
        userAgent = userAgent,
        images = decodeCaptureImages(captureImagesJson),
        sourceId = sourceId,
        mangaUrl = mangaUrl,
        chapterUrl = chapterUrl,
        kind = kind,
        sourceRuntimeId = sourceRuntimeId,
        chapterRelativeUrl = chapterRelativeUrl,
        chapterMemo = chapterMemo,
    )

    // ---------------------------------------------------------------------
    // Legacy aggregate yayını
    // ---------------------------------------------------------------------

    private fun pendingQueuedCount(): Int {
        val snapshot = latestSnapshot ?: return 0
        return snapshot.entities.count {
            it.status == DownloadQueueStatus.PENDING.name ||
                it.status == DownloadQueueStatus.PAUSED.name
        }
    }

    private fun publishLegacyNow() {
        val snapshot = latestSnapshot ?: return
        publishLegacy(snapshot)
    }

    private fun publishLegacyForItem(
        item: DownloadQueueItem,
        total: Int,
        completed: Int,
        failures: List<PageFailure>,
        saving: Boolean,
    ) {
        _legacyState.value = DownloadState(
            requestId = item.id.toString(),
            chapterName = item.chapterName,
            total = total,
            completed = completed,
            failed = failures.size,
            phase = when {
                saving -> DownloadPhase.SAVING
                total <= 0 -> DownloadPhase.PREPARING
                else -> DownloadPhase.DOWNLOADING
            },
            bytesPerSecond = speedById.value[item.id] ?: 0L,
            failures = failures.toList(),
            missingIndices = failures.map { it.index },
            queuedCount = pendingQueuedCount(),
        )
    }

    private fun publishLegacy(snapshot: SchedulerSnapshot) {
        val speeds = speedById.value
        val focusedEntity = snapshot.entities.firstOrNull {
            it.status == DownloadQueueStatus.DOWNLOADING.name
        } ?: snapshot.entities.filter {
            it.status == DownloadQueueStatus.PARTIAL.name
        }.maxByOrNull { it.updatedAt }
            ?: snapshot.entities.filter {
                it.status == DownloadQueueStatus.FAILED.name
            }.maxByOrNull { it.updatedAt }

        if (focusedEntity == null) {
            val queued = snapshot.entities.count {
                it.status == DownloadQueueStatus.PENDING.name ||
                    it.status == DownloadQueueStatus.PAUSED.name
            }
            val terminal = terminalLegacyState
            _legacyState.value = if (terminal != null) {
                terminal.copy(queuedCount = queued)
            } else {
                DownloadState(queuedCount = queued)
            }
            return
        }

        val session = synchronized(sessionsLock) { sessions[focusedEntity.id] }
        val item = focusedEntity.toDomain(speedBytesPerSecond = speeds[focusedEntity.id] ?: 0L)
        _legacyState.value = item.toLegacyState(
            total = item.totalPages,
            completed = item.downloadedPages,
            failures = item.failures,
            speed = speeds[focusedEntity.id] ?: 0L,
            phase = when (item.status) {
                DownloadQueueStatus.DOWNLOADING ->
                    if (session?.saving == true) {
                        DownloadPhase.SAVING
                    } else if (item.totalPages <= 0) {
                        DownloadPhase.PREPARING
                    } else {
                        DownloadPhase.DOWNLOADING
                    }

                DownloadQueueStatus.PARTIAL -> DownloadPhase.PARTIAL
                DownloadQueueStatus.FAILED -> DownloadPhase.FAILED
                else -> DownloadPhase.PREPARING
            },
            message = item.errorMessage,
        )
    }

    private fun DownloadQueueItem.toLegacyState(
        total: Int,
        completed: Int,
        failures: List<PageFailure>,
        speed: Long,
        phase: DownloadPhase,
        message: String? = null,
    ): DownloadState = DownloadState(
        requestId = id.toString(),
        chapterName = chapterName,
        total = total,
        completed = completed,
        failed = failures.size,
        phase = phase,
        bytesPerSecond = speed,
        failures = failures,
        missingIndices = failures.map { it.index },
        message = message,
        queuedCount = pendingQueuedCount(),
    )

    private data class DownloadItem(
        val position: Int,
        val page: DownloadPage,
    )

    private sealed interface StageOutcome {
        data class Success(val page: StagedPage, val byteCount: Int) : StageOutcome
        data class Failure(val reason: String) : StageOutcome
    }

    private companion object {
        const val TAG = "DownloadCoordinator"
        const val QUEUE_ORDER_STEP = 1024L
        const val MAX_PARALLEL_PAGE_DOWNLOADS = 4
        val ACTIVE_STATUS_NAMES = listOf(
            DownloadQueueStatus.PENDING.name,
            DownloadQueueStatus.DOWNLOADING.name,
            DownloadQueueStatus.PAUSED.name,
            DownloadQueueStatus.PARTIAL.name,
        )
        val WAITING_STATUSES = setOf(
            DownloadQueueStatus.PENDING,
            DownloadQueueStatus.PAUSED,
            DownloadQueueStatus.DOWNLOADING,
        )
    }
}

private fun String.toQueueStatus(): DownloadQueueStatus =
    runCatching { DownloadQueueStatus.valueOf(this) }.getOrDefault(DownloadQueueStatus.PENDING)
