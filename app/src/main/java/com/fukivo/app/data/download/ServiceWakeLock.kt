package com.fukivo.app.data.download

import android.content.Context
import android.net.wifi.WifiManager
import android.os.PowerManager

/**
 * Ön plan servisleri için timeout'lu PARTIAL_WAKE_LOCK ve WifiLock yardımcısı.
 *
 * Tüm çağrılar `runCatching` ile korunur; `release()` yalnızca kilit
 * tutulurken (`isHeld`) çağrılır. Süresiz acquire kullanılmaz: her
 * acquire bir timeout ile sınırlıdır, yenileme aynı kilidi yeniden acquire eder.
 */
internal class ServiceWakeLock(
    // Context yalnızca saklanır; applicationContext, attach sonrası (onCreate'te)
    // ilk acquire'da çözülür. Servis constructor'ında çözmek NPE üretir (mBase null).
    private val context: Context,
    private val tag: String,
) {
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    fun acquire(timeoutMs: Long) {
        acquireWakeLock(timeoutMs)
        acquireWifiLock()
    }

    fun release() {
        runCatching {
            wakeLock?.takeIf { it.isHeld }?.release()
        }
        wakeLock = null
        runCatching {
            wifiLock?.takeIf { it.isHeld }?.release()
        }
        wifiLock = null
    }

    private fun acquireWakeLock(timeoutMs: Long) {
        runCatching {
            val lock = wakeLock ?: newWakeLock().also { wakeLock = it }
            // Yenileme: eski timeout'u bırakıp aynı kilidi sınırlı süreyle yeniden al.
            if (lock.isHeld) lock.release()
            lock.acquire(timeoutMs)
        }
    }

    private fun acquireWifiLock() {
        runCatching {
            val lock = wifiLock ?: newWifiLock().also { wifiLock = it }
            if (!lock.isHeld) lock.acquire()
        }
    }

    private fun newWakeLock(): PowerManager.WakeLock {
        val powerManager =
            context.applicationContext.getSystemService(Context.POWER_SERVICE) as PowerManager
        return powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, tag).apply {
            setReferenceCounted(false)
        }
    }

    @Suppress("DEPRECATION")
    private fun newWifiLock(): WifiManager.WifiLock {
        val wifiManager =
            context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        return wifiManager.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, tag).apply {
            setReferenceCounted(false)
        }
    }

    companion object {
        /** 15 dakika: aktif iş ilerledikçe yenilenir, pil için sınırlıdır. */
        const val TIMEOUT_MS = 15L * 60L * 1_000L
    }
}
