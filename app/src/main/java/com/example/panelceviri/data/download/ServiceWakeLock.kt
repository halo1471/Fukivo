package com.example.panelceviri.data.download

import android.content.Context
import android.os.PowerManager

/**
 * Ön plan servisleri için timeout'lu PARTIAL_WAKE_LOCK yardımcısı.
 *
 * Tüm çağrılar `runCatching` ile korunur; `release()` yalnızca kilit
 * tutulurken (`isHeld`) çağrılır. Süresiz acquire kullanılmaz: her
 * acquire bir timeout ile sınırlıdır, yenileme aynı kilidi yeniden acquire eder.
 */
internal class ServiceWakeLock(
    context: Context,
    private val tag: String,
) {
    private val appContext = context.applicationContext
    private var wakeLock: PowerManager.WakeLock? = null

    fun acquire(timeoutMs: Long) {
        runCatching {
            val lock = wakeLock ?: newLock().also { wakeLock = it }
            lock.acquire(timeoutMs)
        }
    }

    fun release() {
        runCatching {
            wakeLock?.takeIf { it.isHeld }?.release()
        }
        wakeLock = null
    }

    private fun newLock(): PowerManager.WakeLock {
        val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
        return powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, tag).apply {
            setReferenceCounted(false)
        }
    }

    companion object {
        /** 4 saat: uzun indirme/çeviri kuyrukları için yeterli, pil için sınırlı. */
        const val TIMEOUT_MS = 4L * 60L * 60L * 1000L
    }
}
