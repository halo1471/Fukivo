package com.example.panelceviri.domain.reader

/** Okuyucu sayfa düzeni. [DEFAULT] mevcut sürekli dikey şerit davranışıdır. */
enum class ReaderReadingMode {
    DEFAULT,
    PAGED_LTR,
    PAGED_RTL,
    PAGED_VERTICAL,
    LONG_STRIP,
    SPACED_LONG_STRIP,
    ;
}

/**
 * Ekran yönü tercihi. Android `ActivityInfo` karşılığı UI katmanında çözülür;
 * domain yalnızca anlamsal değeri taşır.
 */
enum class ReaderScreenOrientation {
    DEFAULT,
    FREE,
    PORTRAIT,
    LANDSCAPE,
    LOCKED_PORTRAIT,
    LOCKED_LANDSCAPE,
    REVERSE_PORTRAIT,
    ;
}

/** Okuyucu arka planı. [AUTO] mevcut tema modunu (SYSTEM/LIGHT/DARK) izler. */
enum class ReaderBackgroundMode {
    AUTO,
    BLACK,
    WHITE,
    GRAY,
    ;
}

/** Dokunma bölgeleri düzeni. [OFF] her dokunuşta araç çubuğunu aç/kapa yapar (mevcut davranış). */
enum class ReaderTapZone {
    OFF,
    KINDLE,
    L,
    EDGE,
    ;
}

/** Programatik sayfa geçişi animasyonu. */
enum class ReaderTransitionAnimation {
    NONE,
    FADE,
    SLIDE,
    ;
}

/** Tam (çözülmüş) okuyucu ayarları. */
data class ReaderSettings(
    val readingMode: ReaderReadingMode = ReaderReadingMode.DEFAULT,
    val minWidthPercent: Int = 100,
    val disableZoom: Boolean = false,
    val disableDoubleTapZoom: Boolean = false,
    val screenOrientation: ReaderScreenOrientation = ReaderScreenOrientation.DEFAULT,
    val cropBorders: Boolean = false,
    val backgroundMode: ReaderBackgroundMode = ReaderBackgroundMode.AUTO,
    val keepScreenOn: Boolean = true,
    val fullscreen: Boolean = false,
    val showPageNumber: Boolean = true,
    val tapZone: ReaderTapZone = ReaderTapZone.OFF,
    val invertTapZones: Boolean = false,
    val volumeKeysNavigate: Boolean = false,
    val transitionAnimation: ReaderTransitionAnimation = ReaderTransitionAnimation.FADE,
    val warnOnChapterTransition: Boolean = true,
    val brightness: Float = 0f,
    val grayscale: Boolean = false,
    val invertColors: Boolean = false,
    val overlayRed: Float = 0f,
    val overlayGreen: Float = 0f,
    val overlayBlue: Float = 0f,
    val overlayAlpha: Float = 0f,
) {
    /** Sayısal alanları güvenli aralıklara çeker. */
    fun normalized(): ReaderSettings = copy(
        minWidthPercent = minWidthPercent.coerceIn(MIN_WIDTH_PERCENT, MAX_WIDTH_PERCENT),
        brightness = brightness.coerceIn(-1f, 1f),
        overlayRed = overlayRed.coerceIn(0f, 1f),
        overlayGreen = overlayGreen.coerceIn(0f, 1f),
        overlayBlue = overlayBlue.coerceIn(0f, 1f),
        overlayAlpha = overlayAlpha.coerceIn(0f, 1f),
    )

    companion object {
        const val MIN_WIDTH_PERCENT = 50
        const val MAX_WIDTH_PERCENT = 100

        /** Genel varsayılanlar. */
        val DEFAULTS: ReaderSettings = ReaderSettings()
    }
}

/** Seri bazlı geçersiz kılma. Her alan null ise genel ayarı miras alır. */
data class ReaderSettingsOverride(
    val readingMode: ReaderReadingMode? = null,
    val minWidthPercent: Int? = null,
    val disableZoom: Boolean? = null,
    val disableDoubleTapZoom: Boolean? = null,
    val screenOrientation: ReaderScreenOrientation? = null,
    val cropBorders: Boolean? = null,
    val backgroundMode: ReaderBackgroundMode? = null,
    val keepScreenOn: Boolean? = null,
    val fullscreen: Boolean? = null,
    val showPageNumber: Boolean? = null,
    val tapZone: ReaderTapZone? = null,
    val invertTapZones: Boolean? = null,
    val volumeKeysNavigate: Boolean? = null,
    val transitionAnimation: ReaderTransitionAnimation? = null,
    val warnOnChapterTransition: Boolean? = null,
    val brightness: Float? = null,
    val grayscale: Boolean? = null,
    val invertColors: Boolean? = null,
    val overlayRed: Float? = null,
    val overlayGreen: Float? = null,
    val overlayBlue: Float? = null,
    val overlayAlpha: Float? = null,
) {
    fun isEmpty(): Boolean =
        readingMode == null && minWidthPercent == null && disableZoom == null &&
            disableDoubleTapZoom == null && screenOrientation == null && cropBorders == null &&
            backgroundMode == null && keepScreenOn == null && fullscreen == null &&
            showPageNumber == null && tapZone == null && invertTapZones == null &&
            volumeKeysNavigate == null && transitionAnimation == null &&
            warnOnChapterTransition == null && brightness == null && grayscale == null &&
            invertColors == null && overlayRed == null && overlayGreen == null &&
            overlayBlue == null && overlayAlpha == null

    /**
     * Düzenleme formundan gelen [patched] tam değeri, [previousEffective]'e göre
     * değişen alanları mevcut override'ın üzerine işler. Böylece seri modunda
     * yalnızca dokunulan alanlar override olur; diğerleri geneli miras almayı sürdürür.
     */
    fun mergedPatch(previousEffective: ReaderSettings, patched: ReaderSettings): ReaderSettingsOverride {
        val prev = previousEffective.normalized()
        val next = patched.normalized()
        return copy(
            readingMode = if (next.readingMode != prev.readingMode) next.readingMode else readingMode,
            minWidthPercent = if (next.minWidthPercent != prev.minWidthPercent) next.minWidthPercent else minWidthPercent,
            disableZoom = if (next.disableZoom != prev.disableZoom) next.disableZoom else disableZoom,
            disableDoubleTapZoom = if (next.disableDoubleTapZoom != prev.disableDoubleTapZoom) next.disableDoubleTapZoom else disableDoubleTapZoom,
            screenOrientation = if (next.screenOrientation != prev.screenOrientation) next.screenOrientation else screenOrientation,
            cropBorders = if (next.cropBorders != prev.cropBorders) next.cropBorders else cropBorders,
            backgroundMode = if (next.backgroundMode != prev.backgroundMode) next.backgroundMode else backgroundMode,
            keepScreenOn = if (next.keepScreenOn != prev.keepScreenOn) next.keepScreenOn else keepScreenOn,
            fullscreen = if (next.fullscreen != prev.fullscreen) next.fullscreen else fullscreen,
            showPageNumber = if (next.showPageNumber != prev.showPageNumber) next.showPageNumber else showPageNumber,
            tapZone = if (next.tapZone != prev.tapZone) next.tapZone else tapZone,
            invertTapZones = if (next.invertTapZones != prev.invertTapZones) next.invertTapZones else invertTapZones,
            volumeKeysNavigate = if (next.volumeKeysNavigate != prev.volumeKeysNavigate) next.volumeKeysNavigate else volumeKeysNavigate,
            transitionAnimation = if (next.transitionAnimation != prev.transitionAnimation) next.transitionAnimation else transitionAnimation,
            warnOnChapterTransition = if (next.warnOnChapterTransition != prev.warnOnChapterTransition) next.warnOnChapterTransition else warnOnChapterTransition,
            brightness = if (next.brightness != prev.brightness) next.brightness else brightness,
            grayscale = if (next.grayscale != prev.grayscale) next.grayscale else grayscale,
            invertColors = if (next.invertColors != prev.invertColors) next.invertColors else invertColors,
            overlayRed = if (next.overlayRed != prev.overlayRed) next.overlayRed else overlayRed,
            overlayGreen = if (next.overlayGreen != prev.overlayGreen) next.overlayGreen else overlayGreen,
            overlayBlue = if (next.overlayBlue != prev.overlayBlue) next.overlayBlue else overlayBlue,
            overlayAlpha = if (next.overlayAlpha != prev.overlayAlpha) next.overlayAlpha else overlayAlpha,
        )
    }
}

/** Etkili ayarı çözer: seri override alanları genelin üzerine yazılır. */
fun resolveReaderSettings(
    global: ReaderSettings,
    override: ReaderSettingsOverride?,
): ReaderSettings {
    val base = global.normalized()
    if (override == null) return base
    return ReaderSettings(
        readingMode = override.readingMode ?: base.readingMode,
        minWidthPercent = override.minWidthPercent ?: base.minWidthPercent,
        disableZoom = override.disableZoom ?: base.disableZoom,
        disableDoubleTapZoom = override.disableDoubleTapZoom ?: base.disableDoubleTapZoom,
        screenOrientation = override.screenOrientation ?: base.screenOrientation,
        cropBorders = override.cropBorders ?: base.cropBorders,
        backgroundMode = override.backgroundMode ?: base.backgroundMode,
        keepScreenOn = override.keepScreenOn ?: base.keepScreenOn,
        fullscreen = override.fullscreen ?: base.fullscreen,
        showPageNumber = override.showPageNumber ?: base.showPageNumber,
        tapZone = override.tapZone ?: base.tapZone,
        invertTapZones = override.invertTapZones ?: base.invertTapZones,
        volumeKeysNavigate = override.volumeKeysNavigate ?: base.volumeKeysNavigate,
        transitionAnimation = override.transitionAnimation ?: base.transitionAnimation,
        warnOnChapterTransition = override.warnOnChapterTransition ?: base.warnOnChapterTransition,
        brightness = override.brightness ?: base.brightness,
        grayscale = override.grayscale ?: base.grayscale,
        invertColors = override.invertColors ?: base.invertColors,
        overlayRed = override.overlayRed ?: base.overlayRed,
        overlayGreen = override.overlayGreen ?: base.overlayGreen,
        overlayBlue = override.overlayBlue ?: base.overlayBlue,
        overlayAlpha = override.overlayAlpha ?: base.overlayAlpha,
    ).normalized()
}
