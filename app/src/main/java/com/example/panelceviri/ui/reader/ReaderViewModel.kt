package com.example.panelceviri.ui.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.panelceviri.data.local.ChapterDao
import com.example.panelceviri.data.local.PageDao
import com.example.panelceviri.domain.model.Chapter
import com.example.panelceviri.domain.reader.ChapterNavigator
import com.example.panelceviri.domain.reader.ReadingProgressStore
import com.example.panelceviri.domain.repository.LibraryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel
class ReaderViewModel @Inject constructor(
    private val repository: LibraryRepository,
    private val chapterDao: ChapterDao,
    private val pageDao: PageDao,
    private val readingProgressStore: ReadingProgressStore,
) : ViewModel() {

    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO

    private val _state = MutableStateFlow(ReaderUiState())
    val state: StateFlow<ReaderUiState> = _state.asStateFlow()

    fun load(chapterId: Long) {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, error = null, chapterId = chapterId) }
            val chapter = withContext(ioDispatcher) { chapterDao.getById(chapterId) }
            if (chapter == null) {
                _state.update {
                    it.copy(isLoading = false, error = "Bölüm bulunamadı")
                }
                return@launch
            }

            val pages = withContext(ioDispatcher) {
                pageDao.getByChapter(chapterId).sortedBy { it.index }
            }
            val siblings = withContext(ioDispatcher) {
                val folderChapters = chapterDao.getByFolder(chapter.folderId)
                ChapterNavigator.siblings(
                    folderChapters.map { it.toDomain() },
                    chapterId,
                )
            }

            val saved = withContext(ioDispatcher) {
                readingProgressStore.lastIndex(chapterId)
            }
            val restored = saved?.coerceIn(0, (pages.size - 1).coerceAtLeast(0)) ?: 0

            val next = ChapterNavigator.findNext(siblings, chapterId)
            val previous = ChapterNavigator.findPrevious(siblings, chapterId)

            _state.update {
                it.copy(
                    chapterId = chapterId,
                    chapterTitle = chapter.title,
                    pages = pages.map { page ->
                        ReaderPage(
                            id = page.id,
                            index = page.index,
                            path = page.originalPath,
                            width = page.width,
                            height = page.height,
                        )
                    },
                    currentIndex = restored,
                    restoredPosition = restored,
                    isLoading = false,
                    error = null,
                    hasNext = next != null,
                    hasPrevious = previous != null,
                    nextChapterId = next?.id,
                    previousChapterId = previous?.id,
                )
            }
        }
    }

    fun onPageVisible(position: Int) {
        val pageCount = _state.value.pageCount
        if (pageCount <= 0) return
        val clamped = position.coerceIn(0, pageCount - 1)
        if (clamped == _state.value.currentIndex) return
        _state.update { it.copy(currentIndex = clamped) }
        persist(clamped)
    }

    fun toggleToolbar() {
        _state.update { it.copy(toolbarVisible = !it.toolbarVisible) }
    }

    fun setFullscreen(value: Boolean) {
        _state.update { it.copy(fullscreen = value) }
    }

    fun toggleFullscreen() {
        val newFullscreen = !_state.value.fullscreen
        _state.update {
            it.copy(
                fullscreen = newFullscreen,
                toolbarVisible = !newFullscreen && it.toolbarVisible,
            )
        }
    }

    private fun persist(position: Int) {
        val chapterId = _state.value.chapterId
        if (chapterId == 0L) return
        viewModelScope.launch(ioDispatcher) {
            readingProgressStore.saveLastIndex(chapterId, position)
        }
    }

    private fun com.example.panelceviri.data.local.entity.ChapterEntity.toDomain(): Chapter =
        Chapter(
            id = id,
            folderId = folderId,
            title = title,
            sourceUrl = sourceUrl,
            pageCount = pageCount,
            status = status,
            createdAt = createdAt,
        )
}
