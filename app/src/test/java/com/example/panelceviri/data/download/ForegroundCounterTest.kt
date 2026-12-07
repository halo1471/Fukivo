package com.example.panelceviri.data.download

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForegroundCounterTest {

    @Test
    fun `sayac on plan durumunu dogru verir`() {
        val counter = ForegroundCounter()
        assertFalse(counter.isForeground)

        counter.onActivityStarted()
        assertTrue(counter.isForeground)

        counter.onActivityStarted()
        counter.onActivityStopped()
        assertTrue("Ikinci activity hala acikken on plan", counter.isForeground)

        counter.onActivityStopped()
        assertFalse(counter.isForeground)

        counter.onActivityStopped()
        assertFalse("Fazladan stop sayaci bozmaz", counter.isForeground)
    }
}
