package com.example.panelceviri.ml.common

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Son kullanımdan [timeoutMs] sonra [onIdle] çalıştırır: ağır ONNX oturumlarını
 * boşta kapatıp RAM/pil serbest bırakmak için. Yeni [touch] çağrısı sayacı
 * sıfırlar; aynı anda en fazla bir zamanlayıcı işi yaşar. Kapatma işi
 * [onIdle] içinde motorun kendi kilidiyle yapılır, böylece çıkarım sürerken
 * asla kapatılmaz.
 */
class IdleUnloadTimer(
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
    private val onIdle: suspend () -> Unit,
) {

    @Volatile
    private var lastUseAt: Long = System.currentTimeMillis()

    private val lock = Any()
    private var job: Job? = null

    /** Kullanım bildir; süre dolunca [onIdle] bir kez çalışır. */
    fun touch() {
        lastUseAt = System.currentTimeMillis()
        synchronized(lock) {
            if (job?.isActive == true) return
            job = scope.launch {
                while (System.currentTimeMillis() - lastUseAt < timeoutMs) {
                    delay(minOf(POLL_MS, timeoutMs.coerceAtLeast(1L)))
                }
                onIdle()
            }
        }
    }

    companion object {
        const val DEFAULT_TIMEOUT_MS = 90_000L
        const val POLL_MS = 1_000L
    }
}
