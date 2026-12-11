package com.example.panelceviri.ui.reader

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import com.example.panelceviri.domain.analysis.BubbleBox
import kotlin.math.max
import kotlin.math.min

/**
 * Sayfa piksel koordinatları <-> ekran piksel koordinatları dönüşümü.
 * Baloncuk katmanı ve düzenleyici sürükle/boyutlandır bununla çalışır.
 */
data class ImageToScreenTransform(
    val pageWidth: Int,
    val pageHeight: Int,
    val displayedWidthPx: Float,
    val displayedHeightPx: Float,
    val offsetXPx: Float = 0f,
    val offsetYPx: Float = 0f,
) {
    val scaleX: Float get() = if (pageWidth > 0) displayedWidthPx / pageWidth else 0f
    val scaleY: Float get() = if (pageHeight > 0) displayedHeightPx / pageHeight else 0f

    fun pageToScreen(box: BubbleBox): Rect = Rect(
        left = offsetXPx + box.left * scaleX,
        top = offsetYPx + box.top * scaleY,
        right = offsetXPx + box.right * scaleX,
        bottom = offsetYPx + box.bottom * scaleY,
    )

    fun pagePointToScreen(x: Int, y: Int): Offset =
        Offset(offsetXPx + x * scaleX, offsetYPx + y * scaleY)

    fun screenToPage(offset: Offset): Offset = Offset(
        x = if (scaleX > 0f) (offset.x - offsetXPx) / scaleX else 0f,
        y = if (scaleY > 0f) (offset.y - offsetYPx) / scaleY else 0f,
    )

    fun screenDeltaToPageDelta(delta: Offset): Offset = Offset(
        x = if (scaleX > 0f) delta.x / scaleX else 0f,
        y = if (scaleY > 0f) delta.y / scaleY else 0f,
    )

    fun sizeToPage(size: Size): Pair<Int, Int> = Pair(
        if (scaleX > 0f) (size.width / scaleX).toInt() else 0,
        if (scaleY > 0f) (size.height / scaleY).toInt() else 0,
    )

    fun moveBox(box: BubbleBox, delta: Offset): BubbleBox {
        val pageDelta = screenDeltaToPageDelta(delta)
        val dx = pageDelta.x.toInt()
        val dy = pageDelta.y.toInt()
        val moved = BubbleBox.of(box.left + dx, box.top + dy, box.right + dx, box.bottom + dy)
        // Sayfa dışına taşmayı sınırla; taşan kutu kenara yapışır.
        val clampedLeft = moved.left.coerceIn(0, max(0, pageWidth - moved.width))
        val clampedTop = moved.top.coerceIn(0, max(0, pageHeight - moved.height))
        return BubbleBox.of(
            clampedLeft,
            clampedTop,
            clampedLeft + moved.width,
            clampedTop + moved.height,
        )
    }

    fun resizeBox(box: BubbleBox, delta: Offset, minSizePx: Int = 24): BubbleBox {
        val pageDelta = screenDeltaToPageDelta(delta)
        val right = (box.right + pageDelta.x.toInt()).coerceIn(box.left + minSizePx, pageWidth)
        val bottom = (box.bottom + pageDelta.y.toInt()).coerceIn(box.top + minSizePx, pageHeight)
        return BubbleBox(box.left, box.top, right, bottom)
    }

    companion object {
        /** Tam genişlik (webtoon) gösterimi: görüntü kutunun üstünden başlar. */
        fun fillWidth(pageWidth: Int, pageHeight: Int, containerWidthPx: Int): ImageToScreenTransform {
            val displayedHeight = if (pageWidth > 0) {
                containerWidthPx.toFloat() * pageHeight / pageWidth
            } else {
                0f
            }
            return ImageToScreenTransform(
                pageWidth = pageWidth,
                pageHeight = pageHeight,
                displayedWidthPx = containerWidthPx.toFloat(),
                displayedHeightPx = displayedHeight,
            )
        }

        /** Fit (sayfalama): görüntü merkeze oturur, harf boşlukları oluşur. */
        fun fit(pageWidth: Int, pageHeight: Int, containerWidthPx: Int, containerHeightPx: Int): ImageToScreenTransform {
            if (pageWidth <= 0 || pageHeight <= 0 || containerWidthPx <= 0 || containerHeightPx <= 0) {
                return ImageToScreenTransform(pageWidth, pageHeight, 0f, 0f)
            }
            val scale = min(
                containerWidthPx.toFloat() / pageWidth,
                containerHeightPx.toFloat() / pageHeight,
            )
            val displayedWidth = pageWidth * scale
            val displayedHeight = pageHeight * scale
            return ImageToScreenTransform(
                pageWidth = pageWidth,
                pageHeight = pageHeight,
                displayedWidthPx = displayedWidth,
                displayedHeightPx = displayedHeight,
                offsetXPx = (containerWidthPx - displayedWidth) / 2f,
                offsetYPx = (containerHeightPx - displayedHeight) / 2f,
            )
        }
    }
}
