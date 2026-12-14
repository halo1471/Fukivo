package com.example.panelceviri.data.analysis

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.panelceviri.MainActivity
import com.example.panelceviri.R
import com.example.panelceviri.data.download.ForegroundTracker
import com.example.panelceviri.data.download.ServiceWakeLock
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Analiz/çeviri kuyruğu için ön plan servisi.
 *
 * Yalnızca uygulama ön plandayken başlatılır ([startIfForeground]);
 * `ForegroundServiceStartNotAllowedException`, güvenlik hataları ve bildirim
 * izni reddi çökme üretmez. Başladıktan sonra arka planda kuyruğu tamamlar.
 */
@AndroidEntryPoint
class TranslationForegroundService : Service() {

    @Inject
    lateinit var queue: ChapterTranslationQueue

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var sawWork = false
    private val wakeLock = ServiceWakeLock(this, "PanelCeviri:TranslationQueue")

    override fun onCreate() {
        super.onCreate()
        val started = runCatching {
            createChannel()
            startForegroundCompat(buildNotification(latestStatus.value))
            true
        }.onFailure { throwable ->
            Log.w(TAG, "Ön plan servisi başlatılamadı", throwable)
        }.getOrDefault(false)
        if (!started) {
            stopSelf()
            return
        }
        wakeLock.acquire(ServiceWakeLock.TIMEOUT_MS)
        scope.launch {
            try {
                latestStatus.collect { text ->
                    if (text.isNotBlank()) {
                        sawWork = true
                        // Aktif iş sürerken wake lock timeout'unu tazele.
                        wakeLock.acquire(ServiceWakeLock.TIMEOUT_MS)
                    }
                    val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    runCatching { manager.notify(NOTIFICATION_ID, buildNotification(text)) }
                }
            } finally {
                wakeLock.release()
            }
        }
        scope.launch {
            queue.entries.collect { entries ->
                if (entries.values.any { it.active }) sawWork = true
                if (sawWork && entries.values.none { it.active }) {
                    wakeLock.release()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL_ACTIVE) {
            scope.launch {
                val activeId = queue.entries.value.values.firstOrNull { it.active }?.chapterId
                activeId?.let { queue.cancel(it) }
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        wakeLock.release()
        scope.cancel()
        super.onDestroy()
    }

    private fun startForegroundCompat(notification: Notification) {
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            },
        )
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.capture_download_notification_title),
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
    }

    private fun buildNotification(text: String): Notification {
        val cancelIntent = PendingIntent.getService(
            this,
            REQUEST_CANCEL,
            Intent(this, TranslationForegroundService::class.java).setAction(ACTION_CANCEL_ACTIVE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val contentIntent = PendingIntent.getActivity(
            this,
            REQUEST_OPEN_DOWNLOADS,
            Intent(this, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_OPEN_DOWNLOADS, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("Baloncuk analizi / çeviri")
            .setContentText(text.ifBlank { "Kuyruk işleniyor" })
            .setContentIntent(contentIntent)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setProgress(0, 0, true)
            .addAction(0, getString(R.string.capture_cancel), cancelIntent)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "translation_queue"
        const val NOTIFICATION_ID = 4201
        const val ACTION_CANCEL_ACTIVE = "com.example.panelceviri.action.CANCEL_TRANSLATION"
        private const val TAG = "TranslationFgService"
        private const val REQUEST_CANCEL = 4301
        private const val REQUEST_OPEN_DOWNLOADS = 4302

        private val _latestStatus = MutableStateFlow("")
        val latestStatus: StateFlow<String> = _latestStatus.asStateFlow()

        fun publishStatus(text: String) {
            _latestStatus.value = text
        }

        /**
         * Yalnızca uygulama ön plandayken başlatır. Arka plandan başlatma denemesi
         * ve `ForegroundServiceStartNotAllowedException` çökme üretmeden yutulur;
         * kuyruk süreç içinde çalışmaya devam eder.
         */
        fun startIfForeground(context: Context?): Boolean {
            val appContext = context?.applicationContext ?: return false
            if (!ForegroundTracker.isInForeground) return false
            return runCatching {
                ContextCompat.startForegroundService(
                    appContext,
                    Intent(appContext, TranslationForegroundService::class.java),
                )
                true
            }.getOrDefault(false)
        }

        fun stop(context: Context?) {
            val appContext = context?.applicationContext ?: return
            runCatching {
                appContext.stopService(Intent(appContext, TranslationForegroundService::class.java))
            }
        }
    }
}
