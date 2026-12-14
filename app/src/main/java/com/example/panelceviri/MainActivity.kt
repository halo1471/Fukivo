package com.example.panelceviri

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.panelceviri.data.settings.ThemePreferencesStore
import com.example.panelceviri.domain.theme.ThemePreferences
import com.example.panelceviri.domain.theme.resolvesToDark
import com.example.panelceviri.ui.PanelCeviriApp
import com.example.panelceviri.ui.navigation.PanelCeviriDestination
import com.example.panelceviri.ui.reader.ReaderVolumeKeyBridge
import com.example.panelceviri.ui.theme.PanelCeviriTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var themePreferencesStore: ThemePreferencesStore

    private var requestedRoute by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        requestedRoute = routeFromIntent(intent)
        requestNotificationPermission()
        setContent {
            val themePreferences by themePreferencesStore.preferences
                .collectAsStateWithLifecycle(initialValue = ThemePreferences.DEFAULTS)
            val darkTheme = themePreferences.resolvesToDark(isSystemInDarkTheme())
            val view = LocalView.current
            // Sistem çubuğu kontrastını çözülen temaya göre ayarla.
            SideEffect {
                val controller = WindowInsetsControllerCompat(window, view)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
            PanelCeviriTheme(preferences = themePreferences) {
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

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (event != null && dispatchReaderVolumeKey(keyCode, event, actionDown = true)) {
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if (event != null && dispatchReaderVolumeKey(keyCode, event, actionDown = false)) {
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    private fun dispatchReaderVolumeKey(keyCode: Int, event: KeyEvent, actionDown: Boolean): Boolean {
        val isVolumeUp = when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> true
            KeyEvent.KEYCODE_VOLUME_DOWN -> false
            else -> return false
        }
        return ReaderVolumeKeyBridge.dispatch(isVolumeUp, actionDown, event.repeatCount)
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

        intent?.getBooleanExtra(EXTRA_OPEN_DOWNLOADS, false) == true ->
            PanelCeviriDestination.DOWNLOADS.route

        else -> null
    }

    companion object {
        const val EXTRA_OPEN_EXTENSION_UPDATES = "open_extension_updates"
        const val EXTRA_OPEN_LIBRARY_UPDATES = "open_library_updates"
        const val EXTRA_OPEN_DOWNLOADS = "open_downloads"
        private const val NOTIFICATION_REQUEST = 1001
    }
}
