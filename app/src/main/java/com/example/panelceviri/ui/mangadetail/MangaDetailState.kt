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
    /** Eklentinin dondurdugu orijinal sira; siralama esitliginde korunur. */
    val originalIndex: Int = -1,
)

data class MangaDetailState(
    val status: MangaDetailStatus = MangaDetailStatus.LOADING,
    val sourceId: String = "",
    val initialTitle: String = "",
    val initialThumbnailUrl: String? = null,
    val info: MangaInfoUi = MangaInfoUi(),
    val chapters: List<ChapterUi> = emptyList(),
    val selectedUrls: Set<String> = emptySet(),
    val selectedScanlators: Set<String> = emptySet(),
    val streamProgress: Map<DownloadedKey, com.example.panelceviri.domain.reader.StreamProgress> = emptyMap(),
    val installedPackageNames: Set<String> = emptySet(),
    val sourceScanReady: Boolean = false,
    val sortDescending: Boolean = true,
    val canDownload: Boolean = false,
    val error: SourceBrowseError? = null,
    val download: DownloadState? = null,
    val libraryMangaId: Long? = null,
    val isTracked: Boolean = false,
) {
    val title: String
        get() = info.title.ifBlank { initialTitle }
}

/**
 * Seri detay durumunun saf gecisleri. Bolumler kaynaktan dusurulmez;
 * siralama, gorunum filtresi ve secim ayri tutulur.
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
        val sourceChapters = chapters.mapIndexed { index, chapter ->
            chapter.copy(originalIndex = index)
        }
        val withBadges = sourceChapters.map { chapter -> chapter.withDownloaded(downloadedIndex, sourceId) }
        return state.copy(
            status = MangaDetailStatus.READY,
            sourceId = sourceId,
            info = info,
            chapters = sortChapters(withBadges, state.sortDescending),
            selectedUrls = emptySet(),
            selectedScanlators = emptySet(),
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
        selectedUrls = visibleChapters(state).mapTo(linkedSetOf()) { it.absoluteUrl },
    )

    /** Görünen (fansub filtresine uyan) indirilmemiş bölümleri seçer. */
    fun selectUndownloaded(state: MangaDetailState): MangaDetailState = state.copy(
        selectedUrls = visibleChapters(state)
            .filter { it.downloadedChapterId == null }
            .mapTo(linkedSetOf()) { it.absoluteUrl },
    )

    fun clearSelection(state: MangaDetailState): MangaDetailState =
        state.copy(selectedUrls = emptySet())

    fun toggleScanlator(state: MangaDetailState, key: String): MangaDetailState {
        val selected = state.selectedScanlators
        val next = if (key in selected) selected - key else selected + key
        return scanlatorFilterChanged(state, next)
    }

    fun clearScanlatorFilter(state: MangaDetailState): MangaDetailState =
        scanlatorFilterChanged(state, emptySet())

    fun scanlatorFilterChanged(state: MangaDetailState, selectedScanlators: Set<String>): MangaDetailState {
        val next = state.copy(selectedScanlators = selectedScanlators)
        val visibleUrls = visibleChapters(next).mapTo(linkedSetOf()) { it.absoluteUrl }
        return next.copy(
            selectedUrls = next.selectedUrls.filterTo(linkedSetOf()) { it in visibleUrls },
        )
    }

    fun withDownload(state: MangaDetailState, download: DownloadState?): MangaDetailState =
        state.copy(download = download)

    fun selectionCleared(state: MangaDetailState): MangaDetailState =
        state.copy(selectedUrls = emptySet())
}

const val UNSPECIFIED_SCANLATOR = "Belirtilmemiş"
val UNSPECIFIED_SCANLATOR_KEY = UNSPECIFIED_SCANLATOR.lowercase(Locale.ROOT)

data class ScanlatorOption(
    val key: String,
    val label: String,
    val count: Int,
)

fun scanlatorKey(scanlator: String?): String {
    val trimmed = scanlator?.trim()?.takeIf { it.isNotBlank() }
    return (trimmed ?: UNSPECIFIED_SCANLATOR).lowercase(Locale.ROOT)
}

fun scanlatorOptions(chapters: List<ChapterUi>): List<ScanlatorOption> {
    val counts = linkedMapOf<String, Int>()
    val labels = linkedMapOf<String, String>()

    chapters.forEach { chapter ->
        val key = scanlatorKey(chapter.scanlator)
        val originalLabel = chapter.scanlator?.trim()?.takeIf { it.isNotBlank() }
        counts[key] = (counts[key] ?: 0) + 1
        if (key !in labels) labels[key] = originalLabel ?: UNSPECIFIED_SCANLATOR
    }

    return counts.map { (key, count) ->
        ScanlatorOption(key = key, label = labels.getValue(key), count = count)
    }.sortedWith(
        compareBy<ScanlatorOption> { it.key == UNSPECIFIED_SCANLATOR_KEY }
            .thenBy { it.label.lowercase(Locale.ROOT) }
            .thenBy { it.label },
    )
}

fun visibleChapters(state: MangaDetailState): List<ChapterUi> {
    if (state.selectedScanlators.isEmpty()) return state.chapters
    return state.chapters.filter { scanlatorKey(it.scanlator) in state.selectedScanlators }
}

/**
 * Bolumleri kesin toplam sira (total order) ile siralar; hicbir bolum atilmaz.
 *
 * Numarali grup (gecerli `chapterNumber >= 0`, NaN disi) once gelir.
 * Numarali: `chapterNumber`, gecerli `dateUpload`, `originalIndex`.
 * Numarasiz: gecerli `dateUpload` (olanlar once), `originalIndex`.
 * `sortDescending` yalnizca sayi/tarih yonunu tersler; numara ayrimi,
 * gecerli-tarih ayrimi ve eklenti sirasi tie-break korunur.
 */
fun sortChapters(chapters: List<ChapterUi>, descending: Boolean): List<ChapterUi> {
    val direction = if (descending) -1 else 1
    return chapters
        .mapIndexed { callIndex, chapter ->
            chapter.copy(originalIndex = chapter.originalIndex.takeIf { it >= 0 } ?: callIndex)
        }
        .sortedWith { first, second -> compareChapters(first, second, direction) }
}

private fun compareChapters(first: ChapterUi, second: ChapterUi, direction: Int): Int {
    val firstNumber = validChapterNumber(first)
    val secondNumber = validChapterNumber(second)

    if (firstNumber != null && secondNumber == null) return -1
    if (firstNumber == null && secondNumber != null) return 1

    val firstDate = validDateUpload(first)
    val secondDate = validDateUpload(second)

    if (firstNumber != null && secondNumber != null) {
        val byNumber = firstNumber.compareTo(secondNumber) * direction
        if (byNumber != 0) return byNumber
    }

    val byDate = compareDate(firstDate, secondDate, direction)
    if (byDate != 0) return byDate

    return first.originalIndex.compareTo(second.originalIndex)
}

private fun validChapterNumber(chapter: ChapterUi): Float? =
    chapter.chapterNumber.takeIf { it >= 0f && !it.isNaN() }

private fun validDateUpload(chapter: ChapterUi): Long? =
    chapter.dateUpload.takeIf { it > 0L }

private fun compareDate(firstDate: Long?, secondDate: Long?, direction: Int): Int {
    if (firstDate == null && secondDate == null) return 0
    if (firstDate == null) return 1
    if (secondDate == null) return -1
    return firstDate.compareTo(secondDate) * direction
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
