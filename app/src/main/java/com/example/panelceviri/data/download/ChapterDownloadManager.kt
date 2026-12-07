package com.example.panelceviri.data.download

import com.example.panelceviri.data.files.ChapterSaver
import com.example.panelceviri.data.files.ChapterStaging
import com.example.panelceviri.data.files.Hashing
import com.example.panelceviri.data.files.ImageDimensions
import com.example.panelceviri.data.files.StagedPage
import com.example.panelceviri.domain.download.ChapterDownloadRequest
import com.example.panelceviri.domain.download.DownloadPhase
import com.example.panelceviri.domain.download.DownloadState
import com.example.panelceviri.domain.download.PageFailure
import com.example.panelceviri.domain.repository.LibraryRepository
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Bölüm indirme kuyruğunu yönetir. Tekil olduğu için ekran döndürülse veya
 * uygulama arka plana alınsa da [state] korunur. Ağır işler IO üzerinde yürür.
 */
@Singleton
class ChapterDownloadManager @Inject constructor(
    private val repository: LibraryRepository,
    private val fetcher: ImageFetcher,
    private val staging: ChapterStaging,
    private val saver: ChapterSaver,
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(DownloadState())
    val state: StateFlow<DownloadState> = _state.asStateFlow()

    private val lock = Any()
    private val queue = ArrayDeque<QueueEntry>()
    private var workerJob: Job? = null
    private val cancelRequested = AtomicBoolean(false)
    private var partialSession: PartialSession? = null

    /**
     * Kuyruğa yeni bir bölüm ekler; işçi zaten çalışıyorsa sıraya girer.
     * [pageSource] verilmezse yakalama hattı ([CapturePageSource]) kullanılır.
     */
    fun enqueue(request: ChapterDownloadRequest, pageSource: PageSource? = null) {
        synchronized(lock) { queue.addLast(QueueEntry(request, pageSource)) }
        publishQueueSize()
        start()
    }

    fun start() {
        launchWorker { processQueue() }
    }

    /** Bildirim servisinin çalışmaya devam etmesi gerekip gerekmediğini söyler. */
    fun hasPendingWork(): Boolean {
        val active = _state.value.isActive
        val queued = synchronized(lock) { queue.isNotEmpty() }
        return active || queued || partialSession != null
    }

    /**
     * Aktif indirmeyi iptal eder ve kuyruğu temizler. Kısmi sonuç varsa geçici
     * klasörü siler; yarım bölüm kütüphaneye girmez.
     */
    fun cancel() {
        val partial = partialSession
        if (partial != null && !_state.value.isActive) {
            partialSession = null
            staging.delete(partial.tempDirectory)
            _state.value = DownloadState(
                chapterName = partial.request.chapterName,
                total = partial.total,
                completed = partial.successes.size,
                failed = partial.failedItems.size,
                phase = DownloadPhase.CANCELLED,
                queuedCount = queueSize(),
            )
            return
        }

        cancelRequested.set(true)
        synchronized(lock) { queue.clear() }
        publishQueueSize()
        if (!_state.value.isActive) {
            _state.update { it.copy(phase = DownloadPhase.CANCELLED) }
        }
    }

    fun retryFailed() {
        val session = partialSession ?: return
        partialSession = null
        cancelRequested.set(false)
        launchWorker { retryPartial(session) }
    }

    fun saveWithoutFailures() {
        val session = partialSession ?: return
        partialSession = null
        cancelRequested.set(false)
        launchWorker { savePartial(session) }
    }

    /** Tamamlanmış/iptal edilmiş durumu temizler. */
    fun reset() {
        if (_state.value.isActive) return
        partialSession = null
        _state.value = DownloadState(queuedCount = queueSize())
    }

    @Synchronized
    private fun launchWorker(block: suspend () -> Unit) {
        if (workerJob?.isActive == true) return
        workerJob = scope.launch { block() }
    }

    private suspend fun processQueue() {
        while (true) {
            val entry = synchronized(lock) { queue.removeFirstOrNull() } ?: break
            publishQueueSize()
            when (runDownload(entry)) {
                Outcome.SUCCESS -> Unit
                Outcome.PARTIAL -> return
                Outcome.FAILED, Outcome.CANCELLED -> {
                    synchronized(lock) { queue.clear() }
                    publishQueueSize()
                    return
                }
            }
        }
        _state.update { it.copy(queuedCount = 0) }
    }

    private suspend fun runDownload(entry: QueueEntry): Outcome {
        val request = entry.request
        cancelRequested.set(false)
        _state.value = DownloadState(
            requestId = request.id,
            chapterName = request.chapterName,
            phase = DownloadPhase.PREPARING,
            queuedCount = queueSize(),
        )

        val folderId = request.folderId
            ?: return fail(request, "Hedef klasör seçilmedi")
        val folderNames = try {
            repository.getFolderPathNames(folderId)
        } catch (error: Throwable) {
            return fail(request, error.message ?: "Hedef klasör okunamadı")
        }
        if (folderNames.isEmpty()) {
            return fail(request, "Hedef klasör bulunamadı")
        }

        val pageSource = entry.pageSource ?: CapturePageSource(
            fetcher = fetcher,
            images = request.images,
            pageUrl = request.pageUrl,
            userAgent = request.userAgent,
        )

        val pages = try {
            pageSource.getPageList()
        } catch (error: Throwable) {
            return fail(request, error.message ?: "Sayfa listesi alınamadı")
        }
        if (pages.isEmpty()) {
            return fail(request, "Bölümde indirilecek sayfa bulunamadı")
        }

        val tempDirectory = try {
            staging.createTempDirectory()
        } catch (error: Throwable) {
            return fail(request, error.message ?: "Geçici klasör oluşturulamadı")
        }

        val items = pages.mapIndexed { position, page ->
            DownloadItem(position = position + 1, page = page)
        }
        val total = items.size
        _state.update { it.copy(total = total) }
        val successes = mutableListOf<StagedPage>()
        val failures = mutableListOf<PageFailure>()

        _state.update { it.copy(phase = DownloadPhase.DOWNLOADING) }
        downloadItems(pageSource, tempDirectory, items, successes, failures)

        if (cancelRequested.get()) {
            staging.delete(tempDirectory)
            _state.update {
                it.copy(
                    phase = DownloadPhase.CANCELLED,
                    completed = successes.size,
                    failed = failures.size,
                )
            }
            return Outcome.CANCELLED
        }

        if (failures.isEmpty()) {
            return savePartial(
                PartialSession(
                    request = request,
                    pageSource = pageSource,
                    folderNames = folderNames,
                    tempDirectory = tempDirectory,
                    total = total,
                    successes = successes.toList(),
                    failedItems = emptyList(),
                    failures = emptyList(),
                ),
            )
        }

        val failedPositions = failures.mapTo(mutableSetOf()) { it.index }
        val failedItems = items.filter { it.position in failedPositions }
        partialSession = PartialSession(
            request = request,
            pageSource = pageSource,
            folderNames = folderNames,
            tempDirectory = tempDirectory,
            total = total,
            successes = successes.toList(),
            failedItems = failedItems,
            failures = failures.toList(),
        )
        _state.update {
            it.copy(
                phase = DownloadPhase.PARTIAL,
                completed = successes.size,
                failed = failures.size,
                failures = failures.toList(),
                missingIndices = failures.map { failure -> failure.index },
            )
        }
        return Outcome.PARTIAL
    }

    private suspend fun retryPartial(session: PartialSession) {
        cancelRequested.set(false)
        _state.value = DownloadState(
            requestId = session.request.id,
            chapterName = session.request.chapterName,
            total = session.total,
            completed = session.successes.size,
            phase = DownloadPhase.PREPARING,
            queuedCount = queueSize(),
        )

        val successes = session.successes.toMutableList()
        val failures = mutableListOf<PageFailure>()
        _state.update { it.copy(phase = DownloadPhase.DOWNLOADING) }
        downloadItems(
            pageSource = session.pageSource,
            tempDirectory = session.tempDirectory,
            items = session.failedItems,
            successes = successes,
            failures = failures,
        )

        if (cancelRequested.get()) {
            staging.delete(session.tempDirectory)
            _state.update { it.copy(phase = DownloadPhase.CANCELLED) }
            return
        }

        if (failures.isEmpty()) {
            savePartial(
                session.copy(
                    successes = successes.toList(),
                    failedItems = emptyList(),
                    failures = emptyList(),
                ),
            )
            return
        }

        val failedPositions = failures.mapTo(mutableSetOf()) { it.index }
        val remaining = session.failedItems.filter { it.position in failedPositions }
        partialSession = session.copy(
            successes = successes.toList(),
            failedItems = remaining,
            failures = failures.toList(),
        )
        _state.update {
            it.copy(
                phase = DownloadPhase.PARTIAL,
                completed = successes.size,
                failed = failures.size,
                failures = failures.toList(),
                missingIndices = failures.map { failure -> failure.index },
            )
        }
    }

    private suspend fun savePartial(session: PartialSession): Outcome {
        _state.update {
            it.copy(
                phase = DownloadPhase.SAVING,
                completed = session.successes.size,
                failed = session.failures.size,
            )
        }
        return try {
            val result = saver.save(
                request = session.request,
                folderNames = session.folderNames,
                tempDirectory = session.tempDirectory,
                successes = session.successes,
                total = session.total,
            )
            partialSession = null
            _state.update {
                it.copy(
                    phase = DownloadPhase.DONE,
                    completed = result.pageCount,
                    failed = 0,
                    failures = emptyList(),
                    missingIndices = result.missingIndices,
                    savedChapterId = result.chapterId,
                    savedPageCount = result.pageCount,
                )
            }
            Outcome.SUCCESS
        } catch (error: Throwable) {
            staging.delete(session.tempDirectory)
            _state.update {
                it.copy(
                    phase = DownloadPhase.FAILED,
                    message = error.message ?: "Bölüm kaydedilemedi",
                )
            }
            Outcome.FAILED
        }
    }

    private suspend fun downloadItems(
        pageSource: PageSource,
        tempDirectory: File,
        items: List<DownloadItem>,
        successes: MutableList<StagedPage>,
        failures: MutableList<PageFailure>,
    ) {
        if (items.isEmpty()) return

        val semaphore = Semaphore(MAX_PARALLEL_DOWNLOADS)
        val mutex = Mutex()
        val bytesDownloaded = AtomicLong(0L)
        val startedAt = System.nanoTime()

        coroutineScope {
            items.forEach { item ->
                launch {
                    semaphore.withPermit {
                        if (cancelRequested.get()) return@withPermit
                        val outcome = try {
                            fetchAndStage(pageSource, tempDirectory, item)
                        } catch (error: Throwable) {
                            StageOutcome.Failure(error.message ?: "Bilinmeyen hata")
                        }
                        mutex.withLock {
                            when (outcome) {
                                is StageOutcome.Success -> {
                                    successes.add(outcome.page)
                                    bytesDownloaded.addAndGet(outcome.byteCount.toLong())
                                }

                                is StageOutcome.Failure -> {
                                    failures.add(PageFailure(item.position, outcome.reason))
                                }
                            }
                            val elapsedMs = ((System.nanoTime() - startedAt) / 1_000_000L)
                                .coerceAtLeast(1L)
                            val speed = bytesDownloaded.get() * 1_000L / elapsedMs
                            _state.update {
                                it.copy(
                                    completed = successes.size,
                                    failed = failures.size,
                                    bytesPerSecond = speed,
                                )
                            }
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

    private fun fail(request: ChapterDownloadRequest, message: String): Outcome {
        _state.value = DownloadState(
            requestId = request.id,
            chapterName = request.chapterName,
            phase = DownloadPhase.FAILED,
            message = message,
            queuedCount = queueSize(),
        )
        return Outcome.FAILED
    }

    private fun publishQueueSize() {
        _state.update { it.copy(queuedCount = queueSize()) }
    }

    private fun queueSize(): Int = synchronized(lock) { queue.size }

    private data class QueueEntry(
        val request: ChapterDownloadRequest,
        val pageSource: PageSource?,
    )

    private data class DownloadItem(
        val position: Int,
        val page: DownloadPage,
    )

    private data class PartialSession(
        val request: ChapterDownloadRequest,
        val pageSource: PageSource,
        val folderNames: List<String>,
        val tempDirectory: File,
        val total: Int,
        val successes: List<StagedPage>,
        val failedItems: List<DownloadItem>,
        val failures: List<PageFailure>,
    )

    private sealed interface StageOutcome {
        data class Success(val page: StagedPage, val byteCount: Int) : StageOutcome
        data class Failure(val reason: String) : StageOutcome
    }

    private enum class Outcome {
        SUCCESS,
        PARTIAL,
        FAILED,
        CANCELLED,
    }

    private companion object {
        const val MAX_PARALLEL_DOWNLOADS = 4
    }
}
