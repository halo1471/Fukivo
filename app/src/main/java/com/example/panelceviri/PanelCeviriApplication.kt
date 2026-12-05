package com.example.panelceviri

import android.app.Application
import com.example.panelceviri.extension.HostEnvironment
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class PanelCeviriApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        HostEnvironment.initialize(this)
    }
}
