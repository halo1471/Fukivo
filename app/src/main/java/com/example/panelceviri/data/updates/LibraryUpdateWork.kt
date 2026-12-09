package com.example.panelceviri.data.updates

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.panelceviri.data.settings.LibrarySettingsStore
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.first

enum class LibraryUpdateInterval(val value: String, val hours: Long?) {
    OFF("off", null),
    SIX("6", 6L),
    TWELVE("12", 12L),
    TWENTY_FOUR("24", 24L),
    ;

    companion object {
        fun fromValue(value: String?): LibraryUpdateInterval =
            entries.firstOrNull { it.value == value } ?: TWELVE
    }
}

@Singleton
class LibraryUpdateScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: LibrarySettingsStore,
) {

    suspend fun restore() {
        val interval = LibraryUpdateInterval.fromValue(settings.updateInterval.first())
        val wifiOnly = settings.updateWifiOnly.first()
        apply(interval, wifiOnly)
    }

    fun apply(interval: LibraryUpdateInterval, wifiOnly: Boolean) {
        val workManager = WorkManager.getInstance(context.applicationContext)
        if (interval == LibraryUpdateInterval.OFF || interval.hours == null) {
            workManager.cancelUniqueWork(UNIQUE_WORK_NAME)
            return
        }
        val request = buildLibraryUpdateWorkRequest(interval, wifiOnly) ?: return
        workManager.enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    suspend fun setInterval(interval: LibraryUpdateInterval) {
        settings.setUpdateInterval(interval.value)
        apply(interval, settings.updateWifiOnly.first())
    }

    suspend fun setWifiOnly(wifiOnly: Boolean) {
        settings.setUpdateWifiOnly(wifiOnly)
        apply(LibraryUpdateInterval.fromValue(settings.updateInterval.first()), wifiOnly)
    }

    companion object {
        const val UNIQUE_WORK_NAME = "library_update_checks"
    }
}

fun buildLibraryUpdateWorkRequest(
    interval: LibraryUpdateInterval,
    wifiOnly: Boolean,
): PeriodicWorkRequest? {
    val hours = interval.hours ?: return null
    val constraints = Constraints.Builder()
        .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
        .build()
    return PeriodicWorkRequestBuilder<LibraryUpdateWorker>(hours, TimeUnit.HOURS)
        .setConstraints(constraints)
        .build()
}

/** Takip edilen serileri arka planda denetler; cokme uretmez. */
class LibraryUpdateWorker(
    appContext: Context,
    workerParameters: WorkerParameters,
    private val runner: LibraryUpdateRunner,
) : CoroutineWorker(appContext, workerParameters) {

    override suspend fun doWork(): Result = try {
        runner.run()
        Result.success()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Throwable) {
        Result.success()
    }
}
