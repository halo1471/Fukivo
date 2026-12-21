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
import com.example.panelceviri.domain.translation.TranslationFont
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
    /** Baskın zemine göre çözülmüş metin rengi (ARGB); koyuda beyaz (#53). */
    val textColor: Int = com.example.panelceviri.domain.render.BubbleTextStyle.BLACK,
    /** Dış kontur rengi (ARGB); null ise kontur çizilmez (#56 Paket 3). */
    val strokeColor: Int? = null,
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
    font: TranslationFont = TranslationFont.PATRICK_HAND,
    customFontPath: String? = null,
    modifier: Modifier = Modifier,
) {
    if (pageWidth <= 0 || pageHeight <= 0 || items.isEmpty()) return
    val context = LocalContext.current
    val primaryTypeface = androidx.compose.runtime.remember(font, customFontPath) {
        resolvePrimaryTypeface(context, font, customFontPath)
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
                // Savunma: bir bitmap dışarıda geri dönüştürülmüşse çizmeyi atla,
                // Canvas istisnası uygulamayı çökertmesin.
                if (item.patchBitmap.isRecycled) continue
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
                    var textSizePx = item.fontSizeSp * scale
                    val typeface = resolveTextTypeface(primaryTypeface, item.lines.joinToString(" "))
                    // Kırpma kutusu, çizimden önce ölçülür: genişlik güvenliği buna göre.
                    val clipCrop = transform.pageToScreen(item.cropRect)
                    val clipInner = transform.pageToScreen(item.innerRect)
                    val clip = android.graphics.RectF(
                        maxOf(clipCrop.left, clipInner.left),
                        maxOf(clipCrop.top, clipInner.top),
                        minOf(clipCrop.right, clipInner.right),
                        minOf(clipCrop.bottom, clipInner.bottom),
                    )
                    // Yerleşim ölçücüsü ile çizici font farklı olabilir: en geniş
                    // satır kutuya sığana kadar puntoyu burada da küçült (global).
                    val probe = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        this.typeface = typeface
                        textSize = textSizePx
                    }
                    val widest = item.lines.maxOf { probe.measureText(it) }
                    textSizePx = com.example.panelceviri.ml.typeset.TypesetLayoutEngine
                        .fitSizeToWidth(textSizePx, widest, clip.width())
                    drawContext.canvas.nativeCanvas.apply {
                        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            this.typeface = typeface
                            textSize = textSizePx
                            textAlign = Paint.Align.CENTER
                            color = item.textColor
                        }
                        val strokePaint = item.strokeColor?.let { strokeColor ->
                            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                this.typeface = typeface
                                textSize = textSizePx
                                textAlign = Paint.Align.CENTER
                                color = strokeColor
                                style = Paint.Style.STROKE
                                strokeWidth = textSizePx * 0.18f
                                strokeJoin = Paint.Join.ROUND
                            }
                        }
                        // Ölçümle aynı metrik: satır adımı ve ilk taban gerçek
                        // fontMetrics'ten gelir; son satır descent'i de blok
                        // yüksekliğine dahildir (son hece kırpılması önlemi).
                        val metrics = fillPaint.fontMetrics
                        val lineHeightPx =
                            (metrics.descent - metrics.ascent).coerceAtLeast(textSizePx)
                        val lineStep = lineHeightPx * item.lineSpacing.coerceAtLeast(0.5f)
                        val blockHeight = if (item.lines.size <= 1) {
                            lineHeightPx
                        } else {
                            (item.lines.size - 1) * lineStep + lineHeightPx
                        }
                        val startY = inner.center.y - blockHeight / 2f - metrics.ascent
                        val centerX = inner.center.x
                        // Taşma iç kutuyla sınırlanır: metin mavi kutunun (innerRect)
                        // dışına taşamaz; yama dikdörtgeniyle kesişimi kırpılır.
                        val canvasState = save()
                        clipRect(clip)
                        var y = startY
                        for (line in item.lines) {
                            // Stroke önce, dolgu üstüne: koyu zeminde açık metin (#53/#56-P3).
                            strokePaint?.let { drawText(line, centerX, y, it) }
                            drawText(line, centerX, y, fillPaint)
                            y += lineStep
                        }
                        restoreToCount(canvasState)
                    }
                }
            }
        }
    }
}

/** Seçili yazı stiline göre ana fontu çözer (typesetter ile aynı kural). */
private fun resolvePrimaryTypeface(
    context: android.content.Context,
    font: TranslationFont,
    customFontPath: String? = null,
): Typeface {
    val boldSans = Typeface.create("sans-serif", Typeface.BOLD)
    // Kullanıcının yüklediği özel font varsa önce o denenir (#5).
    resolveCustomTypeface(customFontPath)?.let { return it }
    return when (font) {
        TranslationFont.PATRICK_HAND -> resolvePatrickHand(context) ?: boldSans
        TranslationFont.DEFAULT -> boldSans
        TranslationFont.SANS_SERIF -> Typeface.create("sans-serif", Typeface.BOLD)
        TranslationFont.SERIF -> Typeface.create("serif", Typeface.BOLD)
        TranslationFont.MONOSPACE -> Typeface.create("monospace", Typeface.BOLD)
    }
}

/** SAF ile yüklenmiş özel font dosyası; Türkçe glifler yoksa null. */
private fun resolveCustomTypeface(customFontPath: String?): Typeface? {
    val path = customFontPath?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val file = java.io.File(path)
    if (!file.canRead()) return null
    val typeface = runCatching { Typeface.createFromFile(file) }.getOrNull() ?: return null
    val probe = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.typeface = typeface }
    return if (TurkishGlyphValidator.supportsFullTurkish { ch -> probe.hasGlyph(ch.toString()) }) {
        typeface
    } else {
        null
    }
}

private fun resolvePatrickHand(context: android.content.Context): Typeface? {
    val boldSans = Typeface.create("sans-serif", Typeface.BOLD)
    val exists = runCatching {
        context.assets.open(AndroidTypesetter.PATRICK_HAND_ASSET).use { true }
    }.getOrDefault(false)
    if (!exists) return null
    val patrick = runCatching {
        Typeface.createFromAsset(context.assets, AndroidTypesetter.PATRICK_HAND_ASSET)
    }.getOrNull() ?: return null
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
