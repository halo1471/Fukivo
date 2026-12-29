package com.fukivo.app.data.download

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
import com.fukivo.app.domain.download.DownloadPhase
import com.fukivo.app.domain.download.DownloadState
import com.fukivo.app.ui.locale.AppLocaleManager

/** İndirme ön plan bildirimi ve sonuç bildirimi üretir. */
object DownloadNotificationFactory {
    // Android eski kanalın önem/ses/görünürlük ayarlarını önbellekte tutar.
    const val CHANNEL_ID = "chapter_downloads_v3"
    val LEGACY_CHANNEL_IDS = listOf("chapter_downloads_v2", "chapter_downloads")
    const val NOTIFICATION_ID = 4101
    const val RESULT_NOTIFICATION_ID = 4104
    private const val REQUEST_CANCEL = 4102
    private const val REQUEST_OPEN_DOWNLOADS = 4103
    private const val ACTION_CANCEL = "com.fukivo.app.action.CANCEL_DOWNLOAD"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val localized = AppLocaleManager.localizedContext(context)
        val manager = localized.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            localized.getString(R.string.capture_download_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = localized.getString(R.string.capture_download_channel_description)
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

    fun build(context: Context, state: DownloadState): Notification {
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
        val running = state.phase == DownloadPhase.IDLE || state.isActive
        val builder = NotificationCompat.Builder(localized, CHANNEL_ID)
            .setSmallIcon(
                if (running) {
                    android.R.drawable.stat_sys_download
                } else {
                    android.R.drawable.stat_sys_download_done
                },
            )
            .setContentIntent(contentIntent)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

        if (running) {
            val done = (state.completed + state.failed).coerceIn(0, state.total.coerceAtLeast(0))
            val percent = state.progressPercent
            val chapter = state.chapterName.ifBlank {
                localized.getString(R.string.notification_chapter_fallback)
            }
            val text = when {
                state.total > 0 -> "$chapter · %$percent ($done/${state.total})"
                else -> localized.getString(R.string.notification_preparing)
            }
            val cancelIntent = PendingIntent.getService(
                localized,
                REQUEST_CANCEL,
                Intent(localized, ChapterDownloadService::class.java).setAction(ACTION_CANCEL),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder
                .setContentTitle(localized.getString(R.string.capture_download_notification_title))
                .setContentText(text)
                .setOngoing(true)
                .setAutoCancel(false)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .addAction(0, localized.getString(R.string.capture_cancel), cancelIntent)
            builder.setProgress(
                state.total.coerceAtLeast(0),
                done.coerceIn(0, state.total.coerceAtLeast(0)),
                false,
            )
            return builder.build()
        }

        val chapter = state.chapterName.ifBlank {
            localized.getString(R.string.notification_chapter_fallback)
        }
        val title: String
        val text: String
        when (state.phase) {
            DownloadPhase.DONE -> {
                title = localized.getString(R.string.notification_download_completed)
                text = if (state.total > 0) {
                    localized.getString(R.string.notification_pages_count, chapter, state.total)
                } else {
                    chapter
                }
            }

            DownloadPhase.PARTIAL -> {
                title = localized.getString(R.string.notification_download_completed)
                text = localized.getString(R.string.notification_partial_pages, state.failed, chapter)
            }

            DownloadPhase.FAILED -> {
                val reason = state.message?.takeIf { it.isNotBlank() }
                    ?: localized.getString(R.string.notification_download_failed)
                title = localized.getString(R.string.notification_error, reason)
                text = chapter
            }

            DownloadPhase.CANCELLED -> {
                title = localized.getString(R.string.notification_job_cancelled)
                text = chapter
            }

            else -> {
                title = localized.getString(R.string.notification_download_completed)
                text = chapter
            }
        }
        return builder
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(false)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setProgress(0, 0, false)
            .clearActions()
            .build()
    }
}
