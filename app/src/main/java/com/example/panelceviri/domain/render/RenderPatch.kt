package com.example.panelceviri.domain.render

import com.example.panelceviri.domain.analysis.BubbleBox

/** Temizleme yöntemi zorlaması: AUTO otomatik karar, SOLID baskın renkle doldurma, TELEA OpenCV inpaint, LAMA AI onarım. */
enum class CleanMethod {
    AUTO, SOLID, TELEA, LAMA;

    companion object {
        fun fromStorage(value: String?): CleanMethod =
            entries.firstOrNull { it.name == value } ?: AUTO
    }
}

/** Yerleştirme hesabında baloncuğun geometrik kimliği (elips köşe doğrulaması için). */
enum class BubbleShapeKind {
    OVAL_BUBBLE, ELLIPSE, RECTANGLE;

    companion object {
        fun fromStorage(value: String?): BubbleShapeKind =
            entries.firstOrNull { it.name == value } ?: RECTANGLE
    }
}

/** Okuyucu katman anahtarı: orijinal / yalnızca temizlenmiş / yerleştirilmiş. */
enum class RenderLayerMode {
    ORIGINAL, CLEANED, RENDERED;
}

/**
 * Render yaması kaydı (Room v9 `render_patches`). [patchKey] `bubble:<id>` veya
 * `stitch:<groupId>:<pageIndex>` biçimindedir. Yama dosyası alpha kanallı WebP'dir;
 * orijinal sayfa görseli asla değiştirilmez.
 */
data class RenderPatch(
    val patchKey: String,
    val chapterId: Long? = null,
    val pagePath: String,
    val pageIndex: Int,
    val box: BubbleBox,
    val innerBox: BubbleBox,
    val patchFilePath: String,
    val inputHash: String,
    val fontSizeSp: Float = 0f,
    val isOverflow: Boolean = false,
    val cleanMethod: CleanMethod = CleanMethod.AUTO,
    val updatedAt: Long = 0L,
) {
    companion object {
        fun bubbleKey(bubbleId: String): String = "bubble:$bubbleId"
        fun stitchKey(groupId: String, pageIndex: Int): String = "stitch:$groupId:$pageIndex"
    }
}
