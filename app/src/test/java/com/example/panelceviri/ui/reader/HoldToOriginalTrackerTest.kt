package com.example.panelceviri.ui.reader

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HoldToOriginalTrackerTest {

    @Test
    fun `hareketsiz basili tutmada timer gosterir`() {
        val tracker = HoldToOriginalTracker()
        tracker.down(100f, 100f)
        assertTrue(tracker.timerFired())
        assertTrue(tracker.shown)
        // İkinci tetik tekrar sinyal vermez.
        assertFalse(tracker.timerFired())
    }

    @Test
    fun `slop asimi timerden once gelirse gostermez`() {
        val tracker = HoldToOriginalTracker()
        tracker.down(100f, 100f)
        tracker.move(140f, 100f, activePointers = 1)
        assertTrue(tracker.moved)
        assertFalse(tracker.timerFired())
        assertFalse(tracker.shown)
    }

    @Test
    fun `gosterilirken slop asimi ve ikinci parmak aninda gizler`() {
        val tracker = HoldToOriginalTracker()
        tracker.down(100f, 100f)
        tracker.timerFired()
        assertTrue(tracker.move(100f, 100f, activePointers = 2))
        assertFalse(tracker.shown)

        val second = HoldToOriginalTracker()
        second.down(0f, 0f)
        second.timerFired()
        assertTrue(second.move(60f, 0f, activePointers = 1))
        assertFalse(second.shown)
    }

    @Test
    fun `reset yalnizca bir kez gizleme sinyali verir`() {
        val tracker = HoldToOriginalTracker()
        tracker.down(10f, 10f)
        tracker.timerFired()
        assertTrue(tracker.reset())
        assertFalse(tracker.reset())
        assertFalse(tracker.shown)
    }
}
