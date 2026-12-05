package com.example.panelceviri.ui.reader

import com.example.panelceviri.domain.reader.ReaderThemeMode

/** Tek bir sayfa. [index] Page tablosundaki 1 tabanlı sıra. */
data class ReaderPage(
    val id: Long,
    val index: Int,
    val path: String,
    val width: Int,
    val height: Int,
) {
    /** 0 tabanlı LazyColumn konumu. */
    val position: Int get() = index - 1
}

data class ReaderUiState(
    val chapterId: Long = 0L,
    val chapterTitle: String = "",
    val pages: List<ReaderPage> = emptyList(),
    val currentIndex: Int = 0,
    val restoredPosition: Int = 0,
    val isLoading: Boolean = true,
    val toolbarVisible: Boolean = true,
    val fullscreen: Boolean = false,
    val themeMode: ReaderThemeMode = ReaderThemeMode.SYSTEM,
    val hasNext: Boolean = false,
    val hasPrevious: Boolean = false,
    val nextChapterId: Long? = null,
    val previousChapterId: Long? = null,
    val error: String? = null,
) {
    val pageCount: Int get() = pages.size
    val progressLabel: String
        get() = if (pageCount <= 0) {
            ""
        } else {
            "${(currentIndex + 1).coerceIn(1, pageCount)} / $pageCount"
        }
    val restorePosition: Int get() = restoredPosition.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
}
