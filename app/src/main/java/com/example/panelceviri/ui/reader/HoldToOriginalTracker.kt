package com.example.panelceviri.ui.reader

/**
 * Basılı tutunca anlık orijinal gösterme durum makinesi (saf mantık).
 * Zamanlayıcı Compose tarafında kurulur; bu sınıf yalnızca olaylara karar verir:
 * hareketsiz basılı tutma süresince, slop aşımı/2. parmak olmadan [timerFired]
 * true döner. [reset] her çıkış yolunda (up/cancel/dispose) çağrılır.
 */
internal class HoldToOriginalTracker {

    var shown: Boolean = false
        private set

    var moved: Boolean = false
        private set

    private var active: Boolean = false
    private var downX: Float = 0f
    private var downY: Float = 0f

    fun down(x: Float, y: Float) {
        active = true
        shown = false
        moved = false
        downX = x
        downY = y
    }

    /** Hareket/pointer olayı; gösteriliyorsa gizleme sinyali için true döner. */
    fun move(x: Float, y: Float, activePointers: Int): Boolean {
        if (!active) return false
        val dx = x - downX
        val dy = y - downY
        if (activePointers > 1 || dx * dx + dy * dy > SLOP_PX * SLOP_PX) {
            moved = true
        }
        if (moved && shown) {
            shown = false
            return true
        }
        return false
    }

    /** Zamanlayıcı süresi dolduğunda çağrılır; gösterime geçtiyse true döner. */
    fun timerFired(): Boolean {
        if (active && !moved && !shown) {
            shown = true
            return true
        }
        return false
    }

    /** Up/Cancel/dispose çıkışı: gösteriliyorsa gizleme sinyali için true döner. */
    fun reset(): Boolean {
        val wasShown = shown
        shown = false
        active = false
        moved = false
        return wasShown
    }

    companion object {
        const val HOLD_MS = 280L
        const val SLOP_PX = 24f
    }
}
