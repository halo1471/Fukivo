package com.example.panelceviri.domain.capture

/**
 * Sayfa kapsayıcısı tespitinin Kotlin tarafındaki kuralları. Asıl DOM taraması
 * `assets/capture.js` içinde yapılır; burada sıralama ve mod kararları test
 * edilebilir biçimde tutulur.
 */
object CapturePageLayout {

    /** Otomatik sayfa listesi sayılması için gereken en az tekrar eden kardeş sayısı. */
    const val MIN_REPEATED_SIBLINGS = 3

    fun isPageList(candidateCount: Int): Boolean = candidateCount >= MIN_REPEATED_SIBLINGS

    /**
     * Sayfa kapsayıcıları `data-page` değerine göre, yoksa DOM sırasına göre dizilir.
     * Hiçbirinde `data-page` yoksa tamamen DOM sırası korunur.
     */
    fun orderPages(entries: List<PageEntry>): List<PageEntry> {
        if (entries.isEmpty()) return emptyList()
        return if (entries.any { it.dataPage != null }) {
            entries.sortedWith(
                compareBy<PageEntry>({ it.dataPage ?: Int.MAX_VALUE }, { it.domIndex }),
            )
        } else {
            entries.sortedBy { it.domIndex }
        }
    }

    /**
     * Tek bir `data-page` sayfası görünüyorsa site sayfalı moddadır; iki veya daha
     * fazla sayfa varsa uzun şerit (strip) modu kabul edilir.
     */
    fun detectReadingMode(pageCount: Int, hasDataPage: Boolean): CaptureReadingMode = when {
        pageCount <= 0 -> CaptureReadingMode.UNKNOWN
        pageCount == 1 && hasDataPage -> CaptureReadingMode.PAGED
        pageCount >= 2 -> CaptureReadingMode.STRIP
        else -> CaptureReadingMode.UNKNOWN
    }

    data class PageEntry(
        val domIndex: Int,
        val dataPage: Int? = null,
    )
}

enum class CaptureReadingMode {
    STRIP,
    PAGED,
    UNKNOWN,
    ;

    companion object {
        fun fromWire(value: String?): CaptureReadingMode = when (value?.trim()?.lowercase()) {
            "strip" -> STRIP
            "paged" -> PAGED
            else -> UNKNOWN
        }
    }
}
