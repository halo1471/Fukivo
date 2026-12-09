package com.example.panelceviri.domain.model

/** Takip edilen seri. */
data class TrackedManga(
    val id: Long,
    val sourceId: String,
    val sourceRuntimeId: Long,
    val mangaUrl: String,
    val relativeUrl: String,
    val title: String,
    val coverUrl: String? = null,
    val author: String? = null,
    val description: String? = null,
    val status: Int = 0,
    val genres: List<String> = emptyList(),
    val addedAt: Long = 0,
    val lastUpdatedAt: Long = 0,
    val lastCheckedAt: Long? = null,
    val updateFailCount: Int = 0,
    val sourceMissing: Boolean = false,
)

/** Kutuphane kartinda gosterilen ozet. */
data class LibraryMangaCard(
    val manga: TrackedManga,
    val categoryIds: Set<Long> = emptySet(),
    val unreadCount: Int = 0,
    val lastReadAt: Long? = null,
)

/** Kitapliga ekleme girdisi. */
data class TrackedMangaDraft(
    val sourceId: String,
    val sourceRuntimeId: Long,
    val mangaUrl: String,
    val relativeUrl: String,
    val title: String,
    val coverUrl: String? = null,
    val author: String? = null,
    val description: String? = null,
    val status: Int = 0,
    val genres: List<String> = emptyList(),
)

data class LibraryCategory(
    val id: Long,
    val name: String,
    val sortOrder: Int = 0,
    val isDefault: Boolean = false,
)

data class SourceChapter(
    val id: Long,
    val mangaId: Long,
    val chapterUrl: String,
    val relativeUrl: String,
    val name: String,
    val chapterNumber: Float = -1f,
    val dateUpload: Long = 0,
    val scanlator: String? = null,
    val read: Boolean = false,
    val lastPageRead: Int = 0,
    val discoveredAt: Long = 0,
    val downloadedChapterId: Long? = null,
    val chapterMemo: String? = null,
)

/** Kaynaktan gelen bolumun kalici hale getirilecek hali. */
data class SourceChapterDraft(
    val chapterUrl: String,
    val relativeUrl: String,
    val name: String,
    val chapterNumber: Float = -1f,
    val dateUpload: Long = 0,
    val scanlator: String? = null,
    val chapterMemo: String? = null,
)

data class ReadingHistory(
    val id: Long,
    val entryKey: String,
    val isLocal: Boolean,
    val chapterId: Long? = null,
    val sourceId: String? = null,
    val sourceRuntimeId: Long? = null,
    val mangaUrl: String? = null,
    val chapterUrl: String? = null,
    val relativeUrl: String? = null,
    val mangaTitle: String,
    val chapterName: String,
    val coverUrl: String? = null,
    val chapterNumber: Float = -1f,
    val dateUpload: Long = 0,
    val scanlator: String? = null,
    val chapterMemo: String? = null,
    val lastPageIndex: Int = 0,
    val pageCount: Int = 0,
    val readAt: Long,
)

/** Guncelleme ekraninda gosterilen yeni bolum. */
data class LibraryUpdate(
    val chapter: SourceChapter,
    val manga: TrackedManga,
)

enum class LibrarySort {
    ALPHABETICAL,
    LAST_READ,
    LAST_UPDATED,
    UNREAD_COUNT,
}
