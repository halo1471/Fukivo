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
 * Uzun sayfaları 1500 px dilimler + 500 px bindirme ile böler.
 * Aynı sayfadaki dilimler arası iç dikiş, sayfalar arası birleştirmeden ayrıdır.
 */
object PageSlicePlanner {

    const val SLICE_HEIGHT_PX = 1500
    const val OVERLAP_PX = 500

    /** Parça sınırında koşullu dikiş penceresi (± px). */
    const val SEAM_WINDOW_PX = 400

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
