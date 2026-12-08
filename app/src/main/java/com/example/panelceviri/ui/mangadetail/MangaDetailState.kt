package com.example.panelceviri.ui.mangadetail

import com.example.panelceviri.domain.download.DownloadState
import com.example.panelceviri.ui.sourcebrowse.SourceBrowseError
import eu.kanade.tachiyomi.source.model.SManga
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Seri detay ekraninin yukleme durumu. */
enum class MangaDetailStatus {
    LOADING,
    READY,
    NOT_FOUND,
    ERROR,
}

/** Ekranda gosterilen seri bilgileri; [SManga] gibi degisken nesne tutulmaz. */
data class MangaInfoUi(
    val title: String = "",
    val author: String? = null,
    val artist: String? = null,
    val statusLabel: String = "",
    val description: String? = null,
    val genres: List<String> = emptyList(),
    val thumbnailUrl: String? = null,
)

/**
 * Bolum listesindeki tek satir. [absoluteUrl] indirme ve indirildi
 * eslestirmesinde kullanilan tek kimliktir; [relativeUrl] eklentiye geri
 * verilir.
 */
data class ChapterUi(
    val relativeUrl: String,
    val absoluteUrl: String,
    val name: String,
    val dateUpload: Long,
    val scanlator: String?,
    val chapterNumber: Float,
    val downloadedChapterId: Long? = null,
)

data class MangaDetailState(
    val status: MangaDetailStatus = MangaDetailStatus.LOADING,
    val sourceId: String = "",
    val initialTitle: String = "",
    val initialThumbnailUrl: String? = null,
    val info: MangaInfoUi = MangaInfoUi(),
    val chapters: List<ChapterUi> = emptyList(),
    val selectedUrls: Set<String> = emptySet(),
    val sortDescending: Boolean = true,
    val canDownload: Boolean = false,
    val error: SourceBrowseError? = null,
    val download: DownloadState? = null,
) {
    val title: String
        get() = info.title.ifBlank { initialTitle }
}

/**
 * Seri detay durumunun saf gecisleri. Siralamada eklentinin dondurdugu
 * orijinal sira korunur; tarih/numarasi olmayan bolumler alfabetik olarak
 * yeniden dizilmez.
 */
object MangaDetailReducer {

    fun loadStarted(state: MangaDetailState): MangaDetailState =
        state.copy(status = MangaDetailStatus.LOADING, error = null)

    fun notFound(state: MangaDetailState): MangaDetailState =
        state.copy(status = MangaDetailStatus.NOT_FOUND, error = null)

    fun loadFailed(state: MangaDetailState, error: SourceBrowseError): MangaDetailState =
        state.copy(status = MangaDetailStatus.ERROR, error = error)

    fun chaptersLoaded(
        state: MangaDetailState,
        info: MangaInfoUi,
        chapters: List<ChapterUi>,
        downloadedIndex: DownloadedChapterIndex,
        sourceId: String,
        canDownload: Boolean,
    ): MangaDetailState {
        val withBadges = chapters.map { chapter -> chapter.withDownloaded(downloadedIndex, sourceId) }
        return state.copy(
            status = MangaDetailStatus.READY,
            sourceId = sourceId,
            info = info,
            chapters = sortChapters(withBadges, state.sortDescending),
            selectedUrls = emptySet(),
            canDownload = canDownload,
            error = null,
        )
    }

    /** Indirme tamamlandiginda rozetleri gunceller; siralamayi bozmaz. */
    fun downloadedChanged(
        state: MangaDetailState,
        downloadedIndex: DownloadedChapterIndex,
        sourceId: String,
    ): MangaDetailState = state.copy(
        chapters = state.chapters.map { chapter ->
            chapter.withDownloaded(downloadedIndex, sourceId)
        },
    )

    fun toggleSort(state: MangaDetailState): MangaDetailState {
        val descending = !state.sortDescending
        return state.copy(
            sortDescending = descending,
            chapters = sortChapters(state.chapters, descending),
        )
    }

    fun toggleSelection(state: MangaDetailState, absoluteUrl: String): MangaDetailState {
        val selected = if (absoluteUrl in state.selectedUrls) {
            state.selectedUrls - absoluteUrl
        } else {
            state.selectedUrls + absoluteUrl
        }
        return state.copy(selectedUrls = selected)
    }

    fun selectAll(state: MangaDetailState): MangaDetailState = state.copy(
        selectedUrls = state.chapters.mapTo(linkedSetOf()) { it.absoluteUrl },
    )

    fun clearSelection(state: MangaDetailState): MangaDetailState =
        state.copy(selectedUrls = emptySet())

    fun withDownload(state: MangaDetailState, download: DownloadState?): MangaDetailState =
        state.copy(download = download)

    fun selectionCleared(state: MangaDetailState): MangaDetailState =
        state.copy(selectedUrls = emptySet())
}

/**
 * Bölumleri siralar. `date_upload` gecerliyse (> 0) birincil, gecerli
 * `chapter_number` (>= 0) ikincil anahtardir. Iki deger de yoksa veya
 * esitse 0 dondurulur; stabil siralama sayesinde eklentinin orijinal
 * listesi korunur ("Chapter 10 / Chapter 2" bozulmaz).
 */
fun sortChapters(chapters: List<ChapterUi>, descending: Boolean): List<ChapterUi> =
    chapters.sortedWith { first, second ->
        if (descending) compareChapters(second, first) else compareChapters(first, second)
    }

private fun compareChapters(first: ChapterUi, second: ChapterUi): Int {
    val firstDate = first.dateUpload.takeIf { it > 0L }
    val secondDate = second.dateUpload.takeIf { it > 0L }
    if (firstDate != null && secondDate != null) {
        val byDate = firstDate.compareTo(secondDate)
        if (byDate != 0) return byDate
    }

    val firstNumber = first.chapterNumber.takeIf { it >= 0f }
    val secondNumber = second.chapterNumber.takeIf { it >= 0f }
    if (firstNumber != null && secondNumber != null) {
        return firstNumber.compareTo(secondNumber)
    }

    return 0
}

private fun ChapterUi.withDownloaded(
    downloadedIndex: DownloadedChapterIndex,
    sourceId: String,
): ChapterUi = copy(downloadedChapterId = downloadedIndex.chapterId(sourceId, absoluteUrl))

/** `date_upload <= 0` icin tarih gosterilmez (01.01.1970 cikmaz). */
fun chapterDateText(dateUpload: Long): String? {
    if (dateUpload <= 0L) return null
    return runCatching {
        SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).format(Date(dateUpload))
    }.getOrNull()
}

fun mangaStatusLabel(status: Int): String = when (status) {
    SManga.ONGOING -> "Devam ediyor"
    SManga.COMPLETED -> "Tamamlandı"
    SManga.LICENSED -> "Lisanslı"
    SManga.PUBLISHING_FINISHED -> "Yayını bitti"
    SManga.CANCELLED -> "İptal edildi"
    SManga.ON_HIATUS -> "Ara verildi"
    else -> "Bilinmiyor"
}
