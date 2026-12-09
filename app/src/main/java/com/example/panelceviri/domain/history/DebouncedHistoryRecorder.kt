package com.example.panelceviri.domain.history

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Gecmis kaydini debounce eder: hizli sayfa degisimlerinde yalnizca son deger
 * yazilir. Cikista [flushNow] bekleyen kaydi `NonCancellable` ile tamamlar.
 */
class DebouncedHistoryRecorder<T>(
    private val scope: CoroutineScope,
    private val delayMillis: Long = 1_500L,
    private val writer: suspend (T) -> Unit,
) {
    private val mutex = Mutex()
    private var pending: T? = null
    private var pendingMarker: Any? = null
    private var job: Job? = null

    fun submit(value: T) {
        synchronized(this) {
            pending = value
            pendingMarker = Any()
            job?.cancel()
            job = scope.launch {
                delay(delayMillis)
                flushNow()
            }
        }
    }

    /** Bekleyen kaydi hemen yazar; iptal edilse bile tamamlanir. */
    suspend fun flushNow() {
        val value: T
        val marker: Any?
        synchronized(this) {
            value = pending ?: return
            marker = pendingMarker
        }
        withContext(NonCancellable) {
            mutex.withLock {
                // Ayni deger birden fazla flush ile yazilmasin.
                synchronized(this@DebouncedHistoryRecorder) {
                    if (pendingMarker !== marker) return@withLock
                }
                writer(value)
                synchronized(this@DebouncedHistoryRecorder) {
                    if (pendingMarker === marker) {
                        pending = null
                        pendingMarker = null
                    }
                }
            }
        }
    }

    fun cancel() {
        synchronized(this) {
            job?.cancel()
            job = null
        }
    }

    /** ViewModel temizlenirken cagrilir; yazim icin bagimsiz kapsam kullanir. */
    fun flushOnClear(independentScope: CoroutineScope) {
        val value: T
        synchronized(this) {
            value = pending ?: return
            job?.cancel()
            job = null
        }
        independentScope.launch {
            withContext(NonCancellable) {
                mutex.withLock { writer(value) }
            }
        }
    }
}
