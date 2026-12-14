package com.example.panelceviri.ui.reader

/**
 * Basılı tutunca anlık orijinal gösterme durum makinesi (saf mantık).
 * İki tetik yolu vardır: olay gelirse [onEvent] süre kontrolüyle gösterir
 * (sürekli olay akışı zamanlayıcıyı aç bırakmaz), olay gelmezse Compose
 * tarafındaki zaman aşımı [timerFired] çağırır. Kayma eşiği [down] ile verilen
 * `viewConfiguration.touchSlop` değeridir. [reset] her çıkış yolunda
 * (up/cancel/dispose) çağrılır.
 */
internal class HoldToOriginalTracker {

    enum class Action { NONE, SHOW, HIDE }

    var shown: Boolean = false
        private set

    var moved: Boolean = false
        private set

    private var active: Boolean = false
    private var downTimeMs: Long = 0L
    private var downX: Float = 0f
    private var downY: Float = 0f
    private var slopPx: Float = DEFAULT_SLOP_PX

    /**
     * Yeni jest başlangıcı. [slopPx] Compose `viewConfiguration.touchSlop`
     * değeridir (dp tabanlı standart eşik); verilmezse testler için sabit.
     */
    fun down(timeMs: Long, x: Float, y: Float, slopPx: Float = DEFAULT_SLOP_PX) {
        active = true
        shown = false
        moved = false
        downTimeMs = timeMs
        downX = x
        downY = y
        this.slopPx = slopPx.coerceAtLeast(MIN_SLOP_PX)
    }

    /** Pointer olayı kararı: süre dolduysa SHOW, slop/2. parmak varsa HIDE. */
    fun onEvent(timeMs: Long, x: Float, y: Float, activePointers: Int): Action {
        if (!active) return Action.NONE
        val dx = x - downX
        val dy = y - downY
        if (activePointers > 1 || dx * dx + dy * dy > slopPx * slopPx) {
            moved = true
        }
        if (moved) {
            return if (shown) {
                shown = false
                Action.HIDE
            } else {
                Action.NONE
            }
        }
        if (!shown && timeMs - downTimeMs >= HOLD_MS) {
            shown = true
            return Action.SHOW
        }
        return Action.NONE
    }

    /** Zaman aşımı süresi dolduğunda çağrılır; gösterime geçtiyse true döner. */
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

        /** Compose touchSlop verilmediğinde (birim test) kullanılan varsayılan. */
        const val DEFAULT_SLOP_PX = 24f

        /** Aşırı küçük/sıfır slop'a karşı taban (yanlışlıkla anında iptal olmasın). */
        const val MIN_SLOP_PX = 8f
    }
}
