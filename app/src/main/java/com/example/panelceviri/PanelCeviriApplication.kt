package com.example.panelceviri

import android.app.Activity
import android.app.Application
import android.os.Bundle
import androidx.work.Configuration
import com.example.panelceviri.data.download.DownloadCoordinator
import com.example.panelceviri.data.download.ForegroundTracker
import com.example.panelceviri.data.updates.LibraryUpdateScheduler
import com.example.panelceviri.extension.ExtensionSettingsStore
import com.example.panelceviri.extension.HostEnvironment
import com.example.panelceviri.extension.store.ExtensionUpdateScheduler
import com.example.panelceviri.extension.store.ExtensionUpdateWorkerFactory
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.components.SingletonComponent
import eu.kanade.tachiyomi.network.NetworkLogStore
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@HiltAndroidApp
class PanelCeviriApplication : Application(), Configuration.Provider {

    @Inject
    lateinit var extensionSettingsStore: ExtensionSettingsStore

    @Inject
    lateinit var extensionUpdateWorkerFactory: ExtensionUpdateWorkerFactory

    @Inject
    lateinit var extensionUpdateScheduler: ExtensionUpdateScheduler

    @Inject
    lateinit var libraryUpdateScheduler: LibraryUpdateScheduler

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(extensionUpdateWorkerFactory)
            .build()

    /** Uygulama omru boyunca yasayan arka plan kapsami. */
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        // Hilt injection happens in super.onCreate; extension/network injectables
        // require HostEnvironment before that. WorkManager doesn't need an Activity.
        HostEnvironment.initialize(this)
        super.onCreate()
        registerActivityLifecycleCallbacks(foregroundCallbacks)

        // Ag gunlugu tercihi uygulama acilisinda uygulanir; Ayarlar ekraninin
        // acilmis olmasina bagli degildir.
        applicationScope.launch {
            extensionSettingsStore.networkLogEnabled.collect { enabled ->
                NetworkLogStore.setEnabled(enabled)
            }
        }
        applicationScope.launch { extensionUpdateScheduler.restore() }
        applicationScope.launch { libraryUpdateScheduler.restore() }
        // DownloadCoordinator ana thread'de field injection ile kurulmaz;
        // IO kapsamında EntryPoint üzerinden lazy yaratılıp kurtarılır.
        applicationScope.launch {
            runCatching {
                EntryPointAccessors.fromApplication(
                    applicationContext,
                    DownloadCoordinatorEntryPoint::class.java,
                ).downloadCoordinator().recoverOnStartup()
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
interface DownloadCoordinatorEntryPoint {
    fun downloadCoordinator(): DownloadCoordinator
}
