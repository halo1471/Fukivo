package com.example.panelceviri.ui

import android.net.Uri
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.panelceviri.ui.capture.CaptureScreen
import com.example.panelceviri.ui.extensions.ExtensionStoreScreen
import com.example.panelceviri.ui.extensions.ExtensionsScreen
import com.example.panelceviri.ui.library.LibraryScreen
import com.example.panelceviri.ui.mangadetail.MangaDetailScreen
import com.example.panelceviri.ui.navigation.PanelCeviriDestination
import com.example.panelceviri.ui.reader.ReaderScreen
import com.example.panelceviri.ui.reader.ReaderTarget
import com.example.panelceviri.ui.reader.StreamChapterHandoff
import com.example.panelceviri.ui.settings.SettingsScreen
import com.example.panelceviri.ui.sourcebrowse.SourceBrowseScreen
import com.example.panelceviri.ui.sources.SourcesScreen

@Composable
fun PanelCeviriApp() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val isReader = currentRoute == PanelCeviriDestination.READER.route
    val isSourceBrowse = currentRoute == PanelCeviriDestination.SOURCE_BROWSE.route
    val isMangaDetail = currentRoute == PanelCeviriDestination.MANGA_DETAIL.route

    Scaffold(
        bottomBar = {
            if (!isReader && !isSourceBrowse && !isMangaDetail) {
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
                        navController.navigate("source_browse/${source.id}")
                    },
                )
            }
            composable(
                route = PanelCeviriDestination.SOURCE_BROWSE.route,
                arguments = listOf(
                    navArgument("sourceId") { type = NavType.LongType },
                ),
            ) { backStackEntry ->
                val sourceId = backStackEntry.arguments?.getLong("sourceId") ?: 0L
                SourceBrowseScreen(
                    onBack = { navController.popBackStack() },
                    onOpenManga = { card ->
                        val encodedUrl = Uri.encode(card.url)
                        val encodedTitle = Uri.encode(card.title)
                        val encodedThumbnail = Uri.encode(card.thumbnailUrl.orEmpty())
                        navController.navigate(
                            "manga_detail/$sourceId" +
                                "?mangaUrl=$encodedUrl" +
                                "&title=$encodedTitle" +
                                "&thumbnailUrl=$encodedThumbnail",
                        )
                    },
                )
            }
            composable(
                route = PanelCeviriDestination.MANGA_DETAIL.route,
                arguments = listOf(
                    navArgument("sourceId") { type = NavType.LongType },
                    navArgument("mangaUrl") {
                        type = NavType.StringType
                        defaultValue = ""
                    },
                    navArgument("title") {
                        type = NavType.StringType
                        defaultValue = ""
                    },
                    navArgument("thumbnailUrl") {
                        type = NavType.StringType
                        defaultValue = ""
                    },
                ),
            ) {
                MangaDetailScreen(
                    onBack = { navController.popBackStack() },
                    onOpenReader = { chapterId -> navController.navigate("reader/$chapterId") },
                    onOpenStream = { request ->
                        val token = StreamChapterHandoff.put(request)
                        navController.navigate(
                            PanelCeviriDestination.STREAM_READER.route.replace("{token}", token),
                        )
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
            composable(
                route = PanelCeviriDestination.STREAM_READER.route,
                arguments = listOf(
                    navArgument("token") { type = NavType.StringType },
                ),
            ) { backStackEntry ->
                val token = backStackEntry.arguments?.getString("token").orEmpty()
                val request = StreamChapterHandoff.get(token)
                ReaderScreen(
                    target = if (request == null) {
                        ReaderTarget.SessionExpired
                    } else {
                        ReaderTarget.Stream(request)
                    },
                    onBack = { navController.popBackStack() },
                    onOpenChapter = { id -> navController.navigate("reader/$id") },
                )
            }
        }
    }
}
