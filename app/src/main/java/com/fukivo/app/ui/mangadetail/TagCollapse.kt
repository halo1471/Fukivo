package com.fukivo.app.ui.mangadetail

/** Verilen ölçülmüş tag genişliklerini satırlara paylaştırır. */
internal fun assignTagRows(
    itemWidthsPx: List<Int>,
    availableWidthPx: Int,
    spacingPx: Int,
): List<Int> {
    if (itemWidthsPx.isEmpty()) return emptyList()
    if (availableWidthPx <= 0) return List(itemWidthsPx.size) { Int.MAX_VALUE }
    val spacing = spacingPx.coerceAtLeast(0)
    val rows = ArrayList<Int>(itemWidthsPx.size)
    var row = 0
    var usedWidth = 0
    for (width in itemWidthsPx) {
        val needed = if (usedWidth == 0) width else usedWidth + spacing + width
        if (usedWidth != 0 && needed > availableWidthPx) {
            row++
            usedWidth = width
        } else {
            usedWidth = needed
        }
        rows += row
    }
    return rows
}

/** İlk [maxLines] satıra tam sığan tag sayısı; yarım kesilen tag sayılmaz. */
internal fun fitTagCountInLines(
    itemWidthsPx: List<Int>,
    availableWidthPx: Int,
    spacingPx: Int,
    maxLines: Int = 2,
): Int {
    if (maxLines <= 0) return 0
    return assignTagRows(itemWidthsPx, availableWidthPx, spacingPx).count { it < maxLines }
}
