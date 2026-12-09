package com.example.panelceviri.data.settings

import com.example.panelceviri.domain.reader.ReaderBackgroundMode
import com.example.panelceviri.domain.reader.ReaderReadingMode
import com.example.panelceviri.domain.reader.ReaderScreenOrientation
import com.example.panelceviri.domain.reader.ReaderSettings
import com.example.panelceviri.domain.reader.ReaderSettingsOverride
import com.example.panelceviri.domain.reader.ReaderTapZone
import com.example.panelceviri.domain.reader.ReaderTransitionAnimation
import kotlinx.serialization.Serializable

/** DataStore JSON DTO'su. Domain modelleri Android/serialization bağımsız kalır. */
@Serializable
internal data class ReaderSettingsDto(
    val readingMode: String = ReaderReadingMode.DEFAULT.name,
    val minWidthPercent: Int = 100,
    val disableZoom: Boolean = false,
    val disableDoubleTapZoom: Boolean = false,
    val screenOrientation: String = ReaderScreenOrientation.DEFAULT.name,
    val cropBorders: Boolean = false,
    val backgroundMode: String = ReaderBackgroundMode.AUTO.name,
    val keepScreenOn: Boolean = true,
    val fullscreen: Boolean = false,
    val showPageNumber: Boolean = true,
    val tapZone: String = ReaderTapZone.OFF.name,
    val invertTapZones: Boolean = false,
    val volumeKeysNavigate: Boolean = false,
    val transitionAnimation: String = ReaderTransitionAnimation.FADE.name,
    val warnOnChapterTransition: Boolean = true,
    val brightness: Float = 0f,
    val grayscale: Boolean = false,
    val invertColors: Boolean = false,
    val overlayRed: Float = 0f,
    val overlayGreen: Float = 0f,
    val overlayBlue: Float = 0f,
    val overlayAlpha: Float = 0f,
)

@Serializable
internal data class ReaderSettingsOverrideDto(
    val readingMode: String? = null,
    val minWidthPercent: Int? = null,
    val disableZoom: Boolean? = null,
    val disableDoubleTapZoom: Boolean? = null,
    val screenOrientation: String? = null,
    val cropBorders: Boolean? = null,
    val backgroundMode: String? = null,
    val keepScreenOn: Boolean? = null,
    val fullscreen: Boolean? = null,
    val showPageNumber: Boolean? = null,
    val tapZone: String? = null,
    val invertTapZones: Boolean? = null,
    val volumeKeysNavigate: Boolean? = null,
    val transitionAnimation: String? = null,
    val warnOnChapterTransition: Boolean? = null,
    val brightness: Float? = null,
    val grayscale: Boolean? = null,
    val invertColors: Boolean? = null,
    val overlayRed: Float? = null,
    val overlayGreen: Float? = null,
    val overlayBlue: Float? = null,
    val overlayAlpha: Float? = null,
)

internal fun ReaderSettings.toDto(): ReaderSettingsDto {
    val n = normalized()
    return ReaderSettingsDto(
        readingMode = n.readingMode.name,
        minWidthPercent = n.minWidthPercent,
        disableZoom = n.disableZoom,
        disableDoubleTapZoom = n.disableDoubleTapZoom,
        screenOrientation = n.screenOrientation.name,
        cropBorders = n.cropBorders,
        backgroundMode = n.backgroundMode.name,
        keepScreenOn = n.keepScreenOn,
        fullscreen = n.fullscreen,
        showPageNumber = n.showPageNumber,
        tapZone = n.tapZone.name,
        invertTapZones = n.invertTapZones,
        volumeKeysNavigate = n.volumeKeysNavigate,
        transitionAnimation = n.transitionAnimation.name,
        warnOnChapterTransition = n.warnOnChapterTransition,
        brightness = n.brightness,
        grayscale = n.grayscale,
        invertColors = n.invertColors,
        overlayRed = n.overlayRed,
        overlayGreen = n.overlayGreen,
        overlayBlue = n.overlayBlue,
        overlayAlpha = n.overlayAlpha,
    )
}

internal fun ReaderSettingsDto.toDomain(): ReaderSettings = ReaderSettings(
    readingMode = readingMode.toEnum(ReaderReadingMode.DEFAULT),
    minWidthPercent = minWidthPercent,
    disableZoom = disableZoom,
    disableDoubleTapZoom = disableDoubleTapZoom,
    screenOrientation = screenOrientation.toEnum(ReaderScreenOrientation.DEFAULT),
    cropBorders = cropBorders,
    backgroundMode = backgroundMode.toEnum(ReaderBackgroundMode.AUTO),
    keepScreenOn = keepScreenOn,
    fullscreen = fullscreen,
    showPageNumber = showPageNumber,
    tapZone = tapZone.toEnum(ReaderTapZone.OFF),
    invertTapZones = invertTapZones,
    volumeKeysNavigate = volumeKeysNavigate,
    transitionAnimation = transitionAnimation.toEnum(ReaderTransitionAnimation.FADE),
    warnOnChapterTransition = warnOnChapterTransition,
    brightness = brightness,
    grayscale = grayscale,
    invertColors = invertColors,
    overlayRed = overlayRed,
    overlayGreen = overlayGreen,
    overlayBlue = overlayBlue,
    overlayAlpha = overlayAlpha,
).normalized()

internal fun ReaderSettingsOverride.toDto(): ReaderSettingsOverrideDto = ReaderSettingsOverrideDto(
    readingMode = readingMode?.name,
    minWidthPercent = minWidthPercent,
    disableZoom = disableZoom,
    disableDoubleTapZoom = disableDoubleTapZoom,
    screenOrientation = screenOrientation?.name,
    cropBorders = cropBorders,
    backgroundMode = backgroundMode?.name,
    keepScreenOn = keepScreenOn,
    fullscreen = fullscreen,
    showPageNumber = showPageNumber,
    tapZone = tapZone?.name,
    invertTapZones = invertTapZones,
    volumeKeysNavigate = volumeKeysNavigate,
    transitionAnimation = transitionAnimation?.name,
    warnOnChapterTransition = warnOnChapterTransition,
    brightness = brightness,
    grayscale = grayscale,
    invertColors = invertColors,
    overlayRed = overlayRed,
    overlayGreen = overlayGreen,
    overlayBlue = overlayBlue,
    overlayAlpha = overlayAlpha,
)

internal fun ReaderSettingsOverrideDto.toDomain(): ReaderSettingsOverride = ReaderSettingsOverride(
    readingMode = readingMode?.toEnum(ReaderReadingMode.DEFAULT),
    minWidthPercent = minWidthPercent,
    disableZoom = disableZoom,
    disableDoubleTapZoom = disableDoubleTapZoom,
    screenOrientation = screenOrientation?.toEnum(ReaderScreenOrientation.DEFAULT),
    cropBorders = cropBorders,
    backgroundMode = backgroundMode?.toEnum(ReaderBackgroundMode.AUTO),
    keepScreenOn = keepScreenOn,
    fullscreen = fullscreen,
    showPageNumber = showPageNumber,
    tapZone = tapZone?.toEnum(ReaderTapZone.OFF),
    invertTapZones = invertTapZones,
    volumeKeysNavigate = volumeKeysNavigate,
    transitionAnimation = transitionAnimation?.toEnum(ReaderTransitionAnimation.FADE),
    warnOnChapterTransition = warnOnChapterTransition,
    brightness = brightness,
    grayscale = grayscale,
    invertColors = invertColors,
    overlayRed = overlayRed,
    overlayGreen = overlayGreen,
    overlayBlue = overlayBlue,
    overlayAlpha = overlayAlpha,
)

private inline fun <reified T : Enum<T>> String?.toEnum(default: T): T =
    this?.let { value -> runCatching { enumValueOf<T>(value) }.getOrNull() } ?: default
