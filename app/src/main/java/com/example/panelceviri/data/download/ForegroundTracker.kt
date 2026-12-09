package com.example.panelceviri.data.download

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Acik Activity sayaci. Foreground service yalnizca uygulama on plandayken
 * baslatilir; arka plandan baslatma Android 12+ ile zaten reddedilir.
 */
class ForegroundCounter {

    private var started = 0
    private val foregroundFlow = MutableStateFlow(false)

    /** On plan durumunun akışı; kuyruk zamanlayıcısı bunu dinler. */
    val isInForegroundFlow: StateFlow<Boolean> = foregroundFlow.asStateFlow()

    @get:Synchronized
    val isForeground: Boolean
        get() = started > 0

    @Synchronized
    fun onActivityStarted() {
        started += 1
        foregroundFlow.value = true
    }

    @Synchronized
    fun onActivityStopped() {
        if (started > 0) started -= 1
        foregroundFlow.value = started > 0
    }
}

/** Uygulama genelindeki on plan durumu. Activity yasam dongusunden beslenir. */
object ForegroundTracker {

    private val counter = ForegroundCounter()

    val isInForeground: Boolean get() = counter.isForeground

    val isInForegroundFlow: StateFlow<Boolean> get() = counter.isInForegroundFlow

    fun activityStarted() = counter.onActivityStarted()

    fun activityStopped() = counter.onActivityStopped()
}
