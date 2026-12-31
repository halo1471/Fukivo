package com.fukivo.app.ui.history

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fukivo.app.R
import com.fukivo.app.ui.locale.AppLocaleManager
import dagger.hilt.android.qualifiers.ApplicationContext
import com.fukivo.app.data.updates.ChapterLibraryAutoDownloader
import com.fukivo.app.data.updates.LibrarySeriesRef
import com.fukivo.app.data.updates.LibraryUpdateRunner
import com.fukivo.app.data.updates.UpdateChapter
import com.fukivo.app.data.updates.memoObject
import com.fukivo.app.domain.model.LibraryUpdate
import com.fukivo.app.domain.model.ReadingHistory
import com.fukivo.app.domain.repository.ReadingHistoryRepository
import com.fukivo.app.domain.repository.TrackedLibraryRepository
import com.fukivo.app.extension.ExtensionManager
import com.fukivo.app.ui.reader.StreamChapterRequest
import dagger.hilt.android.lifecycle.HiltViewModel
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HistoryUiState(
    val history: List<ReadingHistory> = emptyList(),
    val updates: List<LibraryUpdate> = emptyList(),
    val updateRunning: Boolean = false,
    val message: String? = null,
)

@HiltViewModel
class HistoryViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val historyRepository: ReadingHistoryRepository,
    private val trackedLibraryRepository: TrackedLibraryRepository,
    private val manager: ExtensionManager,
    private val updateRunner: LibraryUpdateRunner,
    private val autoDownloader: ChapterLibraryAutoDownloader,
) : ViewModel() {

    private fun str(id: Int): String =
        AppLocaleManager.localizedContext(context).getString(id)

    private val updateRunning = MutableStateFlow(false)
    private val message = MutableStateFlow<String?>(null)

    val uiState: StateFlow<HistoryUiState> = combine(
        historyRepository.observeAll(),
        trackedLibraryRepository.observeUpdates(),
        updateRunning,
        message,
    ) { history, updates, running, currentMessage ->
        HistoryUiState(
            history = history,
            updates = updates,
            updateRunning = running,
            message = currentMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HistoryUiState(),
    )

    fun deleteHistory(id: Long) {
        viewModelScope.launch { runCatching { historyRepository.delete(id) } }
    }

    fun clearHistory() {
        viewModelScope.launch { runCatching { historyRepository.clear() } }
    }

    fun runUpdates() {
        if (updateRunning.value) return
        viewModelScope.launch {
            updateRunning.value = true
            runCatching { updateRunner.run() }
                .onFailure { message.value = it.message ?: str(R.string.history_vm_update_failed) }
            updateRunning.value = false
        }
    }

    fun downloadUpdate(update: LibraryUpdate) {
        viewModelScope.launch {
            val series = LibrarySeriesRef(
                id = update.manga.id,
                sourceId = update.manga.sourceId,
                sourceRuntimeId = update.manga.sourceRuntimeId,
                mangaUrl = update.manga.mangaUrl,
                relativeUrl = update.manga.relativeUrl,
                title = update.manga.title,
                coverUrl = update.manga.coverUrl,
                addedAt = update.manga.addedAt,
            )
            val chapter = UpdateChapter(
                chapterUrl = update.chapter.chapterUrl,
                relativeUrl = update.chapter.relativeUrl,
                name = update.chapter.name,
                chapterNumber = update.chapter.chapterNumber,
                dateUpload = update.chapter.dateUpload,
                scanlator = update.chapter.scanlator,
                chapterMemo = update.chapter.chapterMemo,
            )
            autoDownloader.download(series, listOf(chapter))
        }
    }

    fun clearMessage() {
        message.value = null
    }

    fun showMessage(text: String) {
        message.value = text
    }

    /** Gecmis satirindan stream istegi olusturur; kaynak yoksa null. */
    fun buildStreamRequest(entry: ReadingHistory): StreamChapterRequest? {
        val sourceId = entry.sourceId ?: return null
        val source = manager.extensions.value
            .firstOrNull { it.pkgName == sourceId }
            ?.sources
            ?.firstOrNull { it.id == entry.sourceRuntimeId }
            as? HttpSource
            ?: return null
        val chapterUrl = entry.chapterUrl ?: return null
        val mangaUrl = entry.mangaUrl.orEmpty()

        val manga = SManga.create().apply {
            url = mangaUrl
            title = entry.mangaTitle
            thumbnail_url = entry.coverUrl
        }
        val chapter = SChapter.create().apply {
            url = entry.relativeUrl.orEmpty()
            name = entry.chapterName
            chapter_number = entry.chapterNumber
            date_upload = entry.dateUpload
            scanlator = entry.scanlator
            memo = memoObject(entry.chapterMemo)
        }
        return StreamChapterRequest(
            sourceId = sourceId,
            sourceRuntimeId = source.id,
            source = source,
            manga = manga,
            originalChapter = chapter,
            chapterUrl = chapterUrl,
            mangaUrl = mangaUrl,
            mangaTitle = entry.mangaTitle,
            chapterName = entry.chapterName,
        )
    }
}
