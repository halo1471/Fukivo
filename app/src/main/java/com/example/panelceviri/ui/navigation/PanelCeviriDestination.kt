package com.example.panelceviri.ui.navigation

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.panelceviri.R

enum class PanelCeviriDestination(
    val route: String,
    @StringRes val labelRes: Int,
    val icon: ImageVector,
    val showInBottomBar: Boolean = true,
) {
    LIBRARY(
        route = "library",
        labelRes = R.string.nav_library,
        icon = Icons.AutoMirrored.Filled.List,
    ),
    CAPTURE(
        route = "capture",
        labelRes = R.string.nav_capture,
        icon = Icons.Filled.Add,
    ),
    SETTINGS(
        route = "settings",
        labelRes = R.string.nav_settings,
        icon = Icons.Filled.Settings,
    ),
    READER(
        route = "reader/{chapterId}",
        labelRes = R.string.nav_reader,
        icon = Icons.AutoMirrored.Filled.List,
        showInBottomBar = false,
    ),
    ;

    /** Bottom bar'da gösterilen hedefler. */
    val isBottomBarItem: Boolean get() = showInBottomBar
}
