package com.example.panelceviri.domain.reader

/** Dokunma/ses tuşu sonucunda okuyucuda yapılacak eylem. */
enum class ReaderTapAction {
    TOGGLE_CHROME,
    PREVIOUS,
    NEXT,
    PREVIOUS_CHAPTER,
    NEXT_CHAPTER,
    CONFIRM_PREVIOUS_CHAPTER,
    CONFIRM_NEXT_CHAPTER,
    NONE,
}

private enum class ReaderTapDirection { PREVIOUS, NEXT, CHROME }

/**
 * Dokunma bölgesi koordinat matrisi.
 *
 * - [ReaderTapZone.OFF]: her dokunuş araç çubuğunu aç/kapa yapar.
 * - KINDLE: sol üçte bir geri, ortası araç çubuğu, sağ üçte bir ileri.
 * - L: merkez dikdörtgen araç çubuğu; sol kolon + alt şerit geri, kalanı ileri.
 * - EDGE: dış %12 kenar bantları geri/ileri, ortası araç çubuğu.
 *
 * [invertTapZones] veya RTL okuma modu ileri/geri yönü takas eder; merkez her
 * zaman araç çubuğunu korur. İlk sayfada geri, son sayfada ileri bölüm
 * eylemine dönüşür; bölüm yoksa NONE. Uyarı açıksa bölüm eylemi CONFIRM olur.
 */
fun resolveReaderTapAction(
    zone: ReaderTapZone,
    invertTapZones: Boolean,
    isRtl: Boolean,
    normalizedX: Float,
    normalizedY: Float,
    isFirstPage: Boolean,
    isLastPage: Boolean,
    hasPreviousChapter: Boolean,
    hasNextChapter: Boolean,
    warnOnChapterTransition: Boolean,
): ReaderTapAction {
    val x = normalizedX.coerceIn(0f, 1f)
    val y = normalizedY.coerceIn(0f, 1f)
    var direction = when (zone) {
        ReaderTapZone.OFF -> ReaderTapDirection.CHROME
        ReaderTapZone.KINDLE -> when {
            x < 1f / 3f -> ReaderTapDirection.PREVIOUS
            x >= 2f / 3f -> ReaderTapDirection.NEXT
            else -> ReaderTapDirection.CHROME
        }

        ReaderTapZone.L -> when {
            x in 0.35f..0.65f && y in 0.35f..0.65f -> ReaderTapDirection.CHROME
            x < 0.35f || y > 0.65f -> ReaderTapDirection.PREVIOUS
            else -> ReaderTapDirection.NEXT
        }

        ReaderTapZone.EDGE -> when {
            x <= 0.12f -> ReaderTapDirection.PREVIOUS
            x >= 0.88f -> ReaderTapDirection.NEXT
            else -> ReaderTapDirection.CHROME
        }
    }
    if (invertTapZones xor isRtl) {
        direction = when (direction) {
            ReaderTapDirection.PREVIOUS -> ReaderTapDirection.NEXT
            ReaderTapDirection.NEXT -> ReaderTapDirection.PREVIOUS
            ReaderTapDirection.CHROME -> ReaderTapDirection.CHROME
        }
    }
    return when (direction) {
        ReaderTapDirection.CHROME -> ReaderTapAction.TOGGLE_CHROME
        ReaderTapDirection.PREVIOUS -> when {
            isFirstPage && hasPreviousChapter && warnOnChapterTransition ->
                ReaderTapAction.CONFIRM_PREVIOUS_CHAPTER

            isFirstPage && hasPreviousChapter -> ReaderTapAction.PREVIOUS_CHAPTER
            isFirstPage -> ReaderTapAction.NONE
            else -> ReaderTapAction.PREVIOUS
        }

        ReaderTapDirection.NEXT -> when {
            isLastPage && hasNextChapter && warnOnChapterTransition ->
                ReaderTapAction.CONFIRM_NEXT_CHAPTER

            isLastPage && hasNextChapter -> ReaderTapAction.NEXT_CHAPTER
            isLastPage -> ReaderTapAction.NONE
            else -> ReaderTapAction.NEXT
        }
    }
}

/** Ses tuşu yönü: VolumeUp önceki, VolumeDown sonraki sayfa. */
enum class ReaderVolumeDirection { PREVIOUS, NEXT }

fun readerVolumeDirection(isVolumeUp: Boolean): ReaderVolumeDirection =
    if (isVolumeUp) ReaderVolumeDirection.PREVIOUS else ReaderVolumeDirection.NEXT

/** Ses tuşu sınır eylemi; dokunma matrisiyle aynı bölüm/uyarı kurallarını izler. */
fun resolveReaderVolumeAction(
    direction: ReaderVolumeDirection,
    isFirstPage: Boolean,
    isLastPage: Boolean,
    hasPreviousChapter: Boolean,
    hasNextChapter: Boolean,
    warnOnChapterTransition: Boolean,
): ReaderTapAction = when (direction) {
    ReaderVolumeDirection.PREVIOUS -> when {
        isFirstPage && hasPreviousChapter && warnOnChapterTransition ->
            ReaderTapAction.CONFIRM_PREVIOUS_CHAPTER

        isFirstPage && hasPreviousChapter -> ReaderTapAction.PREVIOUS_CHAPTER
        isFirstPage -> ReaderTapAction.NONE
        else -> ReaderTapAction.PREVIOUS
    }

    ReaderVolumeDirection.NEXT -> when {
        isLastPage && hasNextChapter && warnOnChapterTransition ->
            ReaderTapAction.CONFIRM_NEXT_CHAPTER

        isLastPage && hasNextChapter -> ReaderTapAction.NEXT_CHAPTER
        isLastPage -> ReaderTapAction.NONE
        else -> ReaderTapAction.NEXT
    }
}
