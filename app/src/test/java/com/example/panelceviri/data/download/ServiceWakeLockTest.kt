package com.example.panelceviri.data.download

import android.content.Context
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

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
        val lock = ServiceWakeLock(baseLess, "PanelCeviri:Test")
        lock.acquire(1_000L)
        lock.release()
    }

    @Test
    fun `application context ile acquire ve cift release guvenli`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val lock = ServiceWakeLock(context, "PanelCeviri:Test")
        lock.acquire(60_000L)
        lock.acquire(60_000L)
        lock.release()
        lock.release()
    }
}
