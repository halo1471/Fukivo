package com.fukivo.app.data.analysis

import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.fukivo.app.data.download.ForegroundTracker
import com.fukivo.app.data.download.ServiceTerminalCleanup
import com.fukivo.app.data.download.ServiceWakeLock
import com.fukivo.app.domain.analysis.AnalysisProgress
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
    private var foregroundActive = false
    private val wakeLock = ServiceWakeLock(this, "Fukivo:TranslationQueue")
    private val finisher by lazy {
        ServiceTerminalCleanup(
            notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager,
            activeNotificationId = TranslationNotificationFactory.NOTIFICATION_ID,
            resultNotificationId = TranslationNotificationFactory.RESULT_NOTIFICATION_ID,
            stopForeground = {
                if (foregroundActive) {
                    runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
                    foregroundActive = false
                }
            },
            releaseLocks = { wakeLock.release() },
            stopSelf = { stopSelf() },
        )
    }

    override fun onCreate() {
        super.onCreate()
        val started = runCatching {
            TranslationNotificationFactory.ensureChannel(this)
            val initial = state.value.takeIf {
                it.phase == TranslationNotificationPhase.RUNNING
            } ?: TranslationNotificationState()
            startForegroundCompat(TranslationNotificationFactory.build(this, initial))
            foregroundActive = true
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
                state.collect { current ->
                    if (finisher.isFinished) return@collect
                    if (current.phase == TranslationNotificationPhase.RUNNING) {
                        // Aktif iş sürerken wake/wifi kilitlerini yenile.
                        wakeLock.acquire(ServiceWakeLock.TIMEOUT_MS)
                        val manager =
                            getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                        runCatching {
                            manager.notify(
                                TranslationNotificationFactory.NOTIFICATION_ID,
                                TranslationNotificationFactory.build(
                                    this@TranslationForegroundService,
                                    current,
                                ),
                            )
                        }
                    } else {
                        finishWithResult(current)
                    }
                }
            } finally {
                wakeLock.release()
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
        if (!finisher.isFinished) {
            if (foregroundActive) {
                runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
                foregroundActive = false
            }
            runCatching {
                val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                manager.cancel(TranslationNotificationFactory.NOTIFICATION_ID)
            }
        }
        wakeLock.release()
        scope.cancel()
        super.onDestroy()
    }

    private fun finishWithResult(result: TranslationNotificationState?) {
        if (finisher.isFinished) return
        val resultNotification = result?.let { TranslationNotificationFactory.build(this, it) }
        // Sonuç bildirimi ayrı kimlikte; aktif bildirim her durumda açıkça kaldırılır.
        finisher.finish(resultNotification)
    }

    private fun startForegroundCompat(notification: Notification) {
        ServiceCompat.startForeground(
            this,
            TranslationNotificationFactory.NOTIFICATION_ID,
            notification,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            },
        )
    }

    companion object {
        const val CHANNEL_ID = TranslationNotificationFactory.CHANNEL_ID
        const val NOTIFICATION_ID = TranslationNotificationFactory.NOTIFICATION_ID
        const val ACTION_CANCEL_ACTIVE = "com.fukivo.app.action.CANCEL_TRANSLATION"
        private const val TAG = "TranslationFgService"

        private val _state = MutableStateFlow(TranslationNotificationState())
        val state: StateFlow<TranslationNotificationState> = _state.asStateFlow()

        private val _latestStatus = MutableStateFlow("")
        val latestStatus: StateFlow<String> = _latestStatus.asStateFlow()

        fun publishStatus(text: String) {
            _latestStatus.value = text
            _state.value = TranslationNotificationState(
                phase = TranslationNotificationPhase.RUNNING,
                stage = text,
            )
        }

        fun publishProgress(progress: AnalysisProgress, chapterTitle: String = "") {
            val percent = progress.percent.coerceIn(0, 100)
            _latestStatus.value = "${progress.stage} %$percent"
            _state.value = TranslationNotificationState(
                phase = TranslationNotificationPhase.RUNNING,
                stage = progress.stage,
                percent = percent,
                current = progress.pageIndex.coerceAtLeast(0),
                total = progress.pageCount.coerceAtLeast(0),
                chapterTitle = chapterTitle,
            )
        }

        fun publishResult(
            phase: TranslationNotificationPhase,
            completionTitle: String = "Çeviri tamamlandı",
            detail: String = "",
            errorMessage: String = "",
        ) {
            _latestStatus.value = ""
            _state.value = TranslationNotificationState(
                phase = phase,
                completionTitle = completionTitle,
                detail = detail,
                errorMessage = errorMessage,
            )
        }

        fun prepareRunning() {
            if (_state.value.phase != TranslationNotificationPhase.RUNNING) {
                _latestStatus.value = ""
                _state.value = TranslationNotificationState()
            }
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
