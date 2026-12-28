package com.fukivo.app.data.download

import android.content.Context
import android.content.ContextWrapper
import android.net.wifi.WifiManager
import android.os.PowerManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowPowerManager

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ServiceWakeLockTest {

    /**
     * Regresyon: servis attach edilmeden (mBase null) kurulan WakeLock yardımcısı
     * constructor'da `applicationContext`'e erişirse NPE ile süreç ölür.
     * Kurulum çökmemeli; acquire/release de güvenli olmalı.
     */
    @Test
    fun `attach edilmemis context ile kurulum ve kullanim cokmez`() {
        val baseLess = ContextWrapper(null)
        val lock = ServiceWakeLock(baseLess, "Fukivo:Test")
        lock.acquire(1_000L)
        lock.release()
    }

    @Test
    fun `application context ile acquire ve cift release guvenli`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val lock = ServiceWakeLock(context, "Fukivo:Test")
        lock.acquire(60_000L)
        lock.acquire(60_000L)
        lock.release()
        lock.release()
    }

    @Test
    fun `acquire aktif iste wake ve wifi kilidini tutar release birakir`() {
        ShadowPowerManager.clearWakeLocks()
        val context = ApplicationProvider.getApplicationContext<Context>()
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val wifiManager = context.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val lock = ServiceWakeLock(context, "Fukivo:Test")

        lock.acquire(ServiceWakeLock.TIMEOUT_MS)

        val wakeLock = ShadowPowerManager.getLatestWakeLock()
        assertTrue(wakeLock.isHeld)
        assertEquals(1, shadowOf(wifiManager).activeLockCount)

        // Yenileme ayni kilidi ikinci kez saymaz.
        lock.acquire(ServiceWakeLock.TIMEOUT_MS)
        assertTrue(wakeLock.isHeld)
        assertEquals(1, shadowOf(wifiManager).activeLockCount)

        lock.release()
        assertFalse(wakeLock.isHeld)
        assertEquals(0, shadowOf(wifiManager).activeLockCount)

        // Cift release guvenli ve sayaci negatife dusurmez.
        lock.release()
        assertFalse(wakeLock.isHeld)
        assertEquals(0, shadowOf(wifiManager).activeLockCount)
    }

    @Test
    fun `timeout sinirli ve yenilenebilir aralikta`() {
        assertEquals(15L * 60L * 1_000L, ServiceWakeLock.TIMEOUT_MS)
    }
}
