package com.example.panelceviri.ui.reader

import com.example.panelceviri.domain.analysis.DetectedBubble
import com.example.panelceviri.domain.analysis.DetectionPipelineMode
import com.example.panelceviri.domain.detection.ModelInstallPlan
import com.example.panelceviri.domain.reader.ReaderSeriesKey
import com.example.panelceviri.domain.reader.ReaderSettings
import com.example.panelceviri.domain.reader.ReaderSettingsOverride
import com.example.panelceviri.domain.reader.ReaderThemeMode
import com.example.panelceviri.domain.render.RenderLayerMode
import com.example.panelceviri.domain.translation.EngineProfileSummary
import com.example.panelceviri.domain.translation.TranslationSettings

/** Tek bir sayfa. [index] Page tablosundaki 1 tabanlı sıra. */
enum class ReaderPageState { READY, PENDING, FAILED }

data class ReaderPage(
    val id: Long,
    val index: Int,
    val path: String,
    val width: Int,
    val height: Int,
    val pageState: ReaderPageState = ReaderPageState.READY,
    val cloudflare: Boolean = false,
    val message: String? = null,
) {
    /** 0 tabanlı LazyColumn konumu. */
    val position: Int get() = index - 1
}

enum class ReaderSourceKind { LOCAL, STREAM }

data class ReaderUiState(
    val chapterId: Long = 0L,
    val readerKey: String = "",
    val sourceKind: ReaderSourceKind = ReaderSourceKind.LOCAL,
    val chapterTitle: String = "",
    val pages: List<ReaderPage> = emptyList(),
    val currentIndex: Int = 0,
    val restoredPosition: Int = 0,
    /**
     * Kaldığı yerden devam etme geri yüklemesi sürerken true; bu sürede
     * [currentIndex] değişimleri ilerleme/geçmiş olarak yazılmaz (#43).
     */
    val isRestoringProgress: Boolean = false,
    val isLoading: Boolean = true,
    val toolbarVisible: Boolean = true,
    val fullscreen: Boolean = false,
    val themeMode: ReaderThemeMode = ReaderThemeMode.SYSTEM,
    /** Çözülmüş etkili okuyucu ayarları (genel + seri override). */
    val settings: ReaderSettings = ReaderSettings.DEFAULTS,
    val globalSettings: ReaderSettings = ReaderSettings.DEFAULTS,
    val seriesOverride: ReaderSettingsOverride? = null,
    val seriesKey: ReaderSeriesKey? = null,
    val hasNext: Boolean = false,
    val hasPrevious: Boolean = false,
    val nextChapterId: Long? = null,
    val previousChapterId: Long? = null,
    val error: String? = null,
    val cloudflare: Boolean = false,
    val translationSettings: TranslationSettings = TranslationSettings.DEFAULTS,
    val translationProfiles: List<EngineProfileSummary> = emptyList(),
    val translationGlossary: Map<String, String> = emptyMap(),
    /** Aşama 13.1: okuyucu içinden algılama modu seçimi (Ayarlar ile aynı store). */
    val detectionPipelineMode: DetectionPipelineMode = DetectionPipelineMode.ASCON_MLKIT,
    /** Baloncuk dışı/anlatı yazıları (text_free); varsayılan kapalı. */
    val includeTextFree: Boolean = false,
    /** Modeller kurulu mu; çiplerin seçilebilirliği için. */
    val detectionModeInstallable: Map<DetectionPipelineMode, Boolean> = emptyMap(),
    /**
     * true: temiz okuma (baloncuk katmanı kapalı, Kitap ikonu).
     * false: OCR/baloncuk katmanı açık (satır ortası tıklaması / analiz sonrası).
     */
    val cleanRead: Boolean = true,
    /** Debug analizi yapılan sayfanın baloncukları (sayfa başına). */
    val analysisBubbles: List<DetectedBubble> = emptyList(),
    val analysisPagePath: String? = null,
    val analysisPageIndex: Int? = null,
    val analysisDetectorName: String? = null,
    /** Son tarama tanı özeti (ADB'siz cihazda Ascon hatası/sayıları için). */
    val analysisDiagnostic: String? = null,
    val analysisDurationMs: Long? = null,
    val analysisInProgress: Boolean = false,
    val analysisError: String? = null,
    /**
     * Render katman anahtarı (10-b). cleanRead=true iken de çalışır:
     * yalnızca debug `BubbleOverlay` kutuları kapanır; bu katman ve basılı tutma
     * her iki modda da etkindir.
     */
    val renderLayerMode: RenderLayerMode = RenderLayerMode.ORIGINAL,
    /** Basılı tutulurken anlık orijinal gösteriliyor mu? */
    val showOriginalWhilePressed: Boolean = false,
    /**
     * Sayfa yolu -> üretilmiş render öğeleri. Görünen sayfa ve komşuları
     * birlikte tutulur; pencere dışına çıkan sayfalar haritadan çıkarılır ve
     * bitmap'ler GC'ye bırakılır (elle recycle **çağrılmaz**).
     */
    val renderItemsByPage: Map<String, List<TranslationRenderItem>> = emptyMap(),
    /** Şu anda çevirisi süren sayfanın yolu; üstte "Sayfa çevriliyor..." rozeti. */
    val translatingPagePath: String? = null,
    /** Okuyucuda tek seferlik bilgi/uyarı mesajı (Snackbar). */
    val translationNotice: String? = null,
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
