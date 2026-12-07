package com.example.panelceviri.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.panelceviri.extension.HostEnvironment
import com.example.panelceviri.extension.web.HostWebViewActivity
import com.example.panelceviri.ui.capture.CaptureScreen
import com.example.panelceviri.ui.extensions.ExtensionStoreScreen
import com.example.panelceviri.ui.extensions.ExtensionsScreen
import com.example.panelceviri.ui.library.LibraryScreen
import com.example.panelceviri.ui.navigation.PanelCeviriDestination
import com.example.panelceviri.ui.reader.ReaderScreen
import com.example.panelceviri.ui.settings.SettingsScreen
import com.example.panelceviri.ui.sources.SourcesScreen
import eu.kanade.tachiyomi.source.online.HttpSource

@Composable
fun PanelCeviriApp() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val isReader = currentRoute == PanelCeviriDestination.READER.route
    val context = LocalContext.current

    Scaffold(
        bottomBar = {
            if (!isReader) {
                NavigationBar {
                    PanelCeviriDestination.entries
                        .filter { it.isBottomBarItem }
                        .forEach { destination ->
                            NavigationBarItem(
                                selected = currentRoute == destination.route,
                                onClick = {
                                    navController.navigate(destination.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = destination.icon,
                                        contentDescription = null,
                                    )
                                },
                                label = {
                                    Text(text = stringResource(destination.labelRes))
                                },
                            )
                        }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = PanelCeviriDestination.LIBRARY.route,
            // Okuyucu tam ekran çalışır; dış Scaffold boşluğu uygulanmaz.
            modifier = if (isReader) Modifier else Modifier.padding(innerPadding),
        ) {
            composable(PanelCeviriDestination.LIBRARY.route) {
                LibraryScreen(
                    onOpenChapter = { chapterId ->
                        navController.navigate("reader/$chapterId")
                    },
                )
            }
            composable(PanelCeviriDestination.SOURCES.route) {
                SourcesScreen(
                    onOpenSource = { source ->
                        // Faz C'de kaynak tarama ekranina yonlenecek; simdilik
                        // kaynagin sitesi mevcut tarayici WebView'inde acilir.
                        val baseUrl = (source as? HttpSource)?.baseUrl
                        if (baseUrl != null) {
                            context.startActivity(
                                android.content.Intent(context, HostWebViewActivity::class.java).apply {
                                    putExtra(HostWebViewActivity.EXTRA_URL, baseUrl)
                                    putExtra(
                                        HostWebViewActivity.EXTRA_USER_AGENT,
                                        HostEnvironment.networkHelper.defaultUserAgentProvider(),
                                    )
                                },
                            )
                        }
                    },
                )
            }
            composable(PanelCeviriDestination.CAPTURE.route) {
                CaptureScreen(
                    onOpenLibrary = {
                        navController.navigate(PanelCeviriDestination.LIBRARY.route) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                )
            }
            composable(PanelCeviriDestination.SETTINGS.route) {
                SettingsScreen(
                    onOpenExtensions = {
                        navController.navigate(PanelCeviriDestination.EXTENSIONS.route)
                    },
                    onOpenExtensionStore = {
                        navController.navigate(PanelCeviriDestination.EXTENSION_STORE.route)
                    },
                )
            }
            composable(PanelCeviriDestination.EXTENSIONS.route) {
                ExtensionsScreen(
                    onBack = { navController.popBackStack() },
                    onOpenStore = {
                        navController.navigate(PanelCeviriDestination.EXTENSION_STORE.route)
                    },
                )
            }
            composable(PanelCeviriDestination.EXTENSION_STORE.route) {
                ExtensionStoreScreen(
                    onBack = { navController.popBackStack() },
                )
            }
            composable(
                route = PanelCeviriDestination.READER.route,
                arguments = listOf(
                    navArgument("chapterId") { type = NavType.LongType },
                ),
            ) { backStackEntry ->
                val chapterId = backStackEntry.arguments?.getLong("chapterId") ?: 0L
                ReaderScreen(
                    chapterId = chapterId,
                    onBack = { navController.popBackStack() },
                    onOpenChapter = { id -> navController.navigate("reader/$id") },
                )
            }
        }
    }
}
