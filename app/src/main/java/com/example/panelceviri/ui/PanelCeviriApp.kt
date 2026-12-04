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
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.panelceviri.ui.capture.CaptureScreen
import com.example.panelceviri.ui.library.LibraryScreen
import com.example.panelceviri.ui.navigation.PanelCeviriDestination
import com.example.panelceviri.ui.settings.SettingsScreen

@Composable
fun PanelCeviriApp() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    Scaffold(
        bottomBar = {
            NavigationBar {
                PanelCeviriDestination.entries.forEach { destination ->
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
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = PanelCeviriDestination.LIBRARY.route,
            modifier = Modifier.padding(innerPadding),
        ) {
            composable(PanelCeviriDestination.LIBRARY.route) {
                LibraryScreen()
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
                SettingsScreen()
            }
        }
    }
}
