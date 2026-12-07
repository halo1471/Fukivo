package com.example.panelceviri

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.example.panelceviri.data.download.ForegroundTracker
import com.example.panelceviri.extension.ExtensionSettingsStore
import com.example.panelceviri.extension.HostEnvironment
import dagger.hilt.android.HiltAndroidApp
import eu.kanade.tachiyomi.network.NetworkLogStore
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@HiltAndroidApp
class PanelCeviriApplication : Application() {

    @Inject
    lateinit var extensionSettingsStore: ExtensionSettingsStore

    /** Uygulama omru boyunca yasayan arka plan kapsami. */
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        HostEnvironment.initialize(this)
        registerActivityLifecycleCallbacks(foregroundCallbacks)

        // Ag gunlugu tercihi uygulama acilisinda uygulanir; Ayarlar ekraninin
        // acilmis olmasina bagli degildir.
        applicationScope.launch {
            extensionSettingsStore.networkLogEnabled.collect { enabled ->
                NetworkLogStore.setEnabled(enabled)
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
