package com.example.panelceviri.data.download

/**
 * Acik Activity sayaci. Foreground service yalnizca uygulama on plandayken
 * baslatilir; arka plandan baslatma Android 12+ ile zaten reddedilir.
 */
class ForegroundCounter {

    private var started = 0

    @get:Synchronized
    val isForeground: Boolean
        get() = started > 0

    @Synchronized
    fun onActivityStarted() {
        started += 1
    }

    @Synchronized
    fun onActivityStopped() {
        if (started > 0) started -= 1
    }
}

/** Uygulama genelindeki on plan durumu. Activity yasam dongusunden beslenir. */
object ForegroundTracker {

    private val counter = ForegroundCounter()

    val isInForeground: Boolean get() = counter.isForeground

    fun activityStarted() = counter.onActivityStarted()

    fun activityStopped() = counter.onActivityStopped()
}
