package com.fukivo.app.ui.library

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fukivo.app.R
import com.fukivo.app.domain.model.LibraryMangaCard
import com.fukivo.app.ui.components.ModernTabBar
import com.fukivo.app.ui.downloads.DownloadsViewModel

/** Kütüphane üst alanındaki rozetli İndirmeler ikonu. */
@Composable
internal fun DownloadsBadgeIcon(count: Int, onClick: () -> Unit) {
    val downloadPainter = painterResource(R.drawable.ic_download)
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.88f),
    ) {
        IconButton(
            onClick = onClick,
            modifier = Modifier.size(40.dp),
        ) {
            if (count > 0) {
                BadgedBox(badge = { Badge { Text(count.toString()) } }) {
                    Icon(
                        painter = downloadPainter,
                        contentDescription = stringResource(R.string.library_tabs_downloads),
                    )
                }
            } else {
                Icon(
                    painter = downloadPainter,
                    contentDescription = stringResource(R.string.library_tabs_downloads),
                )
            }
        }
    }
}

/**
 * Kutuphane iki ust sekmeden olusur: takip edilenler ve indirilenler.
 * Indirilenler sekmesi mevcut klasor agaci davranisini aynen korur.
 */
@Composable
fun LibraryScreen(
    onOpenChapter: (Long, Boolean) -> Unit = { _, _ -> },
    onOpenTrackedManga: (LibraryMangaCard) -> Unit = {},
    onOpenDownloads: () -> Unit = {},
    modifier: Modifier = Modifier,
    trackedViewModel: TrackedLibraryViewModel = hiltViewModel(),
    downloadsViewModel: DownloadsViewModel = hiltViewModel(),
) {
    val selectedTab by trackedViewModel.selectedTabIndex.collectAsStateWithLifecycle()
    val downloadsState by downloadsViewModel.uiState.collectAsStateWithLifecycle()

    Column(modifier = modifier.fillMaxSize()) {
        ModernTabBar(
            tabs = listOf(
                stringResource(R.string.library_tabs_tracked),
                stringResource(R.string.library_tabs_downloaded),
            ),
            selectedIndex = selectedTab,
            onSelect = trackedViewModel::selectTab,
        )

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
