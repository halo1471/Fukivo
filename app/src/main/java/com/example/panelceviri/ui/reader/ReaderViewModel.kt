package com.example.panelceviri.ui.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.panelceviri.domain.reader.ChapterNavigator
import com.example.panelceviri.domain.reader.ReaderSettingsStore
import com.example.panelceviri.domain.reader.ReaderThemeMode
import com.example.panelceviri.domain.reader.ReadingProgressStore
import com.example.panelceviri.domain.repository.ReaderRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class ReaderViewModel @Inject constructor(
    private val readerRepository: ReaderRepository,
    private val readingProgressStore: ReadingProgressStore,
    private val readerSettingsStore: ReaderSettingsStore,
) : ViewModel() {

    private val _state = MutableStateFlow(ReaderUiState())
    val state: StateFlow<ReaderUiState> = _state.asStateFlow()

    /** Kullanıcı temayı değiştirdiyse ilk okuma sonucu onun üzerine yazmasın. */
    private var themeLoaded = false

    init {
        viewModelScope.launch {
            val savedMode = readerSettingsStore.themeMode()
            if (!themeLoaded) {
                _state.update { it.copy(themeMode = savedMode) }
            }
        }
    }

    fun load(chapterId: Long) {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, error = null, chapterId = chapterId) }
            val chapter = readerRepository.getChapter(chapterId)
            if (chapter == null) {
                _state.update {
                    it.copy(isLoading = false, error = "Bölüm bulunamadı")
                }
                return@launch
            }

            val pages = readerRepository.getPages(chapterId)
            val siblings = readerRepository.getSiblingChapters(chapterId)
            val saved = readingProgressStore.lastIndex(chapterId)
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

    /** Okuyucuyu aydınlık/karanlık mod arasında değiştirir ve tercihi saklar. */
    fun toggleTheme(currentlyDark: Boolean) {
        themeLoaded = true
        val newMode = if (currentlyDark) ReaderThemeMode.LIGHT else ReaderThemeMode.DARK
        _state.update { it.copy(themeMode = newMode) }
        viewModelScope.launch { readerSettingsStore.setThemeMode(newMode) }
    }

    /**
     * Tek dokunuş: araç çubuğunu ve tam ekranı birlikte değiştirir.
     * Tam ekrana geçerken araç çubuğu gizlenir, çıkarken geri gelir.
     */
    fun toggleChrome() {
        val newFullscreen = !_state.value.fullscreen
        _state.update {
            it.copy(
                fullscreen = newFullscreen,
                toolbarVisible = !newFullscreen,
            )
        }
    }

    private fun persist(position: Int) {
        val chapterId = _state.value.chapterId
        if (chapterId == 0L) return
        viewModelScope.launch {
            readingProgressStore.saveLastIndex(chapterId, position)
        }
    }
}
