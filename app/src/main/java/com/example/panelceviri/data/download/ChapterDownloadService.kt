package com.example.panelceviri.data.download

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.panelceviri.R
import com.example.panelceviri.domain.download.DownloadPhase
import com.example.panelceviri.domain.download.DownloadState
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * İndirme sürerken süreci ön planda tutar. Bildirimde bölüm adı, ilerleme ve
 * iptal düğmesi gösterilir. İş bitince servis kendini durdurur.
 */
@AndroidEntryPoint
class ChapterDownloadService : Service() {

    @Inject
    lateinit var manager: ChapterDownloadManager

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var sawWork = false

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(NOTIFICATION_ID, buildNotification(manager.state.value))

        scope.launch {
            manager.state.collect { state ->
                if (state.isActive || state.phase == DownloadPhase.PARTIAL) {
                    sawWork = true
                }
                val notificationManager =
                    getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                notificationManager.notify(NOTIFICATION_ID, buildNotification(state))
                if (sawWork && !manager.hasPendingWork()) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            manager.cancel()
        } else {
            manager.start()
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun buildNotification(state: DownloadState): Notification {
        val cancelIntent = PendingIntent.getService(
            this,
            REQUEST_CANCEL,
            Intent(this, ChapterDownloadService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val text = when {
            state.phase == DownloadPhase.PARTIAL ->
                "Hatalı sayfalar var: ${state.failed}"
            state.total > 0 ->
                "${state.chapterName}: ${state.completed + state.failed}/${state.total}"
            else -> "Hazırlanıyor…"
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(getString(R.string.capture_download_notification_title))
            .setContentText(text)
            .setOnlyAlertOnce(true)
            .setOngoing(state.isActive)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .addAction(0, getString(R.string.capture_cancel), cancelIntent)

        if (state.total > 0) {
            builder.setProgress(state.total, state.completed + state.failed, false)
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val notificationManager =
            getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (notificationManager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.capture_download_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.capture_download_channel_description)
            setShowBadge(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    companion object {
        private const val CHANNEL_ID = "chapter_downloads"
        private const val NOTIFICATION_ID = 4101
        private const val REQUEST_CANCEL = 4102
        private const val ACTION_CANCEL = "com.example.panelceviri.action.CANCEL_DOWNLOAD"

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
