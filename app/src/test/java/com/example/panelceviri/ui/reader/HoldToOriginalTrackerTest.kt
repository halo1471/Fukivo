package com.example.panelceviri.ui.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HoldToOriginalTrackerTest {

    @Test
    fun `hareketsiz basili tutmada timer gosterir`() {
        val tracker = HoldToOriginalTracker()
        tracker.down(0L, 100f, 100f)
        assertTrue(tracker.timerFired())
        assertTrue(tracker.shown)
        // İkinci tetik tekrar sinyal vermez.
        assertFalse(tracker.timerFired())
    }

    @Test
    fun `surekli olay akisinda sure kontrolu gosterir`() {
        val tracker = HoldToOriginalTracker()
        tracker.down(0L, 100f, 100f)
        assertEquals(HoldToOriginalTracker.Action.NONE, tracker.onEvent(100L, 101f, 100f, 1))
        assertEquals(HoldToOriginalTracker.Action.NONE, tracker.onEvent(200L, 102f, 101f, 1))
        assertEquals(HoldToOriginalTracker.Action.SHOW, tracker.onEvent(300L, 102f, 101f, 1))
        assertTrue(tracker.shown)
        assertEquals(HoldToOriginalTracker.Action.NONE, tracker.onEvent(400L, 102f, 101f, 1))
    }

    @Test
    fun `slop asimi timerden once gelirse gostermez`() {
        val tracker = HoldToOriginalTracker()
        tracker.down(0L, 100f, 100f)
        tracker.onEvent(100L, 140f, 100f, 1)
        assertTrue(tracker.moved)
        assertFalse(tracker.timerFired())
        assertFalse(tracker.shown)
    }

    @Test
    fun `gosterilirken slop asimi ve ikinci parmak aninda gizler`() {
        val tracker = HoldToOriginalTracker()
        tracker.down(0L, 100f, 100f)
        tracker.timerFired()
        assertEquals(
            HoldToOriginalTracker.Action.HIDE,
            tracker.onEvent(400L, 100f, 100f, 2),
        )
        assertFalse(tracker.shown)

        val second = HoldToOriginalTracker()
        second.down(0L, 0f, 0f)
        second.timerFired()
        assertEquals(
            HoldToOriginalTracker.Action.HIDE,
            second.onEvent(400L, 60f, 0f, 1),
        )
        assertFalse(second.shown)
    }

    @Test
    fun `slop parametresi esik ustu ve alti kaymayi ayirir`() {
        val inside = HoldToOriginalTracker()
        inside.down(0L, 0f, 0f, slopPx = 60f)
        assertEquals(
            HoldToOriginalTracker.Action.NONE,
            inside.onEvent(100L, 55f, 0f, 1),
        )
        assertFalse(inside.moved)
        assertEquals(
            HoldToOriginalTracker.Action.SHOW,
            inside.onEvent(300L, 55f, 0f, 1),
        )

        val outside = HoldToOriginalTracker()
        outside.down(0L, 0f, 0f, slopPx = 60f)
        outside.onEvent(100L, 65f, 0f, 1)
        assertTrue(outside.moved)
        assertFalse(outside.timerFired())
    }

    @Test
    fun `reset yalnizca bir kez gizleme sinyali verir`() {
        val tracker = HoldToOriginalTracker()
        tracker.down(0L, 10f, 10f)
        tracker.timerFired()
        assertTrue(tracker.reset())
        assertFalse(tracker.reset())
        assertFalse(tracker.shown)
    }
}
