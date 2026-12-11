package com.example.panelceviri.ui.reader

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.ml.typeset.AndroidTypesetter
import com.example.panelceviri.ml.typeset.TurkishGlyphValidator

/** Çizilecek tek render öğesi: yama bitmap'i + yerleşim bilgisi (sayfa koordinatları). */
data class TranslationRenderItem(
    val patchKey: String,
    val patchBitmap: android.graphics.Bitmap,
    val cropRect: BubbleBox,
    val innerRect: BubbleBox,
    val clipRect: BubbleBox,
    val lines: List<String>,
    val fontSizeSp: Float,
    val lineSpacing: Float = 1f,
    val isOverflow: Boolean = false,
)

/**
 * İki aşamalı çizim (#29): 1. geçiş tüm patch bitmap'leri, 2. geçiş tüm metinler.
 * Böylece basamaklı ikinci yama birinci yazıyı silmez. Taşma çerçevesi yalnız
 * önizleme/düzenleyicide gösterilir (showOverflowIndicator).
 */
@androidx.compose.runtime.Composable
fun TranslationRenderOverlay(
    items: List<TranslationRenderItem>,
    pageWidth: Int,
    pageHeight: Int,
    pagerFit: Boolean,
    showText: Boolean = true,
    showOverflowIndicator: Boolean = false,
    modifier: Modifier = Modifier,
) {
    if (pageWidth <= 0 || pageHeight <= 0 || items.isEmpty()) return
    val context = LocalContext.current
    val primaryTypeface = androidx.compose.runtime.remember {
        resolvePrimaryTypeface(context)
    }
    BoxWithConstraints(modifier = modifier) {
        val density = LocalDensity.current
        val containerWidthPx = with(density) { maxWidth.toPx() }.toInt().coerceAtLeast(1)
        val containerHeightPx = with(density) { maxHeight.toPx() }.toInt().coerceAtLeast(1)
        val transform = if (pagerFit) {
            ImageToScreenTransform.fit(pageWidth, pageHeight, containerWidthPx, containerHeightPx)
        } else {
            ImageToScreenTransform.fillWidth(pageWidth, pageHeight, containerWidthPx)
        }
        Canvas(modifier = Modifier.fillMaxSize()) {
            // 1. geçiş: yamalar.
            for (item in items) {
                val dst = transform.pageToScreen(item.cropRect)
                drawImage(
                    image = item.patchBitmap.asImageBitmap(),
                    dstOffset = androidx.compose.ui.unit.IntOffset(dst.left.toInt(), dst.top.toInt()),
                    dstSize = androidx.compose.ui.unit.IntSize(
                        dst.width.toInt().coerceAtLeast(1),
                        dst.height.toInt().coerceAtLeast(1),
                    ),
                )
            }
            // Taşma göstergesi (yalnız önizleme/düzenleyici).
            if (showOverflowIndicator) {
                for (item in items) {
                    if (item.isOverflow) {
                        val rect = transform.pageToScreen(item.innerRect)
                        drawRect(
                            color = Color.Red,
                            topLeft = Offset(rect.left, rect.top),
                            size = Size(rect.width, rect.height),
                            style = Stroke(width = 2.dp.toPx()),
                        )
                    }
                }
            }
            // 2. geçiş: metinler.
            if (showText) {
                val scale = transform.scaleX.coerceAtLeast(0.0001f)
                for (item in items) {
                    if (item.lines.isEmpty() || item.fontSizeSp <= 0f) continue
                    val inner = transform.pageToScreen(item.clipRect)
                    val textSizePx = item.fontSizeSp * scale
                    val lineStep = textSizePx * 1.2f * item.lineSpacing.coerceAtLeast(0.5f)
                    val blockHeight = lineStep * item.lines.size
                    val startY = inner.center.y - blockHeight / 2f + textSizePx * 0.8f
                    drawContext.canvas.nativeCanvas.apply {
                        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            typeface = resolveTextTypeface(primaryTypeface, item.lines.joinToString(" "))
                            textSize = textSizePx
                            textAlign = Paint.Align.CENTER
                            color = android.graphics.Color.BLACK
                        }
                        val centerX = inner.center.x
                        var y = startY
                        for (line in item.lines) {
                            drawText(line, centerX, y, paint)
                            y += lineStep
                        }
                    }
                }
            }
        }
    }
}

/** assets/font/patrick_hand.ttf varsa ve Türkçe'yi destekliyorsa onu, yoksa kalın sans'i döner. */
private fun resolvePrimaryTypeface(context: android.content.Context): Typeface {
    val boldSans = Typeface.create("sans-serif", Typeface.BOLD)
    val exists = runCatching {
        context.assets.open(AndroidTypesetter.PATRICK_HAND_ASSET).use { true }
    }.getOrDefault(false)
    if (!exists) return boldSans
    val patrick = runCatching {
        Typeface.createFromAsset(context.assets, AndroidTypesetter.PATRICK_HAND_ASSET)
    }.getOrNull() ?: return boldSans
    val probe = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = patrick }
    return if (TurkishGlyphValidator.supportsFullTurkish { ch -> probe.hasGlyph(ch.toString()) }) {
        patrick
    } else {
        boldSans
    }
}

/** Metinde eksik glif varsa aynı kalın sans fallback'ine döner (#22). */
private fun resolveTextTypeface(primary: Typeface, text: String): Typeface {
    val probe = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = primary }
    val ok = TurkishGlyphValidator.supports(text) { ch -> probe.hasGlyph(ch.toString()) }
    return if (ok) primary else Typeface.create("sans-serif", Typeface.BOLD)
}
