package com.example.panelceviri.ui

import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.panelceviri.R
import com.example.panelceviri.domain.navigation.BottomBarSlot
import com.example.panelceviri.domain.navigation.MainTab
import com.example.panelceviri.domain.navigation.bottomBarBadgeFor
import com.example.panelceviri.domain.navigation.resolveBottomBarLayout
import com.example.panelceviri.ui.capture.CaptureScreen
import com.example.panelceviri.ui.downloads.DownloadsScreen
import com.example.panelceviri.ui.downloads.DownloadsViewModel
import com.example.panelceviri.ui.extensions.ExtensionStoreScreen
import com.example.panelceviri.ui.extensions.ExtensionUpdateViewModel
import com.example.panelceviri.ui.extensions.ExtensionsScreen
import com.example.panelceviri.ui.history.HistoryScreen
import com.example.panelceviri.ui.library.LibraryScreen
import com.example.panelceviri.ui.mangadetail.MangaDetailScreen
import com.example.panelceviri.ui.navigation.MainTabIcon
import com.example.panelceviri.ui.navigation.NavigationSettingsViewModel
import com.example.panelceviri.ui.navigation.PanelCeviriDestination
import com.example.panelceviri.ui.reader.PageBubbleEditorScreen
import com.example.panelceviri.ui.reader.ReaderScreen
import com.example.panelceviri.ui.reader.ReaderTarget
import com.example.panelceviri.ui.reader.StreamChapterHandoff
import com.example.panelceviri.ui.settings.NavigationSettingsScreen
import com.example.panelceviri.ui.settings.SettingsScreen
import com.example.panelceviri.ui.sourcebrowse.SourceBrowseScreen
import com.example.panelceviri.ui.sources.SourcesScreen
import com.example.panelceviri.ui.translation.TranslationEngineEditorScreen
import com.example.panelceviri.ui.translation.TranslationEnginesScreen
import com.example.panelceviri.ui.translation.TranslationWebViewHost

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PanelCeviriApp(
    requestedRoute: String? = null,
    onRequestedRouteConsumed: () -> Unit = {},
) {
    val navController = rememberNavController()
    val extensionUpdateViewModel = hiltViewModel<ExtensionUpdateViewModel>()
    val pendingExtensionUpdates by extensionUpdateViewModel.pendingUpdates.collectAsStateWithLifecycle()
    val pendingExtensionUpdateCount = pendingExtensionUpdates.size
    val navigationSettingsViewModel = hiltViewModel<NavigationSettingsViewModel>()
    val navigationSettings by navigationSettingsViewModel.uiState.collectAsStateWithLifecycle()
    val downloadsViewModel = hiltViewModel<DownloadsViewModel>()
    val downloadsState by downloadsViewModel.uiState.collectAsStateWithLifecycle()
    var showMoreSheet by remember { mutableStateOf(false) }
    var startRedirectHandled by remember { mutableStateOf(false) }
    val badges = mapOf(
        MainTab.DOWNLOADS to downloadsState.badgeCount,
        MainTab.SETTINGS to pendingExtensionUpdateCount,
    )
    val bottomBarLayout = resolveBottomBarLayout(navigationSettings.preferences)
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val currentMainTab = PanelCeviriDestination.entries
        .firstOrNull { it.route == currentRoute }?.mainTab
    val isReader = currentRoute == PanelCeviriDestination.READER.route
    val isBubbleEditor = currentRoute == PanelCeviriDestination.BUBBLE_EDITOR.route
    val isSourceBrowse = currentRoute == PanelCeviriDestination.SOURCE_BROWSE.route
    val isMangaDetail = currentRoute == PanelCeviriDestination.MANGA_DETAIL.route

    fun navigateToTab(tab: MainTab) {
        val destination = PanelCeviriDestination.entries.first { it.mainTab == tab }
        navController.navigate(destination.bottomBarRoute ?: destination.route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    LaunchedEffect(requestedRoute) {
        val route = requestedRoute ?: return@LaunchedEffect
        navController.navigate(route) {
            launchSingleTop = true
        }
        onRequestedRouteConsumed()
    }

    // Kitaplık gizliyse açılışta ilk görünür sekmeye geç (yalnızca başlangıçta bir kez).
    LaunchedEffect(navigationSettings.isLoaded, bottomBarLayout) {
        if (!navigationSettings.isLoaded || startRedirectHandled) return@LaunchedEffect
        startRedirectHandled = true
        val firstTab = bottomBarLayout.directTabs.firstOrNull() ?: MainTab.LIBRARY
        if (firstTab != MainTab.LIBRARY && currentRoute == PanelCeviriDestination.LIBRARY.route) {
            val destination = PanelCeviriDestination.entries.first { it.mainTab == firstTab }
            navController.navigate(destination.bottomBarRoute ?: destination.route) {
                popUpTo(PanelCeviriDestination.LIBRARY.route) { inclusive = true }
                launchSingleTop = true
            }
        }
    }

    Scaffold(
        bottomBar = {
            if (!isReader && !isBubbleEditor && !isSourceBrowse && !isMangaDetail) {
                val navColors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    tonalElevation = 0.dp,
                ) {
                    bottomBarLayout.slots.forEach { slot ->
                        when (slot) {
                            is BottomBarSlot.Tab -> {
                                val destination = PanelCeviriDestination.entries
                                    .first { it.mainTab == slot.tab }
                                NavigationBarItem(
                                    selected = currentMainTab == slot.tab,
                                    onClick = { navigateToTab(slot.tab) },
                                    icon = {
                                        MainTabIcon(
                                            tab = slot.tab,
                                            badgeCount = badges[slot.tab] ?: 0,
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = stringResource(destination.labelRes),
                                            maxLines = 1,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                        )
                                    },
                                    alwaysShowLabel = true,
                                    colors = navColors,
                                )
                            }

                            is BottomBarSlot.More -> {
                                val moreBadge = bottomBarBadgeFor(bottomBarLayout, slot, badges)
                                NavigationBarItem(
                                    selected = currentMainTab in slot.tabs,
                                    onClick = { showMoreSheet = true },
                                    icon = {
                                        if (moreBadge > 0) {
                                            BadgedBox(badge = { Badge { Text(moreBadge.toString()) } }) {
                                                Icon(
                                                    painter = painterResource(R.drawable.ic_more_horiz),
                                                    contentDescription = null,
                                                )
                                            }
                                        } else {
                                            Icon(
                                                painter = painterResource(R.drawable.ic_more_horiz),
                                                contentDescription = null,
                                            )
                                        }
                                    },
                                    label = {
                                        Text(
                                            text = stringResource(R.string.nav_more),
                                            maxLines = 1,
                                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                        )
                                    },
                                    alwaysShowLabel = true,
                                    colors = navColors,
                                )
                            }
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(modifier = Modifier.fillMaxSize()) {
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
                    onOpenChapter = { chapterId, cleanRead ->
                        navController.navigate("reader/$chapterId?cleanRead=$cleanRead")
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
                    onOpenNavigationSettings = {
                        navController.navigate(PanelCeviriDestination.SETTINGS_NAVIGATION.route) {
                            launchSingleTop = true
                        }
                    },
                    onOpenTranslationEngines = {
                        navController.navigate(PanelCeviriDestination.TRANSLATION_ENGINES.route) {
                            launchSingleTop = true
                        }
                    },
                )
            }
            composable(PanelCeviriDestination.TRANSLATION_ENGINES.route) {
                TranslationEnginesScreen(
                    onBack = { navController.popBackStack() },
                    onOpenEditor = { profileId ->
                        val route = if (profileId == null) {
                            "settings_translation_engines/edit"
                        } else {
                            "settings_translation_engines/edit?profileId=$profileId"
                        }
                        navController.navigate(route)
                    },
                )
            }
            composable(
                route = PanelCeviriDestination.TRANSLATION_ENGINE_EDITOR.route,
                arguments = listOf(
                    navArgument("profileId") {
                        type = NavType.StringType
                        defaultValue = ""
                        nullable = true
                    },
                ),
            ) { backStackEntry ->
                val profileId = backStackEntry.arguments?.getString("profileId")?.takeIf { it.isNotBlank() }
                TranslationEngineEditorScreen(
                    profileId = profileId,
                    onBack = { navController.popBackStack() },
                )
            }
            composable(PanelCeviriDestination.DOWNLOADS.route) {
                val canGoBack = navController.previousBackStackEntry != null
                DownloadsScreen(
                    onBack = if (canGoBack) {
                        { navController.popBackStack() }
                    } else {
                        null
                    },
                )
            }
            composable(PanelCeviriDestination.SETTINGS_NAVIGATION.route) {
                NavigationSettingsScreen(
                    onBack = { navController.popBackStack() },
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
                    navArgument("cleanRead") {
                        type = NavType.StringType
                        defaultValue = "true"
                    },
                ),
            ) { backStackEntry ->
                val chapterId = backStackEntry.arguments?.getLong("chapterId") ?: 0L
                val cleanRead = backStackEntry.arguments?.getString("cleanRead") != "false"
                ReaderScreen(
                    chapterId = chapterId,
                    cleanRead = cleanRead,
                    onBack = { navController.popBackStack() },
                    onOpenChapter = { id -> navController.navigate("reader/$id") },
                    onOpenBubbleEditor = { editorChapterId, editorPageIndex, editorPagePath ->
                        navController.navigate(
                            "bubble_editor/$editorChapterId/$editorPageIndex" +
                                "?pagePath=${Uri.encode(editorPagePath)}",
                        )
                    },
                    onOpenPageBoundary = { editorChapterId, editorPageIndex, editorPagePath ->
                        navController.navigate(
                            "bubble_editor/$editorChapterId/$editorPageIndex" +
                                "?pagePath=${Uri.encode(editorPagePath)}&openBoundary=true",
                        )
                    },
                    onOpenTranslationEngines = {
                        navController.navigate(PanelCeviriDestination.TRANSLATION_ENGINES.route)
                    },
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
                    onOpenBubbleEditor = { editorChapterId, editorPageIndex, editorPagePath ->
                        navController.navigate(
                            "bubble_editor/$editorChapterId/$editorPageIndex" +
                                "?pagePath=${Uri.encode(editorPagePath)}",
                        )
                    },
                    onOpenPageBoundary = { editorChapterId, editorPageIndex, editorPagePath ->
                        navController.navigate(
                            "bubble_editor/$editorChapterId/$editorPageIndex" +
                                "?pagePath=${Uri.encode(editorPagePath)}&openBoundary=true",
                        )
                    },
                    onOpenTranslationEngines = {
                        navController.navigate(PanelCeviriDestination.TRANSLATION_ENGINES.route)
                    },
                )
            }
            composable(
                route = PanelCeviriDestination.BUBBLE_EDITOR.route,
                arguments = listOf(
                    navArgument("chapterId") { type = NavType.LongType },
                    navArgument("pageIndex") { type = NavType.IntType },
                    navArgument("pagePath") {
                        type = NavType.StringType
                        defaultValue = ""
                    },
                    navArgument("openBoundary") {
                        type = NavType.StringType
                        defaultValue = "false"
                    },
                ),
            ) { backStackEntry ->
                PageBubbleEditorScreen(
                    initialBoundaryOpen =
                        backStackEntry.arguments?.getString("openBoundary") == "true",
                    onBack = { navController.popBackStack() },
                )
            }
        }
        TranslationWebViewHost()
        }
    }

    if (showMoreSheet && bottomBarLayout.hasMore) {
        ModalBottomSheet(onDismissRequest = { showMoreSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                Text(
                    text = stringResource(R.string.nav_more),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                bottomBarLayout.overflowTabs.forEach { tab ->
                    val destination = PanelCeviriDestination.entries.first { it.mainTab == tab }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                showMoreSheet = false
                                navigateToTab(tab)
                            }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MainTabIcon(tab = tab, badgeCount = badges[tab] ?: 0)
                        Text(
                            text = stringResource(destination.labelRes),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 16.dp),
                        )
                        if (currentMainTab == tab) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
                Spacer(Modifier.padding(bottom = 8.dp))
            }
        }
    }
}
