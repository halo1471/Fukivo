package com.fukivo.app.data.download

import android.app.Notification
import android.app.NotificationManager

/**
 * Ön plan işi bittiğinde tek noktadan temizlik yapar: ön plan durumu ve aktif
 * bildirim kaldırılır, sonuç bildirimi bırakılır, kilitler bırakılır ve servis durur.
 * Her adım ayrı korunur; bir adım hata verse bile kaynaklar sızmaz.
 */
internal class ServiceTerminalCleanup(
    private val notificationManager: NotificationManager?,
    private val activeNotificationId: Int,
    private val resultNotificationId: Int,
    private val stopForeground: () -> Unit,
    private val releaseLocks: () -> Unit,
    private val stopSelf: () -> Unit,
) {
    var isFinished: Boolean = false
        private set

    fun finish(resultNotification: Notification?) {
        if (isFinished) return
        isFinished = true
        runCatching { stopForeground() }
        releaseLocks()
        runCatching { notificationManager?.cancel(activeNotificationId) }
        if (resultNotification != null) {
            runCatching { notificationManager?.notify(resultNotificationId, resultNotification) }
        }
        runCatching { stopSelf() }
    }
}
