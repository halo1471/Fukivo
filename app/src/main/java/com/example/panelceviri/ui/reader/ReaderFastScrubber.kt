package com.example.panelceviri.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

/** Dikey kesrin sayfa indeksine çevrimi (0 ile son sayfa arasında kenetlenir). */
internal fun scrubberPageForFraction(fraction: Float, pageCount: Int): Int {
    if (pageCount <= 1) return 0
    val clean = fraction.coerceIn(0f, 1f)
    return kotlin.math.round(clean * (pageCount - 1)).toInt().coerceIn(0, pageCount - 1)
}

/** Baş parmağın oran karşılıkları: [currentIndex] içindeki konumun kesri. */
internal fun scrubberFractionForPage(currentIndex: Int, pageCount: Int): Float {
    if (pageCount <= 1) return 0f
    return (currentIndex.toFloat() / (pageCount - 1)).coerceIn(0f, 1f)
}

/**
 * Sol kenarda gizlenebilir hızlı kaydırma çubuğu.
 *
 * Yalnızca çağıran koşulu sağladığında bileşik ağacı girer (araç çubuğu açık
 * ve birden çok sayfa var); gizliyken çizilmez ve dokunma almaz. Dikey
 * sürükleme veya dokunma, o konumdaki sayfaya atlama isteği üretir.
 */
@Composable
internal fun ReaderFastScrubber(
    currentIndex: Int,
    pageCount: Int,
    onPageSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (pageCount <= 1) return
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    val fraction = dragFraction ?: scrubberFractionForPage(currentIndex, pageCount)
    val trackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f)
    val thumbColor = MaterialTheme.colorScheme.primary

    Box(
        modifier = modifier
            .fillMaxHeight()
            .width(36.dp)
            .pointerInput(pageCount) {
                detectVerticalDragGestures(
                    onDragStart = { offset ->
                        val f = if (size.height > 0) offset.y / size.height else 0f
                        dragFraction = f.coerceIn(0f, 1f)
                        onPageSelected(scrubberPageForFraction(f, pageCount))
                    },
                    onVerticalDrag = { change, _ ->
                        val f = if (size.height > 0) change.position.y / size.height else 0f
                        dragFraction = f.coerceIn(0f, 1f)
                        onPageSelected(scrubberPageForFraction(f, pageCount))
                    },
                    onDragEnd = { dragFraction = null },
                    onDragCancel = { dragFraction = null },
                )
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .padding(start = 6.dp)
                .width(4.dp)
                .clip(CircleShape)
                .background(trackColor),
        )
        BoxWithFractionThumb(
            fraction = fraction,
            thumbColor = thumbColor,
        )
    }
}

@Composable
private fun BoxWithFractionThumb(fraction: Float, thumbColor: androidx.compose.ui.graphics.Color) {
    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier = Modifier.fillMaxSize(),
    ) {
        val travel = (maxHeight.value - 20f).coerceAtLeast(0f)
        Box(
            modifier = Modifier
                .offset(y = (travel * fraction).dp)
                .padding(start = 1.dp)
                .size(width = 14.dp, height = 20.dp)
                .clip(CircleShape)
                .background(thumbColor),
        )
    }
}
