package com.fukivo.app.data.analysis

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.fukivo.app.MainActivity
import com.fukivo.app.R
import com.fukivo.app.ui.locale.AppLocaleManager

enum class TranslationNotificationPhase { RUNNING, COMPLETED, CANCELLED, FAILED }

data class TranslationNotificationState(
    val phase: TranslationNotificationPhase = TranslationNotificationPhase.RUNNING,
    val stage: String = "",
    val percent: Int = 0,
    val current: Int = 0,
    val total: Int = 0,
    val chapterTitle: String = "",
    val completionTitle: String = "",
    val detail: String = "",
    val errorMessage: String = "",
)

/** Analiz/çeviri ön plan bildirimi ve sonuç bildirimi üretir. */
object TranslationNotificationFactory {
    // Android eski kanalın önem/ses/görünürlük ayarlarını önbellekte tutar.
    const val CHANNEL_ID = "translation_queue_v3"
    val LEGACY_CHANNEL_IDS = listOf("translation_queue_v2", "translation_queue")
    const val NOTIFICATION_ID = 4201
    const val RESULT_NOTIFICATION_ID = 4202
    private const val REQUEST_CANCEL = 4301
    private const val REQUEST_OPEN_DOWNLOADS = 4302

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val localized = AppLocaleManager.localizedContext(context)
        val manager = localized.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            localized.getString(R.string.notification_analysis_translation_title),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
        LEGACY_CHANNEL_IDS.forEach { legacyId ->
            if (manager.getNotificationChannel(legacyId) != null) {
                manager.deleteNotificationChannel(legacyId)
            }
        }
    }

    fun build(context: Context, state: TranslationNotificationState): Notification {
        val localized = AppLocaleManager.localizedContext(context)
        val contentIntent = PendingIntent.getActivity(
            localized,
            REQUEST_OPEN_DOWNLOADS,
            Intent(localized, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_OPEN_DOWNLOADS, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val active = state.phase == TranslationNotificationPhase.RUNNING
        val builder = NotificationCompat.Builder(localized, CHANNEL_ID)
            .setSmallIcon(
                if (active) {
                    android.R.drawable.stat_sys_download
                } else {
                    R.drawable.ic_stat_fukivo
                },
            )
            .setContentIntent(contentIntent)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

        when (state.phase) {
            TranslationNotificationPhase.RUNNING -> {
                val percent = state.percent.coerceIn(0, 100)
                val total = state.total.coerceAtLeast(0)
                val current = state.current.coerceIn(0, total)
                val progressText = if (total > 0) {
                    "%$percent ($current/$total)"
                } else {
                    "(%$percent)"
                }
                val text = buildList {
                    add(state.stage.ifBlank { localized.getString(R.string.notification_queue_processing) })
                    add(progressText)
                    if (state.chapterTitle.isNotBlank()) add(state.chapterTitle.trim())
                }.joinToString(" · ")
                val cancelIntent = PendingIntent.getService(
                    localized,
                    REQUEST_CANCEL,
                    Intent(localized, TranslationForegroundService::class.java)
                        .setAction(TranslationForegroundService.ACTION_CANCEL_ACTIVE),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                builder
                    .setContentTitle(localized.getString(R.string.notification_analysis_translation_title))
                    .setContentText(text)
                    .setOngoing(true)
                    .setAutoCancel(false)
                    .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                builder.setProgress(total, current, false)
                builder.addAction(0, localized.getString(R.string.capture_cancel), cancelIntent)
            }

            TranslationNotificationPhase.COMPLETED -> builder
                .setContentTitle(
                    state.completionTitle.ifBlank {
                        localized.getString(R.string.notification_translation_completed)
                    },
                )
                .setContentText(state.detail.ifBlank { localized.getString(R.string.notification_job_completed) })
                .setOngoing(false)
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setProgress(0, 0, false)
                .clearActions()

            TranslationNotificationPhase.CANCELLED -> builder
                .setContentTitle(localized.getString(R.string.notification_job_cancelled))
                .setContentText(state.detail.ifBlank { localized.getString(R.string.notification_job_cancelled) })
                .setOngoing(false)
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setProgress(0, 0, false)
                .clearActions()

            TranslationNotificationPhase.FAILED -> builder
                .setContentTitle(
                    if (state.errorMessage.isNotBlank()) {
                        localized.getString(R.string.notification_error, state.errorMessage)
                    } else {
                        localized.getString(R.string.notification_error_generic)
                    },
                )
                .setContentText(state.detail.ifBlank { localized.getString(R.string.notification_job_failed) })
                .setOngoing(false)
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setProgress(0, 0, false)
                .clearActions()
        }
        return builder.build()
    }
}
