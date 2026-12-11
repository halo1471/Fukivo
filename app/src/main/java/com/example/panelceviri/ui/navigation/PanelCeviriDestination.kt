package com.example.panelceviri.ui.navigation

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.panelceviri.R
import com.example.panelceviri.domain.navigation.MainTab

enum class PanelCeviriDestination(
    val route: String,
    @StringRes val labelRes: Int,
    val icon: ImageVector,
    val showInBottomBar: Boolean = true,
    /** Alt cubukta farkli bir sorgu ile acilacaksa bu rota kullanilir. */
    val bottomBarRoute: String? = null,
    /** Ana sekme karşılıkları; dinamik alt çubuk bunu kullanır. */
    val mainTab: MainTab? = null,
) {
    LIBRARY(
        route = "library",
        labelRes = R.string.nav_library,
        icon = Icons.AutoMirrored.Filled.List,
        mainTab = MainTab.LIBRARY,
    ),
    HISTORY(
        route = "history?tab={tab}",
        labelRes = R.string.nav_history,
        icon = Icons.Filled.DateRange,
        bottomBarRoute = "history?tab=history",
        mainTab = MainTab.HISTORY,
    ),
    SOURCES(
        route = "sources",
        labelRes = R.string.nav_sources,
        icon = Icons.Filled.Search,
        mainTab = MainTab.SOURCES,
    ),
    CAPTURE(
        route = "capture",
        labelRes = R.string.nav_capture,
        icon = Icons.Filled.Add,
        mainTab = MainTab.CAPTURE,
    ),
    SETTINGS(
        route = "settings",
        labelRes = R.string.nav_settings,
        icon = Icons.Filled.Settings,
        mainTab = MainTab.SETTINGS,
    ),
    READER(
        route = "reader/{chapterId}?cleanRead={cleanRead}",
        labelRes = R.string.nav_reader,
        icon = Icons.AutoMirrored.Filled.List,
        showInBottomBar = false,
    ),
    BUBBLE_EDITOR(
        route = "bubble_editor/{chapterId}/{pageIndex}?pagePath={pagePath}&openBoundary={openBoundary}",
        labelRes = R.string.nav_reader,
        icon = Icons.AutoMirrored.Filled.List,
        showInBottomBar = false,
    ),
    STREAM_READER(
        route = "streamReader/{token}",
        labelRes = R.string.nav_reader,
        icon = Icons.AutoMirrored.Filled.List,
        showInBottomBar = false,
    ),
    EXTENSIONS(
        route = "extensions",
        labelRes = R.string.nav_extensions,
        icon = Icons.Filled.Build,
        showInBottomBar = false,
    ),
    EXTENSION_STORE(
        route = "extension_store",
        labelRes = R.string.nav_extension_store,
        icon = Icons.Filled.ShoppingCart,
        showInBottomBar = false,
    ),
    SOURCE_BROWSE(
        route = "source_browse/{sourceId}",
        labelRes = R.string.nav_source_browse,
        icon = Icons.Filled.Search,
        showInBottomBar = false,
    ),
    MANGA_DETAIL(
        route = "manga_detail/{sourceId}?mangaUrl={mangaUrl}&title={title}&thumbnailUrl={thumbnailUrl}",
        labelRes = R.string.nav_manga_detail,
        icon = Icons.Filled.Search,
        showInBottomBar = false,
    ),
    DOWNLOADS(
        route = "downloads",
        labelRes = R.string.nav_downloads,
        icon = Icons.AutoMirrored.Filled.List,
        mainTab = MainTab.DOWNLOADS,
    ),
    SETTINGS_NAVIGATION(
        route = "settings_navigation",
        labelRes = R.string.nav_settings_navigation,
        icon = Icons.Filled.Settings,
        showInBottomBar = false,
    ),
    TRANSLATION_ENGINES(
        route = "settings_translation_engines",
        labelRes = R.string.nav_settings,
        icon = Icons.Filled.Settings,
        showInBottomBar = false,
    ),
    TRANSLATION_ENGINE_EDITOR(
        route = "settings_translation_engines/edit?profileId={profileId}",
        labelRes = R.string.nav_settings,
        icon = Icons.Filled.Settings,
        showInBottomBar = false,
    ),
    ;

    /** Bottom bar'da gösterilen hedefler. */
    val isBottomBarItem: Boolean get() = showInBottomBar
}
