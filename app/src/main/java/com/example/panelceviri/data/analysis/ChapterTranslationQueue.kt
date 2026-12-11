package com.example.panelceviri.data.analysis

import android.content.Context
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

/** Kuyruk işi türü. 10-a'da TRANSLATE yalnızca analizi yürütür (çeviri katmanı 10-c). */
enum class TranslationQueueMode { SCAN, TRANSLATE, CLEAR_TRANSLATION, CLEAR_DETECTION }

data class TranslationQueueEntry(
    val chapterId: Long,
    val mode: TranslationQueueMode,
    val stage: String = "Sırada",
    val percent: Int = 0,
    val error: String? = null,
    val active: Boolean = false,
)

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
) {
    /** Testler için: bağlam ve DAO olmadan, ön plan servisi başlatılmadan çalışır. */
    constructor(engine: ChapterAnalysisEngine) : this(engine, null, null)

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

    private val _entries = MutableStateFlow<Map<Long, TranslationQueueEntry>>(emptyMap())

    /** chapterId -> kuyruk durumu (İndirmeler > Çeviriler sekmesi bunu gösterir). */
    val entries: StateFlow<Map<Long, TranslationQueueEntry>> = _entries.asStateFlow()

    val activeEntries: List<TranslationQueueEntry>
        get() = _entries.value.values.filter { it.active || it.error != null }

    suspend fun enqueue(chapterId: Long, mode: TranslationQueueMode): Boolean {
        val added = mutex.withLock {
            if (_entries.value.containsKey(chapterId)) {
                false
            } else {
                val entry = TranslationQueueEntry(chapterId = chapterId, mode = mode)
                _entries.value = _entries.value + (chapterId to entry)
                pending.addLast(QueuedWork(entry))
                true
            }
        }
        if (added) {
            // Servis yalnızca uygulama ön plandayken başlatılır; başlatılamasa
            // bile kuyruk süreç içinde işlemeye devam eder.
            TranslationForegroundService.startIfForeground(context)
            ensureDispatcher()
        }
        return added
    }

    /**
     * İptal: sıradaki iş kaldırılır, çalışan işin coroutine'i iptal edilir ve
     * bölüm durumu [ChapterAnalysisEngine.onCancelled] ile toparlanır.
     * Hatalı girişler de bu yolla kapatılır.
     */
    suspend fun cancel(chapterId: Long) {
        var jobToCancel: Job? = null
        mutex.withLock {
            val pendingWork = pending.firstOrNull { it.entry.chapterId == chapterId }
            if (pendingWork != null) {
                pending.remove(pendingWork)
                _entries.value = _entries.value - chapterId
                pendingWork.completion.complete(Unit)
            } else if (activeChapterId == chapterId) {
                jobToCancel = jobByChapter[chapterId]
            } else if (_entries.value.containsKey(chapterId)) {
                _entries.value = _entries.value - chapterId
            }
        }
        jobToCancel?.cancel()
    }

    /** Hatalı girişi aynı kip ile yeniden kuyruğa alır. */
    suspend fun retry(chapterId: Long): Boolean {
        val mode = mutex.withLock {
            val entry = _entries.value[chapterId]
            if (entry?.error != null && activeChapterId != chapterId) {
                _entries.value = _entries.value - chapterId
                entry.mode
            } else {
                null
            }
        } ?: return false
        return enqueue(chapterId, mode)
    }

    private fun ensureDispatcher() {
        if (dispatcherJob?.isActive == true) return
        dispatcherJob = scope.launch { dispatchLoop() }
    }

    private suspend fun dispatchLoop() {
        while (true) {
            val work = mutex.withLock {
                val next = pending.removeFirstOrNull()
                if (next != null) {
                    activeChapterId = next.entry.chapterId
                    _entries.value = _entries.value + (next.entry.chapterId to
                        _entries.value[next.entry.chapterId]!!.copy(active = true))
                }
                next
            } ?: break
            val job = scope.launch { processWork(work) }
            mutex.withLock { jobByChapter[work.entry.chapterId] = job }
            job.join()
            mutex.withLock {
                jobByChapter.remove(work.entry.chapterId)
                if (activeChapterId == work.entry.chapterId) activeChapterId = null
            }
        }
        // Kuyruk boşaldı: ön plan servisini durdur.
        TranslationForegroundService.stop(context)
    }

    private suspend fun processWork(work: QueuedWork) {
        val chapterId = work.entry.chapterId
        try {
            when (work.entry.mode) {
                TranslationQueueMode.SCAN -> runAnalysis(chapterId)
                TranslationQueueMode.TRANSLATE -> {
                    runAnalysis(chapterId)
                    // Aşama 10-c çeviri katmanı burada çalışacak; 10-a ağ çağrısı yapmaz.
                    onStageStatus(
                        AnalysisProgress(chapterId, "Çeviri (sonraki aşama)", 100),
                    )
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
            mutex.withLock { _entries.value = _entries.value - chapterId }
        } catch (cancellation: CancellationException) {
            withContext(NonCancellable) {
                runCatching { engine.onCancelled(chapterId) }
                mutex.withLock { _entries.value = _entries.value - chapterId }
            }
            throw cancellation
        } catch (throwable: Throwable) {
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
        } finally {
            work.completion.complete(Unit)
        }
    }

    private suspend fun runAnalysis(chapterId: Long) {
        engine.analyzeChapter(chapterId) { progress ->
            // Suspend aşama bildirimi: güncelleme bitmeden analiz devam etmez.
            onStageStatus(progress)
        }
    }

    /** Suspend aşama güncellemesi; kuyruk durumu ve servis bildirimi buradan beslenir. */
    suspend fun onStageStatus(progress: AnalysisProgress) {
        mutex.withLock {
            val current = _entries.value[progress.chapterId]
            if (current != null) {
                _entries.value = _entries.value + (progress.chapterId to current.copy(
                    stage = progress.stage,
                    percent = progress.percent.coerceIn(0, 100),
                    active = true,
                ))
            }
        }
        TranslationForegroundService.publishStatus(
            text = "${progress.stage} %${progress.percent.coerceIn(0, 100)}",
        )
    }
}
