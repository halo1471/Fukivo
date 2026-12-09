package com.example.panelceviri.ui.library

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.panelceviri.R
import com.example.panelceviri.domain.model.LibraryMangaCard
import com.example.panelceviri.ui.downloads.DownloadsViewModel

/** Kütüphane üst alanındaki rozetli İndirmeler ikonu. */
@Composable
internal fun DownloadsBadgeIcon(count: Int, onClick: () -> Unit) {
    val downloadPainter = painterResource(R.drawable.ic_download)
    IconButton(onClick = onClick) {
        if (count > 0) {
            BadgedBox(badge = { Badge { Text(count.toString()) } }) {
                Icon(
                    painter = downloadPainter,
                    contentDescription = "İndirmeler",
                )
            }
        } else {
            Icon(
                painter = downloadPainter,
                contentDescription = "İndirmeler",
            )
        }
    }
}

/**
 * Kutuphane iki ust sekmeden olusur: takip edilenler ve indirilenler.
 * Indirilenler sekmesi mevcut klasor agaci davranisini aynen korur.
 */
@Composable
fun LibraryScreen(
    onOpenChapter: (Long) -> Unit = {},
    onOpenTrackedManga: (LibraryMangaCard) -> Unit = {},
    onOpenDownloads: () -> Unit = {},
    modifier: Modifier = Modifier,
    trackedViewModel: TrackedLibraryViewModel = hiltViewModel(),
    downloadsViewModel: DownloadsViewModel = hiltViewModel(),
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val downloadsState by downloadsViewModel.uiState.collectAsStateWithLifecycle()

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
                downloadBadgeCount = downloadsState.badgeCount,
                onOpenDownloads = onOpenDownloads,
            )
        } else {
            DownloadsLibraryScreen(
                onOpenChapter = onOpenChapter,
                modifier = Modifier.fillMaxSize(),
                downloadBadgeCount = downloadsState.badgeCount,
                onOpenDownloads = onOpenDownloads,
            )
        }
    }
}
