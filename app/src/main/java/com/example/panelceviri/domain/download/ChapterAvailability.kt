package com.example.panelceviri.domain.download

/**
 * Indirilmis bir bolumun kaynak kurulu olmadan da kullanilabilirligi.
 *
 * [canRead]: sayfalar kutuphanede kayitli oldugu icin eklenti olmadan okunur.
 * [canDownload]: yeniden indirmek uzanti kaynagini gerektirir.
 */
data class ChapterAvailability(
    val canRead: Boolean,
    val canDownload: Boolean,
) {
    companion object {
        fun of(pageCount: Int, sourceInstalled: Boolean): ChapterAvailability =
            ChapterAvailability(
                canRead = pageCount > 0,
                canDownload = sourceInstalled,
            )
    }
}
