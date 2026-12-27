package com.fukivo.app.extension.store

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import com.fukivo.app.MainActivity
import com.fukivo.app.data.updates.LibraryUpdateRunner
import com.fukivo.app.data.updates.LibraryUpdateWorker
import com.fukivo.app.extension.ExtensionSettingsStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.first

enum class ExtensionUpdateInterval(val value: String, val hours: Long?) {
    OFF("off", null),
    SIX("6", 6L),
    TWELVE("12", 12L),
    TWENTY_FOUR("24", 24L),
    ;

    companion object {
        fun fromValue(value: String?): ExtensionUpdateInterval =
            entries.firstOrNull { it.value == value } ?: OFF
    }
}

@Singleton
class ExtensionUpdateScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: ExtensionSettingsStore,
) {
    suspend fun restore() {
        val interval = ExtensionUpdateInterval.fromValue(settings.extensionUpdateInterval.first())
        val wifiOnly = settings.extensionUpdateWifiOnly.first()
        apply(interval, wifiOnly)
    }

    fun apply(interval: ExtensionUpdateInterval, wifiOnly: Boolean) {
        val workManager = WorkManager.getInstance(context.applicationContext)
        if (interval == ExtensionUpdateInterval.OFF || interval.hours == null) {
            workManager.cancelUniqueWork(UNIQUE_WORK_NAME)
            return
        }

        val request = buildExtensionUpdateWorkRequest(interval, wifiOnly) ?: return
        workManager.enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    suspend fun setInterval(interval: ExtensionUpdateInterval) {
        settings.setExtensionUpdateInterval(interval.value)
        val wifiOnly = settings.extensionUpdateWifiOnly.first()
        apply(interval, wifiOnly)
    }

    suspend fun setWifiOnly(wifiOnly: Boolean) {
        settings.setExtensionUpdateWifiOnly(wifiOnly)
        val interval = ExtensionUpdateInterval.fromValue(settings.extensionUpdateInterval.first())
        apply(interval, wifiOnly)
    }

    companion object {
        const val UNIQUE_WORK_NAME = "extension_update_checks"
    }
}

fun buildExtensionUpdateWorkRequest(
    interval: ExtensionUpdateInterval,
    wifiOnly: Boolean,
): PeriodicWorkRequest? {
    val hours = interval.hours ?: return null
    val constraints = Constraints.Builder()
        .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
        .build()
    return PeriodicWorkRequestBuilder<ExtensionUpdateWorker>(hours, TimeUnit.HOURS)
        .setConstraints(constraints)
        .build()
}

class ExtensionUpdateWorker(
    appContext: Context,
    workerParameters: WorkerParameters,
    private val checker: ExtensionUpdateChecker,
) : CoroutineWorker(appContext, workerParameters) {

    override suspend fun doWork(): Result = try {
        val updates = checker.checkForUpdates().getOrElse { return Result.success() }
        if (updates.isNotEmpty()) ExtensionUpdateNotification.post(applicationContext, updates.size)
        Result.success()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Throwable) {
        // Periodic checking must not crash background process when notification/update check fails.
        Result.success()
    }
}

class ExtensionUpdateWorkerFactory @Inject constructor(
    private val checker: ExtensionUpdateChecker,
    private val libraryUpdateRunner: LibraryUpdateRunner,
) : WorkerFactory() {

    override fun createWorker(
        appContext: Context,
        workerClassName: String,
        workerParameters: WorkerParameters,
    ): ListenableWorker? = when (workerClassName) {
        ExtensionUpdateWorker::class.java.name ->
            ExtensionUpdateWorker(appContext, workerParameters, checker)

        LibraryUpdateWorker::class.java.name ->
            LibraryUpdateWorker(appContext, workerParameters, libraryUpdateRunner)

        else -> null
    }
}

object ExtensionUpdateNotification {
    private const val CHANNEL_ID = "extension_updates"
    private const val NOTIFICATION_ID = 4301

    fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return true
    }

    fun post(context: Context, updateCount: Int) {
        if (updateCount <= 0 || !canPostNotifications(context)) return
        try {
            val appContext = context.applicationContext
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val notificationManager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                notificationManager.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "Eklenti güncellemeleri", NotificationManager.IMPORTANCE_DEFAULT).apply {
                        description = "Kurulu eklentiler için yeni sürüm kontrolü"
                        lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    },
                )
            }

            val intent = Intent(appContext, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_OPEN_EXTENSION_UPDATES, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            val pendingIntent = PendingIntent.getActivity(
                appContext,
                NOTIFICATION_ID,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle("$updateCount eklenti güncellemesi mevcut")
                .setContentText("Dokunarak güncellemeleri görün.")
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .build()

            val notificationManager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // Android 13+ notification permission denied; never crash update checks.
        } catch (_: Throwable) {
            // Notification failure must not block update checking.
        }
    }
}
