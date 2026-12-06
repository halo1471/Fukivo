package com.example.panelceviri

import android.app.Application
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

        // Ag gunlugu tercihi uygulama acilisinda uygulanir; Ayarlar ekraninin
        // acilmis olmasina bagli degildir.
        applicationScope.launch {
            extensionSettingsStore.networkLogEnabled.collect { enabled ->
                NetworkLogStore.setEnabled(enabled)
            }
        }
    }
}
