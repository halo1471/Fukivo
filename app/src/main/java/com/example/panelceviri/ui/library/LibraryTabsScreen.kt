package com.example.panelceviri.ui.library

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import com.example.panelceviri.domain.model.LibraryMangaCard

/**
 * Kutuphane iki ust sekmeden olusur: takip edilenler ve indirilenler.
 * Indirilenler sekmesi mevcut klasor agaci davranisini aynen korur.
 */
@Composable
fun LibraryScreen(
    onOpenChapter: (Long) -> Unit = {},
    onOpenTrackedManga: (LibraryMangaCard) -> Unit = {},
    modifier: Modifier = Modifier,
    trackedViewModel: TrackedLibraryViewModel = hiltViewModel(),
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    Column(modifier = modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = selectedTab) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text("Takip edilenler") },
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text("İndirilenler") },
            )
        }

        if (selectedTab == 0) {
            TrackedLibraryTab(
                viewModel = trackedViewModel,
                onOpenManga = onOpenTrackedManga,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            DownloadsLibraryScreen(
                onOpenChapter = onOpenChapter,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}
