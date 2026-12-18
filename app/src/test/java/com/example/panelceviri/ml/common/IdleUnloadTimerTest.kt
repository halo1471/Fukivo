package com.example.panelceviri.ml.common

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** Sprint 2: boşta ONNX oturum kapatma zamanlayıcısı (saf JVM). */
class IdleUnloadTimerTest {

    @Test
    fun `sure dolunca onIdle bir kez calisir`() = runBlocking {
        var calls = 0
        val timer = IdleUnloadTimer(timeoutMs = 40, scope = this, onIdle = { calls++ })
        timer.touch()
        delay(300)
        assertEquals(1, calls)
    }

    @Test
    fun `touch sayaci sifirlar ve tekrar calistirmaz`() = runBlocking {
        var calls = 0
        val timer = IdleUnloadTimer(timeoutMs = 120, scope = this, onIdle = { calls++ })
        repeat(6) {
            timer.touch()
            delay(30)
        }
        assertEquals("surekli touch varken kapatmamali", 0, calls)
        delay(400)
        assertEquals(1, calls)
    }

    @Test
    fun `onIdle sonrasi yeni touch yeniden zamanlar`() = runBlocking {
        var calls = 0
        val timer = IdleUnloadTimer(timeoutMs = 40, scope = this, onIdle = { calls++ })
        timer.touch()
        delay(300)
        assertEquals(1, calls)
        timer.touch()
        delay(300)
        assertEquals(2, calls)
    }
}
