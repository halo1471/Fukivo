package com.example.panelceviri.ui

import android.net.Uri
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.panelceviri.ui.capture.CaptureScreen
import com.example.panelceviri.ui.downloads.DownloadsScreen
import com.example.panelceviri.ui.extensions.ExtensionStoreScreen
import com.example.panelceviri.ui.extensions.ExtensionUpdateViewModel
import com.example.panelceviri.ui.extensions.ExtensionsScreen
import com.example.panelceviri.ui.history.HistoryScreen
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
fun PanelCeviriApp(
    requestedRoute: String? = null,
    onRequestedRouteConsumed: () -> Unit = {},
) {
    val navController = rememberNavController()
    val extensionUpdateViewModel = hiltViewModel<ExtensionUpdateViewModel>()
    val pendingExtensionUpdates by extensionUpdateViewModel.pendingUpdates.collectAsStateWithLifecycle()
    val pendingExtensionUpdateCount = pendingExtensionUpdates.size
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val isReader = currentRoute == PanelCeviriDestination.READER.route
    val isSourceBrowse = currentRoute == PanelCeviriDestination.SOURCE_BROWSE.route
    val isMangaDetail = currentRoute == PanelCeviriDestination.MANGA_DETAIL.route

    LaunchedEffect(requestedRoute) {
        val route = requestedRoute ?: return@LaunchedEffect
        navController.navigate(route) {
            launchSingleTop = true
        }
        onRequestedRouteConsumed()
    }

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
                                    navController.navigate(
                                        destination.bottomBarRoute ?: destination.route,
                                    ) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    NavigationIconWithUpdateBadge(
                                        icon = destination.icon,
                                        badgeCount = if (destination == PanelCeviriDestination.SETTINGS ||
                                            destination == PanelCeviriDestination.EXTENSIONS
                                        ) {
                                            pendingExtensionUpdateCount
                                        } else {
                                            0
                                        },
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
                    onOpenDownloads = {
                        navController.navigate(PanelCeviriDestination.DOWNLOADS.route) {
                            launchSingleTop = true
                        }
                    },
                    onOpenChapter = { chapterId ->
                        navController.navigate("reader/$chapterId")
                    },
                    onOpenTrackedManga = { card ->
                        val encodedUrl = Uri.encode(card.manga.mangaUrl)
                        val encodedTitle = Uri.encode(card.manga.title)
                        val encodedThumbnail = Uri.encode(card.manga.coverUrl.orEmpty())
                        navController.navigate(
                            "manga_detail/${card.manga.sourceRuntimeId}" +
                                "?mangaUrl=$encodedUrl" +
                                "&title=$encodedTitle" +
                                "&thumbnailUrl=$encodedThumbnail",
                        )
                    },
                )
            }
            composable(
                route = PanelCeviriDestination.HISTORY.route,
                arguments = listOf(
                    navArgument("tab") {
                        type = NavType.StringType
                        defaultValue = "history"
                    },
                ),
            ) { backStackEntry ->
                val tab = backStackEntry.arguments?.getString("tab") ?: "history"
                HistoryScreen(
                    initialTab = tab,
                    onOpenLocal = { chapterId -> navController.navigate("reader/$chapterId") },
                    onOpenStream = { request ->
                        val token = StreamChapterHandoff.put(request)
                        navController.navigate(
                            PanelCeviriDestination.STREAM_READER.route.replace("{token}", token),
                        )
                    },
                    onOpenManga = { update ->
                        val encodedUrl = Uri.encode(update.manga.mangaUrl)
                        val encodedTitle = Uri.encode(update.manga.title)
                        val encodedThumbnail = Uri.encode(update.manga.coverUrl.orEmpty())
                        navController.navigate(
                            "manga_detail/${update.manga.sourceRuntimeId}" +
                                "?mangaUrl=$encodedUrl" +
                                "&title=$encodedTitle" +
                                "&thumbnailUrl=$encodedThumbnail",
                        )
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
                    onOpenDownloads = {
                        navController.navigate(PanelCeviriDestination.DOWNLOADS.route) {
                            launchSingleTop = true
                        }
                    },
                )
            }
            composable(PanelCeviriDestination.DOWNLOADS.route) {
                DownloadsScreen()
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

@Composable
private fun NavigationIconWithUpdateBadge(icon: ImageVector, badgeCount: Int) {
    if (badgeCount > 0) {
        BadgedBox(badge = { Badge { Text(badgeCount.toString()) } }) {
            Icon(imageVector = icon, contentDescription = null)
        }
    } else {
        Icon(imageVector = icon, contentDescription = null)
    }
}
