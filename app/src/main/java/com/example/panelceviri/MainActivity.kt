package com.example.panelceviri

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.panelceviri.ui.PanelCeviriApp
import com.example.panelceviri.ui.navigation.PanelCeviriDestination
import com.example.panelceviri.ui.theme.PanelCeviriTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private var requestedRoute by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        requestedRoute = routeFromIntent(intent)
        requestNotificationPermission()
        setContent {
            PanelCeviriTheme {
                PanelCeviriApp(
                    requestedRoute = requestedRoute,
                    onRequestedRouteConsumed = { requestedRoute = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val route = routeFromIntent(intent)
        if (route != null) requestedRoute = route
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), NOTIFICATION_REQUEST)
        }
    }

    private fun routeFromIntent(intent: Intent?): String? = when {
        intent?.getBooleanExtra(EXTRA_OPEN_EXTENSION_UPDATES, false) == true ->
            PanelCeviriDestination.EXTENSIONS.route

        intent?.getBooleanExtra(EXTRA_OPEN_LIBRARY_UPDATES, false) == true ->
            "history?tab=updates"

        else -> null
    }

    companion object {
        const val EXTRA_OPEN_EXTENSION_UPDATES = "open_extension_updates"
        const val EXTRA_OPEN_LIBRARY_UPDATES = "open_library_updates"
        private const val NOTIFICATION_REQUEST = 1001
    }
}
