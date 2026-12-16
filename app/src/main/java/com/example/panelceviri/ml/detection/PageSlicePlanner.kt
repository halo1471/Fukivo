package com.example.panelceviri.ml.detection

/**
 * Sayfa dilimi. [touchesPageTop]/[touchesPageBottom] yalnız gerçek sayfa
 * kenarları için true olur; dilim kenarları ayrıca [touchesInternalTop] ve
 * [touchesInternalBottom] ile işaretlenir ve asla sayfa kenarı sayılmaz.
 */
data class PageSlicePlan(
    val originY: Int,
    val height: Int,
    val pageHeight: Int,
) {
    val bottom: Int get() = originY + height
    val touchesPageTop: Boolean get() = originY == 0
    val touchesPageBottom: Boolean get() = bottom >= pageHeight
    val touchesInternalTop: Boolean get() = originY > 0
    val touchesInternalBottom: Boolean get() = bottom < pageHeight
}

/**
 * Uzun sayfaları 1000 px dilimler + 300 px bindirme ile böler.
 * 720-800 px genişlikteki manhwa dilimleri 640x640 stretch'te aşırı dikey
 * ezilme yaşamaz (~1:1.3 oran, ogkalu RT-DETR eğitim dağılımına yakın).
 */
object PageSlicePlanner {

    const val SLICE_HEIGHT_PX = 1000
    const val OVERLAP_PX = 300

    /** Parça sınırında koşullu dikiş penceresi (± px). Sadece gerçek dikiş çizgisi çevresi. */
    const val SEAM_WINDOW_PX = 80

    fun plan(pageWidth: Int, pageHeight: Int): List<PageSlicePlan> {
        require(pageWidth > 0 && pageHeight > 0) { "Geçerli sayfa boyutu gerekli: ${pageWidth}x$pageHeight" }
        if (pageHeight <= SLICE_HEIGHT_PX) {
            return listOf(PageSlicePlan(originY = 0, height = pageHeight, pageHeight = pageHeight))
        }
        val step = SLICE_HEIGHT_PX - OVERLAP_PX
        val result = mutableListOf<PageSlicePlan>()
        var origin = 0
        while (origin < pageHeight) {
            val height = minOf(SLICE_HEIGHT_PX, pageHeight - origin)
            result += PageSlicePlan(originY = origin, height = height, pageHeight = pageHeight)
            if (origin + height >= pageHeight) break
            origin += step
        }
        return result
    }

    /** İç dilim sınırlarının sayfa koordinatları (dikiş merkezleri). */
    fun internalSeams(pageHeight: Int, pageWidth: Int = 0): List<Int> =
        plan(pageWidth.coerceAtLeast(1), pageHeight)
            .filter { it.touchesInternalTop }
            .map { it.originY }

    /** Bir kutu, verilen dikişin ±[SEAM_WINDOW_PX] penceresi içinde mi? */
    fun intersectsSeamWindow(boxTop: Int, boxBottom: Int, seamY: Int): Boolean =
        boxBottom >= seamY - SEAM_WINDOW_PX && boxTop <= seamY + SEAM_WINDOW_PX
}
