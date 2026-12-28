package com.fukivo.app.data.download

import android.app.ForegroundServiceStartNotAllowedException
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.fukivo.app.domain.download.DownloadPhase
import com.fukivo.app.domain.download.DownloadState
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * İndirme sürerken süreci ön planda tutar. Bildirimde bölüm adı, ilerleme ve
 * iptal düğmesi gösterilir. İş bitince temiz sonuç bildirimi bırakıp durur.
 */
@AndroidEntryPoint
class ChapterDownloadService : Service() {

    @Inject
    lateinit var coordinator: DownloadCoordinator

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var finished = false
    private var cancelRequested = false
    private var lastChapterName = ""
    private val wakeLock = ServiceWakeLock(this, "Fukivo:ChapterDownload")

    override fun onCreate() {
        super.onCreate()
        DownloadNotificationFactory.ensureChannel(this)
        val current = coordinator.legacyState.value
        val initial = if (current.isActive) current else DownloadState()
        startForeground(
            DownloadNotificationFactory.NOTIFICATION_ID,
            DownloadNotificationFactory.build(this, initial),
        )
        wakeLock.acquire(ServiceWakeLock.TIMEOUT_MS)

        scope.launch {
            try {
                coordinator.legacyState.collect { state ->
                    if (finished) return@collect
                    if (state.isActive || state.phase == DownloadPhase.PARTIAL) {
                        // Aktif iş sürerken wake lock timeout'unu tazele.
                        wakeLock.acquire(ServiceWakeLock.TIMEOUT_MS)
                    }
                    if (state.chapterName.isNotBlank()) lastChapterName = state.chapterName
                    if (state.isActive) {
                        val notificationManager =
                            getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                        // Android 13+ bildirim izni reddi çökme üretmez.
                        runCatching {
                            notificationManager.notify(
                                DownloadNotificationFactory.NOTIFICATION_ID,
                                DownloadNotificationFactory.build(this@ChapterDownloadService, state),
                            )
                        }
                    }
                    if (!coordinator.hasServiceWork()) {
                        finish(state)
                    }
                }
            } finally {
                wakeLock.release()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            cancelRequested = true
            val state = coordinator.legacyState.value
            if (state.chapterName.isNotBlank()) lastChapterName = state.chapterName
            coordinator.cancelActiveLaunch()
        } else {
            cancelRequested = false
            coordinator.scheduleNow()
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        if (!finished) {
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            runCatching {
                val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                manager.cancel(DownloadNotificationFactory.NOTIFICATION_ID)
            }
        }
        wakeLock.release()
        scope.cancel()
        super.onDestroy()
    }

    private fun finish(state: DownloadState) {
        if (finished) return
        finished = true
        wakeLock.release()
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val terminal = when {
            state.phase == DownloadPhase.DONE ||
                state.phase == DownloadPhase.PARTIAL ||
                state.phase == DownloadPhase.FAILED ||
                state.phase == DownloadPhase.CANCELLED -> state

            cancelRequested -> DownloadState(
                chapterName = lastChapterName.ifBlank { state.chapterName },
                phase = DownloadPhase.CANCELLED,
            )

            else -> null
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        // Sonuç bildirimi ayrı kimlikte; aktif bildirim her durumda açıkça kaldırılır.
        runCatching { manager.cancel(DownloadNotificationFactory.NOTIFICATION_ID) }
        if (terminal != null) {
            runCatching {
                manager.notify(
                    DownloadNotificationFactory.RESULT_NOTIFICATION_ID,
                    DownloadNotificationFactory.build(this, terminal),
                )
            }
        }
        stopSelf()
    }

    companion object {
        private const val ACTION_CANCEL = "com.fukivo.app.action.CANCEL_DOWNLOAD"

        fun start(context: Context) {
            // Foreground service yalnizca uygulama on plandayken baslatilir.
            if (!ForegroundTracker.isInForeground) return

            try {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, ChapterDownloadService::class.java),
                )
            } catch (error: Exception) {
                // Android 12+ arka plandan baslatmayi reddedebilir; indirme
                // ChapterDownloadManager'in kendi kapsaminda devam eder.
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                    error !is ForegroundServiceStartNotAllowedException
                ) {
                    throw error
                }
            }
        }
    }
}
