package com.fukivo.app.ui.reader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fukivo.app.data.analysis.ChapterAnalysisRepository
import com.fukivo.app.data.local.PageDao
import com.fukivo.app.data.render.RenderPatchGenerator
import com.fukivo.app.data.translation.TranslationSettingsStore
import com.fukivo.app.domain.analysis.BubbleBox
import com.fukivo.app.domain.analysis.BubbleId
import com.fukivo.app.domain.analysis.BubbleType
import com.fukivo.app.domain.analysis.DetectedBubble
import com.fukivo.app.domain.analysis.DetectionSource
import com.fukivo.app.domain.analysis.StitchedBubble
import com.fukivo.app.domain.render.CleanMethod
import com.fukivo.app.domain.translation.TranslationSettings
import com.fukivo.app.R
import com.fukivo.app.ui.locale.AppLocaleManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class EditorPreview(
    val bubbleId: String,
    val patchBitmap: Bitmap,
    val maskBitmap: Bitmap,
    val cropRect: BubbleBox,
    val innerRect: BubbleBox,
    val clipRect: BubbleBox,
    val lines: List<String>,
    val fontSizeSp: Float,
    val lineSpacing: Float,
    val isOverflow: Boolean,
)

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
    /** 10-b önizleme durumu (harici API çağrısı olmadan mevcut metinle). */
    val previewEnabled: Boolean = false,
    val showMask: Boolean = false,
    val preview: EditorPreview? = null,
    val previewInProgress: Boolean = false,
    val previewError: String? = null,
    val overlayFont: com.fukivo.app.domain.translation.TranslationFont =
        com.fukivo.app.domain.translation.TranslationFont.PATRICK_HAND,
) {
    val selected: DetectedBubble? get() = bubbles.firstOrNull { it.id == selectedId }
}

/** Tam ekran baloncuk düzenleyici ViewModel'i. */
@HiltViewModel
class PageBubbleEditorViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: ChapterAnalysisRepository,
    private val pageDao: PageDao,
    private val renderPatchGenerator: RenderPatchGenerator? = null,
    private val translationSettingsStore: TranslationSettingsStore? = null,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private fun str(id: Int): String = AppLocaleManager.localizedContext(context).getString(id)

    private val chapterId: Long = savedStateHandle.get<Long>("chapterId") ?: 0L
    private val pageIndexArg: Int = savedStateHandle.get<Int>("pageIndex") ?: 0
    private val pagePathArg: String = savedStateHandle.get<String>("pagePath").orEmpty()

    private val _state = MutableStateFlow(PageBubbleEditorUiState())
    val state: StateFlow<PageBubbleEditorUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch { load() }
        translationSettingsStore?.let { store ->
            viewModelScope.launch {
                store.settings.collect { settings ->
                    _state.update { it.copy(overlayFont = settings.overlayFont) }
                }
            }
        }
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
                            it.copy(isLoading = false, error = str(R.string.bubble_editor_page_not_found))
                        }
                        return
                    }
                resolvedPath = page.originalPath
                resolvedIndex = page.index
                width = page.width
                height = page.height
            } else {
                _state.update { it.copy(isLoading = false, error = str(R.string.bubble_editor_page_not_found)) }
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
                it.copy(isLoading = false, error = throwable.message ?: str(R.string.bubble_editor_page_load_failed))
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
        _state.update { it.copy(selectedId = id, preview = null, previewError = null) }
        if (id != null && _state.value.previewEnabled) refreshPreview()
    }

    fun setPreviewEnabled(enabled: Boolean) {
        _state.update { it.copy(previewEnabled = enabled) }
        if (enabled) refreshPreview()
    }

    fun setShowMask(show: Boolean) {
        _state.update { it.copy(showMask = show) }
    }

    fun setManualFontSize(id: String, sizeSp: Float?) {
        val bubble = _state.value.bubbles.firstOrNull { it.id == id } ?: return
        val updated = bubble.copy(manualFontSizeSp = sizeSp?.takeIf { it > 0f }, isManual = true)
        updateBubbleLocal(updated)
        persistBubble(updated)
        if (_state.value.previewEnabled) refreshPreview()
    }

    fun setCleanMethod(id: String, method: CleanMethod) {
        val bubble = _state.value.bubbles.firstOrNull { it.id == id } ?: return
        val updated = bubble.copy(
            manualCleanMethod = if (method == CleanMethod.AUTO) null else method,
            isManual = true,
        )
        updateBubbleLocal(updated)
        persistBubble(updated)
        if (_state.value.previewEnabled) refreshPreview()
    }

    /** Seçili kutu için temizleme/yerleştirme önizlemesi üretir (ağ çağrısı yok). */
    fun refreshPreview() {
        val generator = renderPatchGenerator ?: run {
            _state.update { it.copy(previewError = str(R.string.bubble_editor_preview_unavailable)) }
            return
        }
        val bubble = _state.value.selected ?: run {
            _state.update { it.copy(previewError = str(R.string.bubble_editor_select_box_first)) }
            return
        }
        _state.update { it.copy(previewInProgress = true, previewError = null) }
        viewModelScope.launch {
            try {
                val settings = translationSettingsStore?.current() ?: TranslationSettings.DEFAULTS
                val text = bubble.translateOverride ?: bubble.translatedText ?: bubble.ocrText
                    ?: str(R.string.bubble_editor_sample_text)
                val generated = generator.generate(bubble, settings, textOverride = text)
                if (generated == null) {
                    _state.update {
                        it.copy(
                            previewInProgress = false,
                            preview = null,
                            previewError = str(R.string.bubble_editor_not_rendered),
                        )
                    }
                    return@launch
                }
                _state.update { state ->
                    if (state.selectedId != bubble.id) {
                        state.copy(previewInProgress = false)
                    } else {
                        state.copy(
                            previewInProgress = false,
                            previewError = null,
                            preview = EditorPreview(
                                bubbleId = bubble.id,
                                patchBitmap = generated.patchBitmap,
                                maskBitmap = generated.maskBitmap,
                                cropRect = generated.cropRect,
                                innerRect = generated.patch.innerBox,
                                clipRect = generated.typeset?.clipRect ?: generated.patch.innerBox,
                                lines = generated.typeset?.lines ?: emptyList(),
                                fontSizeSp = generated.typeset?.fontSizeSp ?: generated.patch.fontSizeSp,
                                lineSpacing = generated.typeset?.lineSpacing ?: 1f,
                                isOverflow = generated.typeset?.isOverflow ?: false,
                            ),
                        )
                    }
                }
            } catch (throwable: Throwable) {
                _state.update {
                    it.copy(
                        previewInProgress = false,
                        previewError = throwable.message ?: str(R.string.bubble_editor_preview_failed),
                    )
                }
            }
        }
    }

    /** Maske bitmap'ini yarı saydam kırmızıya boyar (önizleme gösterimi). */
    fun tintedMaskBitmap(): Bitmap? {
        val mask = _state.value.preview?.maskBitmap ?: return null
        val w = mask.width
        val h = mask.height
        val src = IntArray(w * h)
        mask.getPixels(src, 0, w, 0, 0, w, h)
        val out = IntArray(w * h)
        for (i in src.indices) {
            out[i] = if (src[i] == 0xFFFFFFFF.toInt()) {
                android.graphics.Color.argb(170, 255, 0, 0)
            } else {
                0
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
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
        if (_state.value.previewEnabled && _state.value.selectedId == bubble.id) {
            refreshPreview()
        }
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
