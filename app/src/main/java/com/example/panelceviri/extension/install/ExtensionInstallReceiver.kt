package com.example.panelceviri.extension.install

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.panelceviri.extension.ExtensionRefreshBus

/** Uzanti paketleri degistiginde listeyi yeniler. */
class ExtensionInstallReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_PACKAGE_ADDED,
            Intent.ACTION_PACKAGE_REMOVED,
            Intent.ACTION_PACKAGE_REPLACED,
            -> ExtensionRefreshBus.notifyChanged()
        }
    }
}
