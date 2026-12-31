package com.fukivo.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fukivo.app.data.settings.ThemePreferencesStore
import com.fukivo.app.domain.settings.AppLanguage
import com.fukivo.app.domain.theme.ThemePreferences
import com.fukivo.app.domain.theme.resolvesToDark
import com.fukivo.app.ui.FukivoApp
import com.fukivo.app.ui.locale.AppLocaleManager
import com.fukivo.app.ui.navigation.FukivoDestination
import com.fukivo.app.ui.reader.ReaderVolumeKeyBridge
import com.fukivo.app.ui.splash.FukivoSplashOverlay
import com.fukivo.app.ui.theme.FukivoTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var themePreferencesStore: ThemePreferencesStore

    private var requestedRoute by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                splashScreen.setOnExitAnimationListener { view -> view.remove() }
            }
        }
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        requestedRoute = routeFromIntent(intent)
        requestNotificationPermission()
        setContent {
            val themePreferences by themePreferencesStore.preferences
                .collectAsStateWithLifecycle(initialValue = ThemePreferences.DEFAULTS)
            val appLanguage by themePreferencesStore.appLanguage
                .collectAsStateWithLifecycle(initialValue = AppLanguage.SYSTEM)
            val baseContext = LocalContext.current
            val localizedContext = remember(appLanguage, baseContext) {
                AppLocaleManager.localizedContext(baseContext, appLanguage)
            }
            val darkTheme = themePreferences.resolvesToDark(isSystemInDarkTheme())
            val view = LocalView.current
            // Sistem çubuğu kontrastını çözülen temaya göre ayarla.
            SideEffect {
                AppLocaleManager.update(appLanguage)
                val controller = WindowInsetsControllerCompat(window, view)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
            val localizedConfiguration = localizedContext.resources.configuration
            CompositionLocalProvider(
                LocalContext provides localizedContext,
                LocalConfiguration provides localizedConfiguration,
                LocalLayoutDirection provides if (
                    localizedConfiguration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL
                ) LayoutDirection.Rtl else LayoutDirection.Ltr,
            ) {
                FukivoTheme(preferences = themePreferences) {
                    var contentReady by rememberSaveable { mutableStateOf(false) }
                    LaunchedEffect(Unit) {
                        withFrameNanos { }
                        FukivoStartupGate.firstFrameRendered()
                        contentReady = true
                    }
                    Box(modifier = Modifier.fillMaxSize()) {
                        if (contentReady) {
                            FukivoApp(
                                requestedRoute = requestedRoute,
                                onRequestedRouteConsumed = { requestedRoute = null },
                                themePreferences = themePreferences,
                            )
                        }
                        FukivoSplashOverlay()
                    }
                }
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
            FukivoDestination.EXTENSIONS.route

        intent?.getBooleanExtra(EXTRA_OPEN_LIBRARY_UPDATES, false) == true ->
            "history?tab=updates"

        intent?.getBooleanExtra(EXTRA_OPEN_DOWNLOADS, false) == true ->
            FukivoDestination.DOWNLOADS.route

        else -> null
    }

    companion object {
        const val EXTRA_OPEN_EXTENSION_UPDATES = "open_extension_updates"
        const val EXTRA_OPEN_LIBRARY_UPDATES = "open_library_updates"
        const val EXTRA_OPEN_DOWNLOADS = "open_downloads"
        private const val NOTIFICATION_REQUEST = 1001
    }
}
