package com.fukivo.app

import android.app.Activity
import android.app.Application
import android.os.Bundle
import androidx.work.Configuration
import com.fukivo.app.data.download.DownloadCoordinator
import com.fukivo.app.data.download.ForegroundTracker
import com.fukivo.app.data.updates.LibraryUpdateScheduler
import com.fukivo.app.extension.ExtensionSettingsStore
import com.fukivo.app.extension.HostEnvironment
import com.fukivo.app.extension.store.ExtensionUpdateScheduler
import com.fukivo.app.extension.store.ExtensionUpdateWorkerFactory
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.components.SingletonComponent
import eu.kanade.tachiyomi.network.NetworkLogStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@HiltAndroidApp
class FukivoApplication : Application(), Configuration.Provider {

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(
                EntryPointAccessors.fromApplication(
                    applicationContext,
                    FukivoStartupEntryPoint::class.java,
                ).extensionUpdateWorkerFactory(),
            )
            .build()

    /** Uygulama omru boyunca yasayan arka plan kapsami. */
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        // Injekt/NetworkHelper setup must be cheap and synchronous; the WebView
        // user agent is resolved later on IO so cold start never waits for WebView.
        HostEnvironment.initialize(this)
        super.onCreate()
        registerActivityLifecycleCallbacks(foregroundCallbacks)

        // Everything below is created lazily on IO after the first splash frame.
        applicationScope.launch {
            FukivoStartupGate.awaitFirstFrame()
            val entryPoint = EntryPointAccessors.fromApplication(
                applicationContext,
                FukivoStartupEntryPoint::class.java,
            )
            launch {
                entryPoint.extensionSettingsStore().networkLogEnabled.collect { enabled ->
                    NetworkLogStore.setEnabled(enabled)
                }
            }
            launch {
                // Resolve WebView's real UA off the critical path; NetworkHelper
                // reads the volatile value dynamically.
                delay(500)
                HostEnvironment.warmUpUserAgent(applicationContext)
            }
            launch { entryPoint.extensionUpdateScheduler().restore() }
            launch { entryPoint.libraryUpdateScheduler().restore() }
            // DownloadCoordinator is never field-injected on the main thread.
            launch {
                runCatching { entryPoint.downloadCoordinator().recoverOnStartup() }
            }
        }
    }

    /** Foreground service kapisi icin uygulamanin on plan durumunu izler. */
    private val foregroundCallbacks = object : ActivityLifecycleCallbacks {
        override fun onActivityStarted(activity: Activity) = ForegroundTracker.activityStarted()

        override fun onActivityStopped(activity: Activity) = ForegroundTracker.activityStopped()

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

        override fun onActivityResumed(activity: Activity) = Unit

        override fun onActivityPaused(activity: Activity) = Unit

        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

        override fun onActivityDestroyed(activity: Activity) = Unit
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface FukivoStartupEntryPoint {
    fun extensionSettingsStore(): ExtensionSettingsStore

    fun extensionUpdateWorkerFactory(): ExtensionUpdateWorkerFactory

    fun extensionUpdateScheduler(): ExtensionUpdateScheduler

    fun libraryUpdateScheduler(): LibraryUpdateScheduler

    fun downloadCoordinator(): DownloadCoordinator
}
