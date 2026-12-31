package com.fukivo.app.ml.typeset

import com.fukivo.app.domain.analysis.BubbleBox
import com.fukivo.app.domain.render.BubbleShapeKind
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Metin ölçümü soyutlaması: motor Android'e bağımlı olmadan test edilebilir. */
interface TextMeasurer {
    fun widthPx(text: String, sizeSp: Float): Float
    fun lineHeightPx(sizeSp: Float): Float
}

data class TypesetInput(
    val text: String,
    val box: BubbleBox,
    val shape: BubbleShapeKind = BubbleShapeKind.RECTANGLE,
    val manualFontSizeSp: Float? = null,
    /** Seçili yazı stili (ayarlar); ölçüm fontu bunu kullanır. */
    val font: com.fukivo.app.domain.translation.TranslationFont =
        com.fukivo.app.domain.translation.TranslationFont.PATRICK_HAND,
    /** Otomatik puntunun alt sınırı (sp); ayarlardan gelir. */
    val minFontSizeSp: Float = TypesetLayoutEngine.MIN_SP,
    /** Otomatik puntunun üst sınırı (sp); ayarlardan gelir. */
    val maxFontSizeSp: Float = TypesetLayoutEngine.AUTO_MAX_SP,
    /**
     * Sıkı FALLBACK kutularında elips daraltması uygulanmaz (#53):
     * zaten sıkı metin kutusuna ikinci kez 0.636×0.640 daraltma yapılmaz.
     */
    val applyEllipseShrink: Boolean = true,
    /** Kullanıcının yüklediği özel font dosyası yolu; varsa seçili fonttan önce denenir. */
    val customFontPath: String? = null,
    /**
     * true ise manuel punto sığmazsa alt sınıra kadar küçültülür (dikiş ortak
     * puntosu gibi sistem boyutu); false ise manuel boyut aynen korunur.
     */
    val allowShrinkBelowManual: Boolean = false,
    /**
     * Sayfa genişliğine göre punto ölçeği (sayfaPx/360, 1f..3.5f aralığında).
     * MIN_SP alt tabanı bu ölçekle uygulanır; min/max/manual değerleri
     * çağıran tarafta çoktan ölçeklenmiş sayfa-px olarak gelir.
     */
    val pageScale: Float = 1f,
)

data class TypesetResult(
    val fontSizeSp: Float,
    val lines: List<String>,
    val lineSpacing: Float,
    val innerBox: BubbleBox,
    val clipRect: BubbleBox,
    val isOverflow: Boolean,
    val usedWordBreak: Boolean,
)

/**
 * Saf yerleştirme motoru (layout=v6).
 *
 * İki kademeli elips-içi oran (%10 iç pay × 0.7071 ≈ 0.636 × 0.640 merkez alan),
 * gerçek yExtreme köşe elips doğrulaması, %18 tepe/taban payı, kelime bölmesiz
 * binary search (allowWordBreak=false; karakter bölme yalnız son çarede),
 * kademeli satır aralığı sıkıştırma (1.02 adımları), esnek alt taban 5.5sp,
 * AUTO_MAX_SP = 25f ve clipRect.
 */
object TypesetLayoutEngine {

    const val AUTO_MAX_SP = 25f
    const val MIN_SP = 8f

    /** Sert punto tavanı oranı: sayfa genişliğinin %5,5'i. */
    const val HARD_CEILING_RATIO = 0.055f

    /** Sayfa genişliğinden punto ölçeği: (pageWidthPx / 360), 1f..3.5f arasına kenetli. */
    fun pageScaleFor(pageWidthPx: Int): Float =
        if (pageWidthPx <= 0) 1f else (pageWidthPx / 360f).coerceIn(1f, 3.5f)
    const val ELLIPSE_WIDTH_FACTOR = 0.636f
    const val ELLIPSE_HEIGHT_FACTOR = 0.640f
    const val INNER_MARGIN_FRACTION = 0.06f
    const val STROKE_SAFETY_FACTOR = 0.25f

    /** Kontur genişliği: textSize'ın %18'i, iki yana yarısı taşar. */
    const val STROKE_WIDTH_FACTOR = 0.18f

    /**
     * Çizim anında güvenlik ağı: en geniş satır, kullanılabilir genişlikten
     * kontur payı çıkarılınca sığmıyorsa puntoyu oranlı küçültür. Ölçücü ile
     * çizici font metrikleri farklı olsa bile metin yatayda kırpılmaz.
     */
    fun fitSizeToWidth(size: Float, widestLinePx: Float, availableWidth: Float): Float {
        if (size <= 0f || widestLinePx <= 0f || availableWidth <= 0f) return size
        val usable = (availableWidth - size * STROKE_WIDTH_FACTOR).coerceAtLeast(1f)
        if (widestLinePx <= usable + 0.5f) return size
        return (size * usable / widestLinePx).coerceAtLeast(1f)
    }

    /** Yükseklik/genişlik bunun altındaysa ince yatay şerit sayılır (dikey pay ≤2 px). */
    const val THIN_STRIP_RATIO = 0.30f
    const val ELLIPSE_TOP_BOTTOM_MARGIN = 0.18f
    const val LINE_SPACING_BASE = 1.15f
    const val LINE_SPACING_STEP = 1.02f
    const val LINE_SPACING_MIN = 1.0f

    /** Birleşik baloncuk ortak puntusu: min(font1, font2). */
    fun commonFontSize(first: Float, second: Float): Float = min(first, second)

    /** Basamaklı iç dikdörtgenleri ayır: 2. yama 1. yazıyı silmesin. */
    fun deoverlapInnerRects(rects: List<BubbleBox>): List<BubbleBox> {
        if (rects.size < 2) return rects
        val result = rects.toMutableList()
        for (i in result.indices) {
            for (j in i + 1 until result.size) {
                var a = result[i]
                var b = result[j]
                val overlapX = min(a.right, b.right) - max(a.left, b.left)
                val overlapY = min(a.bottom, b.bottom) - max(a.top, b.top)
                if (overlapX <= 0 || overlapY <= 0) continue
                // En küçük nüfuz ekseni boyunca ikinci dikdörtgeni it.
                b = if (overlapY <= overlapX) {
                    BubbleBox(b.left, b.top + overlapY, b.right, b.bottom + overlapY)
                } else {
                    BubbleBox(b.left + overlapX, b.top, b.right + overlapX, b.bottom)
                }
                result[i] = a
                result[j] = b
                a = result[i]
            }
        }
        return result
    }

    /**
     * `deoverlapInnerRects` kaydırmasını hem `innerRect` hem `clipRect` üzerine
     * aynı `(dx, dy)` farkıyla uygular ve her ikisini `cropRect` içine kenetler;
     * böylece metin merkezi ile kırpma kutusu asla ayrılmaz.
     */
    fun alignDeoverlappedBoxes(
        origInner: BubbleBox,
        shiftedInner: BubbleBox,
        origClip: BubbleBox,
        cropRect: BubbleBox,
    ): Pair<BubbleBox, BubbleBox> {
        fun clampInside(box: BubbleBox, bounds: BubbleBox): BubbleBox {
            if (bounds.width <= 0 || bounds.height <= 0) return box
            val w = min(box.width, bounds.width)
            val h = min(box.height, bounds.height)
            val left = box.left.coerceIn(bounds.left, max(bounds.left, bounds.right - w))
            val top = box.top.coerceIn(bounds.top, max(bounds.top, bounds.bottom - h))
            return BubbleBox(left, top, left + w, top + h)
        }
        val clampedInner = clampInside(shiftedInner, cropRect)
        val dx = clampedInner.left - origInner.left
        val dy = clampedInner.top - origInner.top
        val shiftedClip = BubbleBox(
            origClip.left + dx,
            origClip.top + dy,
            origClip.right + dx,
            origClip.bottom + dy,
        )
        return clampedInner to clampInside(shiftedClip, cropRect)
    }

    /** Elips köşe doğrulaması: dikdörtgenin dört köşesi de elips içinde mi (yExtreme). */
    fun cornersInsideEllipse(rect: BubbleBox, centerX: Float, centerY: Float, radiusX: Float, radiusY: Float): Boolean {
        if (radiusX <= 0f || radiusY <= 0f) return false
        val corners = listOf(
            rect.left.toFloat() to rect.top.toFloat(),
            rect.right.toFloat() to rect.top.toFloat(),
            rect.left.toFloat() to rect.bottom.toFloat(),
            rect.right.toFloat() to rect.bottom.toFloat(),
        )
        return corners.all { (x, y) ->
            val dx = (x - centerX) / radiusX
            val dy = (y - centerY) / radiusY
            dx * dx + dy * dy <= 1.0001f
        }
    }

    fun innerBox(
        box: BubbleBox,
        shape: BubbleShapeKind,
        applyEllipseShrink: Boolean = true,
    ): BubbleBox {
        val cx = (box.left + box.right) / 2f
        val cy = (box.top + box.bottom) / 2f
        // İnce yatay şerit (ör. 300x40 tek satır): %6+%6 dikey pay yüksekliği boğup
        // fontu gereksiz küçültüyordu; dikey pay en fazla 2 px (global).
        val thinStrip = box.height < (box.width * THIN_STRIP_RATIO).toInt()
        fun marginY(): Int =
            if (thinStrip) minOf(2, (box.height * 0.02f).toInt())
            else (box.height * INNER_MARGIN_FRACTION).toInt()
        return when (shape) {
            BubbleShapeKind.RECTANGLE -> {
                val dx = (box.width * INNER_MARGIN_FRACTION).toInt()
                val dy = marginY()
                BubbleBox.of(box.left + dx, box.top + dy, box.right - dx, box.bottom - dy)
            }
            BubbleShapeKind.OVAL_BUBBLE, BubbleShapeKind.ELLIPSE -> {
                if (!applyEllipseShrink || thinStrip) {
                    val dx = (box.width * INNER_MARGIN_FRACTION).toInt()
                    val dy = marginY()
                    BubbleBox.of(box.left + dx, box.top + dy, box.right - dx, box.bottom - dy)
                } else {
                    val w = box.width * ELLIPSE_WIDTH_FACTOR
                    val h = box.height * ELLIPSE_HEIGHT_FACTOR
                    BubbleBox.of(
                        (cx - w / 2f).toInt(),
                        (cy - h / 2f).toInt(),
                        (cx + w / 2f).toInt(),
                        (cy + h / 2f).toInt(),
                    )
                }
            }
        }.let { if (it.width <= 0 || it.height <= 0) box else it }
    }

    fun layout(input: TypesetInput, measurer: TextMeasurer): TypesetResult {
        val text = input.text.trim()
        val inner = innerBox(input.box, input.shape, input.applyEllipseShrink)
        val textRect = effectiveTextRect(input.box, inner, input.shape, input.applyEllipseShrink)
        val maxSp = input.maxFontSizeSp.coerceAtLeast(1f)
        // Acil alt taban da sayfa ölçeğiyle büyür (1080px sayfada 8px'e düşmesin).
        val floorSp = MIN_SP * input.pageScale.coerceAtLeast(0.1f)
        val minSp = maxOf(input.minFontSizeSp, floorSp).coerceAtMost(maxSp).coerceAtLeast(1f)
        if (text.isEmpty()) {
            val size = input.manualFontSizeSp ?: maxSp
            return TypesetResult(size, emptyList(), LINE_SPACING_MIN, inner, inner, false, false)
        }

        val manual = input.manualFontSizeSp
        if (manual != null) {
            val manualSize: Float = manual
            val (lines, spacing, fits, broke) = tryFit(text, textRect, manualSize, measurer, allowWordBreak = false)
            if (fits) {
                return TypesetResult(manualSize, lines, spacing, inner, inner, false, false)
            }
            if (input.allowShrinkBelowManual) {
                var lo = minSp
                var hi = manualSize
                var bestSize = minSp
                var bestLines: List<String> = emptyList()
                var bestSpacing = LINE_SPACING_MIN
                var shrunkFound = false
                repeat(20) {
                    val mid = (lo + hi) / 2f
                    val (sLines, sSpacing, sFits, _) =
                        tryFit(text, textRect, mid, measurer, allowWordBreak = false)
                    if (sFits) {
                        shrunkFound = true
                        bestSize = mid
                        bestLines = sLines
                        bestSpacing = sSpacing
                        lo = mid
                    } else {
                        hi = mid
                    }
                    if (hi - lo < 0.05f) return@repeat
                }
                if (shrunkFound) {
                    return TypesetResult(bestSize, bestLines, bestSpacing, inner, inner, false, false)
                }
            }
            if (!broke) {
                val broken = fitWidthGuaranteed(text, textRect, manualSize, measurer, allowWordBreak = true)
                return TypesetResult(
                    broken.size, broken.attempt.lines, broken.attempt.spacing, inner, inner,
                    !broken.attempt.fits, true,
                )
            }
            return TypesetResult(manualSize, lines, spacing, inner, inner, true, false)
        }

        // Binary search: min..max arasında sığan en büyük punto.
        var low = minSp
        var high = maxSp
        var bestSize = minSp
        var bestLines: List<String> = emptyList()
        var bestSpacing = LINE_SPACING_MIN
        var found = false
        repeat(24) {
            val mid = (low + high) / 2f
            val (lines, spacing, fits, _) = tryFit(text, textRect, mid, measurer, allowWordBreak = false)
            if (fits) {
                found = true
                bestSize = mid
                bestLines = lines
                bestSpacing = spacing
                low = mid
            } else {
                high = mid
            }
            if (high - low < 0.05f) return@repeat
        }
        if (found) {
            return TypesetResult(bestSize, bestLines, bestSpacing, inner, inner, false, false)
        }

        // Kademeli küçültme: minSp sığmıyorsa [floorSize, minSp] aralığında
        // sığan en büyük puntoyu ara (kaba katsayı adımları okunabilir punto
        // aralıklarını atlamaz). Taban 6*pageScale.
        val floorSize = maxOf(6f * input.pageScale, 1f)
        if (floorSize < minSp) {
            var low = floorSize
            var high = minSp
            var bestSize: Float? = null
            var bestLines: List<String> = emptyList()
            var bestSpacing = LINE_SPACING_MIN
            repeat(20) {
                val mid = (low + high) / 2f
                val (rLines, rSpacing, rFits, _) =
                    tryFit(text, textRect, mid, measurer, allowWordBreak = false)
                if (rFits) {
                    bestSize = mid
                    bestLines = rLines
                    bestSpacing = rSpacing
                    low = mid
                } else {
                    high = mid
                }
                if (high - low < 0.05f) return@repeat
            }
            if (bestSize != null) {
                return TypesetResult(bestSize, bestLines, bestSpacing, inner, inner, false, false)
            }
        }
        val smallest = floorSize

        // Son çare: en küçük kademede karakter bölme. Hâlâ sığmıyorsa (çok küçük
        // kutu + büyük sayfa ölçeği) acil durumda 1sp'ye kadar in: kırpma yerine sığdır.
        var last = fitWidthGuaranteed(text, textRect, smallest, measurer, allowWordBreak = true)
        if (!last.attempt.fits) {
            var low = 1f
            var high = smallest
            repeat(20) {
                val mid = (low + high) / 2f
                val attempt = tryFit(text, textRect, mid, measurer, allowWordBreak = true)
                if (attempt.fits) {
                    last = SizedFit(mid, attempt)
                    low = mid
                } else {
                    high = mid
                }
            }
        }
        return TypesetResult(
            last.size, last.attempt.lines, last.attempt.spacing, inner, inner,
            !last.attempt.fits, true,
        )
    }

    private fun effectiveTextRect(
        box: BubbleBox,
        inner: BubbleBox,
        shape: BubbleShapeKind,
        applyEllipseShrink: Boolean = true,
    ): BubbleBox {
        // Sıkı FALLBACK kutusu: elips payları/yExtreme küçültmesi uygulanmaz.
        if (!applyEllipseShrink) return inner
        // İnce yatay şerit: elips daraltması yüksekliği boğmasın (global).
        if (box.height < (box.width * THIN_STRIP_RATIO).toInt()) return inner
        var rect = when (shape) {
            BubbleShapeKind.OVAL_BUBBLE, BubbleShapeKind.ELLIPSE -> {
                val dy = (inner.height * ELLIPSE_TOP_BOTTOM_MARGIN / 2f).toInt()
                BubbleBox(inner.left, inner.top + dy, inner.right, inner.bottom - dy)
            }
            BubbleShapeKind.RECTANGLE -> inner
        }
        if (rect.width <= 0 || rect.height <= 0) rect = inner
        if (shape == BubbleShapeKind.RECTANGLE) return rect
        // yExtreme: köşeler elips dışındaysa dikdörtgeni merkeze doğru küçült.
        val cx = (box.left + box.right) / 2f
        val cy = (box.top + box.bottom) / 2f
        val rx = box.width / 2f
        val ry = box.height / 2f
        if (cornersInsideEllipse(rect, cx, cy, rx, ry)) return rect
        var scaleLow = 0.40f
        var scaleHigh = 1.0f
        repeat(20) {
            val mid = (scaleLow + scaleHigh) / 2f
            val candidate = scaledAroundCenter(rect, cx, cy, mid)
            if (cornersInsideEllipse(candidate, cx, cy, rx, ry)) {
                scaleLow = mid
            } else {
                scaleHigh = mid
            }
        }
        return scaledAroundCenter(rect, cx, cy, scaleLow)
            .let { if (it.width <= 0 || it.height <= 0) rect else it }
    }

    private fun scaledAroundCenter(rect: BubbleBox, cx: Float, cy: Float, scale: Float): BubbleBox {
        val w = rect.width * scale
        val h = rect.height * scale
        return BubbleBox.of(
            (cx - w / 2f).toInt(),
            (cy - h / 2f).toInt(),
            (cx + w / 2f).toInt(),
            (cy + h / 2f).toInt(),
        )
    }

    private data class FitAttempt(
        val lines: List<String>,
        val spacing: Float,
        val fits: Boolean,
        val usedWordBreak: Boolean,
    )

    private data class SizedFit(val size: Float, val attempt: FitAttempt)

    private fun effectiveWidth(textRect: BubbleBox, size: Float): Float =
        (textRect.width - size * STROKE_SAFETY_FACTOR).coerceAtLeast(1f)

    /**
     * Yatay sigmayi garanti eder: en genis satir [effectiveWidth] degerini
     * asarsa puntoyu oranli kucultup yeniden sarar (kirpma yok).
     */
    private fun fitWidthGuaranteed(
        text: String,
        textRect: BubbleBox,
        initialSize: Float,
        measurer: TextMeasurer,
        allowWordBreak: Boolean,
    ): SizedFit {
        var size = initialSize.coerceAtLeast(1f)
        var attempt = tryFit(text, textRect, size, measurer, allowWordBreak)
        repeat(16) {
            val effective = effectiveWidth(textRect, size)
            val widest = attempt.lines.maxOfOrNull { measurer.widthPx(it, size) } ?: 0f
            if (widest <= effective + 0.5f) return SizedFit(size, attempt)
            val ratio = (effective / widest).coerceIn(0.5f, 0.98f)
            val next = (size * ratio).coerceAtLeast(1f)
            if (next >= size - 0.001f) return SizedFit(size, attempt)
            size = next
            attempt = tryFit(text, textRect, size, measurer, allowWordBreak)
        }
        return SizedFit(size, attempt)
    }

    private fun tryFit(
        text: String,
        textRect: BubbleBox,
        size: Float,
        measurer: TextMeasurer,
        allowWordBreak: Boolean,
    ): FitAttempt {
        // stroke (textSize * 0.18) iki yana taşar: genişlik kapısında güvenlik payı.
        val effective = effectiveWidth(textRect, size)
        // Sarma ve denge kontrolu de ayni guvenli genisligi kullanir.
        val lines = wrap(text, effective, size, measurer, allowWordBreak)
        val widthOk = lines.all {
            measurer.widthPx(it, size) <= effective + 0.5f
        }
        if (!widthOk) {
            return FitAttempt(lines, LINE_SPACING_MIN, false, allowWordBreak)
        }
        var spacing = LINE_SPACING_BASE
        while (true) {
            // Mürekkep yüksekliği: ilk satır tabanından son satır altına kadar.
            // Çizim (overlay) aynı geometriyi kullanır; aksi hâlde son satır
            // descent payı iç kutu dışına taşıyordu (son hece kırpılması).
            val lineHeight = measurer.lineHeightPx(size)
            val totalHeight = if (lines.isEmpty()) {
                0f
            } else {
                (lines.size - 1) * lineHeight * spacing + lineHeight
            }
            if (totalHeight <= textRect.height + 0.5f) {
                return FitAttempt(lines, spacing, true, allowWordBreak)
            }
            if (spacing <= LINE_SPACING_MIN + 0.001f) break
            spacing = max(LINE_SPACING_MIN, spacing / LINE_SPACING_STEP)
        }
        return FitAttempt(lines, LINE_SPACING_MIN, false, allowWordBreak)
    }

    /**
     * Kelime sarmalama. allowWordBreak=false iken kelime ortasından bölünmez;
     * sığmayan kelime kendi satırında kalır (genişlik denetimi başarısız olur).
     */
    fun wrap(
        text: String,
        maxWidth: Float,
        size: Float,
        measurer: TextMeasurer,
        allowWordBreak: Boolean,
    ): List<String> {
        val words = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val lines = mutableListOf<String>()
        var current = ""
        fun flush() {
            if (current.isNotEmpty()) {
                lines += current
                current = ""
            }
        }
        for (word in words) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (measurer.widthPx(candidate, size) <= maxWidth) {
                current = candidate
                continue
            }
            if (current.isNotEmpty()) flush()
            if (measurer.widthPx(word, size) <= maxWidth) {
                current = word
            } else if (word.any { GlyphScriptSupport.isCjk(it) }) {
                // Boşluksuz CJK cümleleri karakter bazlı güvenli sarılır; Latin/Arapça
                // kelimeler bütün kalır ve asla ters çevrilmez.
                current = wrapCjkWord(word, maxWidth, size, measurer, lines)
            } else if (allowWordBreak && word.none { GlyphScriptSupport.isArabic(it) }) {
                // Son çare: kelimeyi karakter karakter kır. Arapça kelimeler bölünmez.
                var chunk = ""
                for (ch in word) {
                    val trial = chunk + ch
                    if (measurer.widthPx(trial, size) <= maxWidth || chunk.isEmpty()) {
                        chunk = trial
                    } else {
                        lines += chunk
                        chunk = ch.toString()
                    }
                }
                current = chunk
            } else {
                current = word
            }
        }
        flush()
        return balanceLines(lines, maxWidth, size, measurer)
    }

    /**
     * CJK karakterlerini tek tek, Latin/Arapça parçaları kelime olarak koruyarak
     * satır genişliğine sığdırır. Arapça kelimeler karakter bazlı bölünmez.
     */
    private fun wrapCjkWord(
        word: String,
        maxWidth: Float,
        size: Float,
        measurer: TextMeasurer,
        lines: MutableList<String>,
    ): String {
        val atoms = mutableListOf<String>()
        val latinBuffer = StringBuilder()
        fun flushLatin() {
            if (latinBuffer.isNotEmpty()) {
                atoms += latinBuffer.toString()
                latinBuffer.clear()
            }
        }
        for (ch in word) {
            if (GlyphScriptSupport.isCjk(ch)) {
                flushLatin()
                atoms += ch.toString()
            } else {
                latinBuffer.append(ch)
            }
        }
        flushLatin()
        var chunk = ""
        for (atom in atoms) {
            val trial = chunk + atom
            if (chunk.isEmpty() || measurer.widthPx(trial, size) <= maxWidth) {
                chunk = trial
            } else {
                lines += chunk
                chunk = atom
            }
        }
        return chunk
    }

    /**
     * Dengeli satır kırma (BREAK_STRATEGY_BALANCED karşılığı): son satırda tek
     * kelime sarkmasını azaltmak için önceki satırdan kelime taşınır; yalnızca
     * genişlikler sığıyor ve dengesizlik azalıyorsa uygulanır.
     */
    private fun balanceLines(
        lines: List<String>,
        maxWidth: Float,
        size: Float,
        measurer: TextMeasurer,
    ): List<String> {
        if (lines.size < 2) return lines
        val result = lines.toMutableList()
        repeat(3) {
            val lastIndex = result.lastIndex
            if (lastIndex < 1) return@repeat
            val prevWords = result[lastIndex - 1].split(" ").filter { it.isNotEmpty() }
            if (prevWords.size < 2) return@repeat
            val movedWord = prevWords.last()
            val newPrev = prevWords.dropLast(1).joinToString(" ")
            val newLast = "$movedWord ${result[lastIndex]}"
            val wNewPrev = measurer.widthPx(newPrev, size)
            val wNewLast = measurer.widthPx(newLast, size)
            if (wNewPrev > maxWidth || wNewLast > maxWidth) return@repeat
            val gapBefore = measurer.widthPx(result[lastIndex - 1], size) -
                measurer.widthPx(result[lastIndex], size)
            val gapAfter = abs(wNewPrev - wNewLast)
            if (gapAfter < gapBefore) {
                result[lastIndex - 1] = newPrev
                result[lastIndex] = newLast
            }
        }
        return result
    }
}
