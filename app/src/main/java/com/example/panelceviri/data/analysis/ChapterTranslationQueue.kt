package com.example.panelceviri.data.analysis

import android.content.Context
import android.util.Log
import com.example.panelceviri.data.local.ChapterDao
import com.example.panelceviri.domain.analysis.AnalysisProgress
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Kuyruk işi türü. TRANSLATE, 10-c'den itibaren gerçek çeviri hattını çalıştırır. */
enum class TranslationQueueMode { SCAN, TRANSLATE, ANALYZE_AND_TRANSLATE, CLEAR_TRANSLATION, CLEAR_DETECTION }

/**
 * Ön plan servisi yalnızca uzun süren işlerde gerekir. Temizleme işleri kısa
 * DB işlemleridir; servis başlatmadan süreç içinde tamamlanır. Bu, servis
 * yaşam döngüsüne bağlı çökme riskini temizleme yolundan tamamen çıkarır.
 */
fun shouldStartForeground(mode: TranslationQueueMode): Boolean =
    mode == TranslationQueueMode.SCAN ||
        mode == TranslationQueueMode.TRANSLATE ||
        mode == TranslationQueueMode.ANALYZE_AND_TRANSLATE

data class TranslationQueueEntry(
    val chapterId: Long,
    val chapterTitle: String = "",
    val mode: TranslationQueueMode,
    val stage: String = "Sırada",
    val percent: Int = 0,
    val completedPages: Int = 0,
    val totalPages: Int = 0,
    val error: String? = null,
    val active: Boolean = false,
    /** Son turda çevrilemeyen sayfa sıraları (1 tabanlı). */
    val failedPageIndices: List<Int> = emptyList(),
    /** Yeniden denemede yalnız bu sayfalar işlenir; boş = tüm bölüm. */
    val pageFilter: Set<Int> = emptySet(),
    /** Kullanıcı duraklattı; giriş "Devam et" için korunur. */
    val paused: Boolean = false,
)

/** Testlerde ve çeviri altyapısı yokken kullanılan boş koşucu. */
object NoopChapterTranslationRunner : ChapterTranslationRunner {
    override suspend fun translateChapter(
        chapterId: Long,
        pageIndices: Set<Int>,
        onProgress: suspend (AnalysisProgress) -> Unit,
    ): ChapterTranslationSummary = ChapterTranslationSummary(
        error = "Çeviri altyapısı hazır değil.",
    )
}

/**
 * Bölüm analiz/çeviri kuyruğu (tekil, sıralı).
 *
 * [onStageStatus] **suspend**'dir: aşama güncellemesi tamamlanmadan analiz
 * bir sonraki aşamaya geçmez; böylece "%100'de eski aşama" yarışı olmaz.
 * İşlemler sıralıdır; iptal edilen bölüm sonraki işleri engellemez.
 */
@Singleton
class ChapterTranslationQueue @Inject constructor(
    private val engine: ChapterAnalysisEngine,
    private val chapterDao: ChapterDao?,
    @ApplicationContext private val context: Context?,
    private val translationRunner: ChapterTranslationRunner,
) {
    /** Testler için: bağlam ve DAO olmadan, ön plan servisi başlatılmadan çalışır. */
    constructor(engine: ChapterAnalysisEngine) :
        this(engine, null, null, NoopChapterTranslationRunner)

    /** Testler için: sahte çeviri koşucusu ile. */
    constructor(engine: ChapterAnalysisEngine, runner: ChapterTranslationRunner) :
        this(engine, null, null, runner)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutex = Mutex()

    private data class QueuedWork(
        val entry: TranslationQueueEntry,
        val completion: CompletableDeferred<Unit> = CompletableDeferred(),
    )

    private val pending = ArrayDeque<QueuedWork>()
    private val jobByChapter = mutableMapOf<Long, Job>()
    private var dispatcherJob: Job? = null
    private var activeChapterId: Long? = null
    private var activeCompletion: CompletableDeferred<Unit>? = null

    private val _entries = MutableStateFlow<Map<Long, TranslationQueueEntry>>(emptyMap())

    /** chapterId -> kuyruk durumu (İndirmeler > Çeviriler sekmesi bunu gösterir). */
    val entries: StateFlow<Map<Long, TranslationQueueEntry>> = _entries.asStateFlow()

    val activeEntries: List<TranslationQueueEntry>
        get() = _entries.value.values.filter { it.active || it.error != null }

    suspend fun enqueue(
        chapterId: Long,
        mode: TranslationQueueMode,
        pageFilter: Set<Int> = emptySet(),
    ): Boolean {
        val chapterTitle = runCatching { chapterDao?.getById(chapterId)?.title }
            .getOrNull().orEmpty()
        val added = mutex.withLock {
            val existing = _entries.value[chapterId]
            // Yalnız gerçekten bekleyen/çalışan iş varken reddet; hata/yarım
            // artığı (active=false) yeni isteğin önüne geçmemeli.
            val busy = existing != null &&
                (existing.active || activeChapterId == chapterId ||
                    pending.any { it.entry.chapterId == chapterId })
            if (busy) {
                false
            } else {
                val entry = TranslationQueueEntry(
                    chapterId = chapterId,
                    chapterTitle = chapterTitle,
                    mode = mode,
                    pageFilter = pageFilter,
                )
                _entries.value = _entries.value + (chapterId to entry)
                pending.addLast(QueuedWork(entry))
                true
            }
        }
        if (added) {
            // Servis yalnızca uzun süren tarama/çeviri işlerinde ve uygulama ön
            // plandayken başlatılır; temizleme işleri süreç içinde tamamlanır.
            if (shouldStartForeground(mode)) {
                TranslationForegroundService.startIfForeground(context)
            }
            ensureDispatcher()
        }
        return added
    }

    /**
     * Duraklat: çalışan/bekleyen işin coroutine'i durdurulur fakat tamamlanan
     * sayfalar ve kuyruk girişi korunur (`paused = true`, "Duraklatıldı").
     * [resume] ile aynı kipten kaldığı yerden devam edilir.
     */
    suspend fun pause(chapterId: Long): Boolean {
        var jobToCancel: Job? = null
        var completionToAwait: CompletableDeferred<Unit>? = null
        val paused = mutex.withLock {
            val pendingWork = pending.firstOrNull { it.entry.chapterId == chapterId }
            if (pendingWork != null) {
                pending.remove(pendingWork)
                pendingWork.completion.complete(Unit)
                val current = _entries.value[chapterId] ?: pendingWork.entry
                _entries.value = _entries.value + (chapterId to current.copy(
                    stage = STAGE_PAUSED,
                    active = false,
                    paused = true,
                ))
                true
            } else {
                val current = _entries.value[chapterId]
                when {
                    current == null || current.error != null -> false
                    activeChapterId == chapterId -> {
                        jobToCancel = jobByChapter[chapterId]
                        completionToAwait = activeCompletion
                        _entries.value = _entries.value + (chapterId to current.copy(
                            stage = STAGE_PAUSED,
                            active = false,
                            paused = true,
                        ))
                        true
                    }
                    else -> {
                        _entries.value = _entries.value + (chapterId to current.copy(
                            stage = STAGE_PAUSED,
                            active = false,
                            paused = true,
                        ))
                        true
                    }
                }
            }
        }
        jobToCancel?.cancel()
        if (paused && completionToAwait != null) {
            // İş gerçekten durana ve dispatcher aktif bölümü bırakana kadar bekle.
            completionToAwait.await()
        }
        return paused
    }

    /** Duraklatılmış bölümü aynı kip ve sayfa filtresiyle yeniden kuyruğa alır. */
    suspend fun resume(chapterId: Long): Boolean {
        val data = mutex.withLock {
            val entry = _entries.value[chapterId]
            if (entry != null && entry.paused) {
                _entries.value = _entries.value - chapterId
                entry.mode to entry.pageFilter
            } else {
                null
            }
        } ?: return false
        return enqueue(chapterId, data.first, data.second)
    }

    /**
     * İptal: sıradaki iş kaldırılır, çalışan işin coroutine'i iptal edilir ve
     * bölüm durumu [ChapterAnalysisEngine.onCancelled] ile toparlanır.
     * Hatalı girişler de bu yolla kapatılır.
     */
    suspend fun cancel(chapterId: Long) {
        var jobToCancel: Job? = null
        var completionToAwait: CompletableDeferred<Unit>? = null
        mutex.withLock {
            val pendingWork = pending.firstOrNull { it.entry.chapterId == chapterId }
            if (pendingWork != null) {
                pending.remove(pendingWork)
                _entries.value = _entries.value - chapterId
                pendingWork.completion.complete(Unit)
            } else if (activeChapterId == chapterId) {
                jobToCancel = jobByChapter[chapterId]
                completionToAwait = activeCompletion
            } else if (_entries.value.containsKey(chapterId)) {
                _entries.value = _entries.value - chapterId
            }
        }
        jobToCancel?.cancel()
        if (jobToCancel != null && completionToAwait != null) {
            withContext(NonCancellable) { completionToAwait.await() }
        }
    }

    /**
     * Hatalı girişi yeniden kuyruğa alır. Yalnız hatalı sayfalar varsa onlar
     * işlenir; başarılı sayfalar çeviri önbelleğinden/mevcut metinden atlanır.
     */
    suspend fun retry(chapterId: Long): Boolean {
        val retryData = mutex.withLock {
            val entry = _entries.value[chapterId]
            if (entry != null && activeChapterId != chapterId &&
                (entry.error != null || entry.failedPageIndices.isNotEmpty())
            ) {
                _entries.value = _entries.value - chapterId
                val filter = entry.failedPageIndices.toSet().ifEmpty { entry.pageFilter }
                entry.mode to filter
            } else {
                null
            }
        } ?: return false
        return enqueue(chapterId, retryData.first, retryData.second)
    }

    private fun ensureDispatcher() {
        if (dispatcherJob?.isActive == true) return
        dispatcherJob = scope.launch { dispatchLoop() }
    }

    private suspend fun dispatchLoop() {
        try {
            while (true) {
                val work = mutex.withLock {
                    val next = pending.removeFirstOrNull()
                    if (next != null) {
                        activeChapterId = next.entry.chapterId
                        activeCompletion = next.completion
                        // Giriş iptal ile araya girmiş olabilir; `!!` yerine
                        // güvenli okuma kullan (korunmasız NPE süreç çökmesi olur).
                        val current = _entries.value[next.entry.chapterId]
                        if (current != null) {
                            _entries.value = _entries.value + (next.entry.chapterId to
                                current.copy(active = true))
                        }
                    }
                    next
                } ?: break
                try {
                    val job = scope.launch { processWork(work) }
                    var cancelAfterLaunch: Job? = null
                    mutex.withLock {
                        jobByChapter[work.entry.chapterId] = job
                        // Pause, iş başlar başlamaz istenmiş olabilir.
                        if (_entries.value[work.entry.chapterId]?.paused == true) {
                            cancelAfterLaunch = job
                        }
                    }
                    cancelAfterLaunch?.cancel()
                    job.join()
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (throwable: Throwable) {
                    // Dispatcher döngüsündeki istisna süreç çökmesine dönüşmemeli.
                    Log.e(TAG, "Kuyruk işi yürütülemedi: ${work.entry.chapterId}", throwable)
                    runCatching {
                        mutex.withLock { _entries.value = _entries.value - work.entry.chapterId }
                    }
                } finally {
                    mutex.withLock {
                        jobByChapter.remove(work.entry.chapterId)
                        if (activeChapterId == work.entry.chapterId) activeChapterId = null
                        if (activeCompletion === work.completion) activeCompletion = null
                    }
                    work.completion.complete(Unit)
                }
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (throwable: Throwable) {
            Log.e(TAG, "Kuyruk döngüsü beklenmedik şekilde durdu", throwable)
        } finally {
            // Kuyruk boşaldı: ön plan servisini durdur.
            TranslationForegroundService.stop(context)
        }
    }

    private suspend fun processWork(work: QueuedWork) {
        val chapterId = work.entry.chapterId
        var keepEntry = false
        try {
            when (work.entry.mode) {
                TranslationQueueMode.SCAN -> runAnalysis(chapterId)
                TranslationQueueMode.TRANSLATE -> {
                    val summary = translationRunner.translateChapter(
                        chapterId = chapterId,
                        pageIndices = work.entry.pageFilter,
                        onProgress = { progress -> onStageStatus(progress) },
                    )
                    if (keepPartialEntry(chapterId, summary)) keepEntry = true
                }
                TranslationQueueMode.ANALYZE_AND_TRANSLATE -> {
                    val summary = translationRunner.analyzeAndTranslateChapter(
                        chapterId = chapterId,
                        pageIndices = work.entry.pageFilter,
                        onProgress = { progress -> onStageStatus(progress) },
                    )
                    if (keepPartialEntry(chapterId, summary)) keepEntry = true
                }
                TranslationQueueMode.CLEAR_TRANSLATION -> {
                    onStageStatus(AnalysisProgress(chapterId, "Çeviri temizleniyor", 0))
                    engine.clearTranslations(chapterId)
                    onStageStatus(AnalysisProgress(chapterId, "Çeviri temizlendi", 100))
                }
                TranslationQueueMode.CLEAR_DETECTION -> {
                    onStageStatus(AnalysisProgress(chapterId, "Algılama temizleniyor", 0))
                    engine.clearDetection(chapterId)
                    onStageStatus(AnalysisProgress(chapterId, "Algılama temizlendi", 100))
                }
            }
            if (!keepEntry) {
                mutex.withLock {
                    val current = _entries.value[chapterId]
                    if (current?.paused != true) {
                        _entries.value = _entries.value - chapterId
                    }
                }
            }
        } catch (cancellation: CancellationException) {
            withContext(NonCancellable) {
                runCatching { engine.onCancelled(chapterId) }
                mutex.withLock {
                    val current = _entries.value[chapterId]
                    if (current == null) {
                        // İptal girişi zaten kaldırdı.
                    } else if (current.paused) {
                        _entries.value = _entries.value + (chapterId to current.copy(
                            stage = STAGE_PAUSED,
                            active = false,
                        ))
                    } else {
                        _entries.value = _entries.value - chapterId
                    }
                }
            }
            throw cancellation
        } catch (throwable: Throwable) {
            Log.e(TAG, "Kuyruk işi hatası: $chapterId (${work.entry.mode})", throwable)
            runCatching {
                mutex.withLock {
                    val current = _entries.value[chapterId]
                    if (current != null) {
                        _entries.value = _entries.value + (chapterId to current.copy(
                            stage = "Hata",
                            error = throwable.message ?: "İşlem başarısız oldu.",
                            active = false,
                        ))
                    }
                }
            }
        }
    }

    private suspend fun runAnalysis(chapterId: Long) {
        engine.analyzeChapter(chapterId) { progress ->
            // Suspend aşama bildirimi: güncelleme bitmeden analiz devam etmez.
            onStageStatus(progress)
        }
    }

    private suspend fun keepPartialEntry(
        chapterId: Long,
        summary: ChapterTranslationSummary,
    ): Boolean {
        val partial = summary.failedPageIndices.isNotEmpty() || summary.error != null
        if (!partial) return false
        mutex.withLock {
            val current = _entries.value[chapterId]
            if (current != null) {
                _entries.value = _entries.value + (chapterId to current.copy(
                    stage = summary.error ?: "${summary.failedPageIndices.size} sayfa çevrilemedi",
                    percent = 100,
                    completedPages = summary.translatedPages,
                    totalPages = summary.totalPages,
                    failedPageIndices = summary.failedPageIndices,
                    error = summary.error,
                    active = false,
                ))
            }
        }
        return true
    }

    /** Suspend aşama güncellemesi; kuyruk durumu ve servis bildirimi buradan beslenir. */
    suspend fun onStageStatus(progress: AnalysisProgress) {
        mutex.withLock {
            val current = _entries.value[progress.chapterId]
            if (current != null && !current.paused) {
                _entries.value = _entries.value + (progress.chapterId to current.copy(
                    stage = progress.stage,
                    percent = progress.percent.coerceIn(0, 100),
                    completedPages = progress.pageIndex.coerceAtLeast(0),
                    totalPages = progress.pageCount.coerceAtLeast(0),
                    active = true,
                ))
            }
        }
        TranslationForegroundService.publishStatus(
            text = "${progress.stage} %${progress.percent.coerceIn(0, 100)}",
        )
    }

    private companion object {
        const val TAG = "ChapterTranslationQueue"
        const val STAGE_PAUSED = "Duraklatıldı"
    }
}
