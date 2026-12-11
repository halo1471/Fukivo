package com.example.panelceviri.ui.reader

import android.graphics.BitmapFactory
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.panelceviri.data.analysis.ChapterAnalysisRepository
import com.example.panelceviri.data.local.PageDao
import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.BubbleId
import com.example.panelceviri.domain.analysis.BubbleType
import com.example.panelceviri.domain.analysis.DetectedBubble
import com.example.panelceviri.domain.analysis.DetectionSource
import com.example.panelceviri.domain.analysis.StitchedBubble
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PageBubbleEditorUiState(
    val chapterId: Long = 0L,
    val pageIndex: Int = 0,
    val pagePath: String = "",
    val pageWidth: Int = 0,
    val pageHeight: Int = 0,
    val bubbles: List<DetectedBubble> = emptyList(),
    val stitches: List<StitchedBubble> = emptyList(),
    val isApproved: Boolean = false,
    val selectedId: String? = null,
    val isLoading: Boolean = true,
    val error: String? = null,
) {
    val selected: DetectedBubble? get() = bubbles.firstOrNull { it.id == selectedId }
}

/** Tam ekran baloncuk düzenleyici ViewModel'i. */
@HiltViewModel
class PageBubbleEditorViewModel @Inject constructor(
    private val repository: ChapterAnalysisRepository,
    private val pageDao: PageDao,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val chapterId: Long = savedStateHandle.get<Long>("chapterId") ?: 0L
    private val pageIndexArg: Int = savedStateHandle.get<Int>("pageIndex") ?: 0
    private val pagePathArg: String = savedStateHandle.get<String>("pagePath").orEmpty()

    private val _state = MutableStateFlow(PageBubbleEditorUiState())
    val state: StateFlow<PageBubbleEditorUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        try {
            val resolvedPath: String
            var resolvedIndex = pageIndexArg
            var width = 0
            var height = 0
            if (pagePathArg.isNotBlank()) {
                resolvedPath = pagePathArg
            } else if (chapterId > 0) {
                val pages = pageDao.getByChapter(chapterId)
                val page = pages.firstOrNull { it.index == pageIndexArg }
                    ?: pages.getOrNull(pageIndexArg - 1)
                    ?: pages.firstOrNull()
                    ?: run {
                        _state.update {
                            it.copy(isLoading = false, error = "Sayfa bulunamadı.")
                        }
                        return
                    }
                resolvedPath = page.originalPath
                resolvedIndex = page.index
                width = page.width
                height = page.height
            } else {
                _state.update { it.copy(isLoading = false, error = "Sayfa bulunamadı.") }
                return
            }
            if (width <= 0 || height <= 0) {
                val bounds = withContext(Dispatchers.IO) {
                    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(resolvedPath, options)
                    options.outWidth to options.outHeight
                }
                width = bounds.first.coerceAtLeast(1)
                height = bounds.second.coerceAtLeast(1)
            }
            val approved = repository.isPageApproved(resolvedPath)
            _state.value = PageBubbleEditorUiState(
                chapterId = chapterId,
                pageIndex = resolvedIndex,
                pagePath = resolvedPath,
                pageWidth = width,
                pageHeight = height,
                isApproved = approved,
                isLoading = false,
            )
            loadStitches()
            viewModelScope.launch {
                repository.observeBubblesByPage(resolvedPath).collect { bubbles ->
                    _state.update { current ->
                        current.copy(
                            bubbles = bubbles,
                            selectedId = current.selectedId?.takeIf { id ->
                                bubbles.any { it.id == id }
                            },
                        )
                    }
                }
            }
        } catch (throwable: Throwable) {
            _state.update {
                it.copy(isLoading = false, error = throwable.message ?: "Sayfa yüklenemedi.")
            }
        }
    }

    private suspend fun loadStitches() {
        if (chapterId <= 0) return
        val stitches = repository.getStitches(chapterId).map { entity ->
            StitchedBubble(
                groupId = entity.groupId,
                chapterId = entity.chapterId,
                parts = repository.decodeStitchParts(entity),
                combinedOcrText = entity.combinedOcrText,
                ocrRawText = entity.ocrRawText,
                isApproved = entity.isApproved,
                isManual = entity.isManual,
            )
        }
        _state.update { it.copy(stitches = stitches) }
    }

    fun select(id: String?) {
        _state.update { it.copy(selectedId = id) }
    }

    fun updateBubbleLocal(bubble: DetectedBubble) {
        _state.update { current ->
            current.copy(
                bubbles = current.bubbles.map { if (it.id == bubble.id) bubble else it },
            )
        }
    }

    fun persistBubble(bubble: DetectedBubble) {
        viewModelScope.launch { runCatching { repository.saveBubble(bubble) } }
    }

    fun addBubble() {
        val current = _state.value
        if (current.pageWidth <= 0 || current.pageHeight <= 0) return
        val width = (current.pageWidth / 3).coerceAtLeast(80)
        val height = (current.pageHeight / 14).coerceAtLeast(48)
        val left = ((current.pageWidth - width) / 2).coerceIn(0, current.pageWidth)
        val top = ((current.pageHeight - height) / 2).coerceIn(0, current.pageHeight)
        val box = BubbleBox.of(left, top, left + width, top + height)
        val bubble = DetectedBubble(
            id = BubbleId.stableId(current.pagePath, box),
            chapterId = current.chapterId.takeIf { it > 0 },
            pagePath = current.pagePath,
            pageIndex = current.pageIndex,
            box = box,
            type = BubbleType.FREE_TEXT,
            detectionSource = DetectionSource.MANUAL,
            score = 1f,
            isManual = true,
        )
        _state.update {
            it.copy(
                bubbles = (it.bubbles.filter { existing -> existing.id != bubble.id } + bubble)
                    .sortedBy { it.readingOrder },
                selectedId = bubble.id,
            )
        }
        persistBubble(bubble)
    }

    fun deleteBubble(id: String) {
        _state.update { current ->
            current.copy(
                bubbles = current.bubbles.filter { it.id != id },
                selectedId = current.selectedId?.takeIf { it != id },
            )
        }
        viewModelScope.launch { runCatching { repository.deleteBubble(id) } }
    }

    fun changeType(id: String, type: BubbleType) {
        _state.update { current ->
            current.copy(bubbles = current.bubbles.map { bubble ->
                if (bubble.id == id) bubble.copy(type = type, manualType = type, isManual = true)
                else bubble
            })
        }
        viewModelScope.launch { runCatching { repository.setBubbleManualType(id, type) } }
    }

    fun setIgnored(id: String, ignored: Boolean) {
        _state.update { current ->
            current.copy(bubbles = current.bubbles.map { bubble ->
                if (bubble.id == id) bubble.copy(isIgnored = ignored) else bubble
            })
        }
        viewModelScope.launch { runCatching { repository.setBubbleIgnored(id, ignored) } }
    }

    fun revertToRawText(id: String) {
        val bubble = _state.value.bubbles.firstOrNull { it.id == id } ?: return
        val raw = bubble.ocrRawText ?: return
        val updated = bubble.copy(ocrText = raw)
        updateBubbleLocal(updated)
        persistBubble(updated)
    }

    fun togglePageApproved() {
        val current = _state.value
        val approved = !current.isApproved
        _state.update { it.copy(isApproved = approved) }
        viewModelScope.launch {
            runCatching {
                repository.setPageApproved(
                    pagePath = current.pagePath,
                    chapterId = current.chapterId.takeIf { it > 0 },
                    approved = approved,
                )
            }
        }
    }

    fun approveStitch(groupId: String, approved: Boolean) {
        _state.update { current ->
            current.copy(stitches = current.stitches.map { stitch ->
                if (stitch.groupId == groupId) stitch.copy(isApproved = approved) else stitch
            })
        }
        viewModelScope.launch { runCatching { repository.approveStitch(groupId, approved) } }
    }

    fun deleteStitch(groupId: String) {
        _state.update { current ->
            current.copy(stitches = current.stitches.filter { it.groupId != groupId })
        }
        viewModelScope.launch { runCatching { repository.deleteStitch(groupId) } }
    }
}
