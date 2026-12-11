package com.example.panelceviri.ml.render

import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.render.BubbleShapeKind
import com.example.panelceviri.domain.render.CleanMethod
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Çekirdek girdisi: kırpılmış bölge pikselleri üzerinde çalışır (sayfa koordinatı değil, kırpım koordinatı). */
data class InpaintCoreParams(
    /** Baloncuk kutusu, kırpım koordinatlarında. */
    val bubbleRect: BubbleBox,
    val touchesTop: Boolean = false,
    val touchesBottom: Boolean = false,
    /** FALLBACK veya STITCH kaynağı: %10 dışa genişletme toleransı (#31). */
    val fallbackLike: Boolean = false,
    /** ONNX BUBBLE: asla FRAMELESS yoluna düşmez, kimlik OVAL_BUBBLE (#26). */
    val onnxBubble: Boolean = false,
    val forcedMethod: CleanMethod = CleanMethod.AUTO,
    /** Kapalı kontur doğrulandıysa (oyuk/LIR koşulu için). */
    val contourVerified: Boolean = false,
)

data class InpaintCoreResult(
    /** Kırpım boyutunda maske; true = silinecek/fill edilecek piksel. */
    val mask: BooleanArray,
    val dominantBg: Int,
    /** Çözümlenmiş yöntem: SOLID veya TELEA. */
    val method: CleanMethod,
    /** Metin yerleşimi için hedef dikdörtgen (kırpım koordinatında). */
    val targetRect: BubbleBox,
    val carvedCorner: Boolean,
    val shape: BubbleShapeKind,
)

/**
 * Temizleme çekirdeği (saf Kotlin, OpenCV/Bitmap bağımlılığı yok).
 *
 * Sıra: dış sınırdan exterior flood → 5×5 çoklu tohumlu bgFlood → interior
 * glif kümesi → 2px dengeli (açma) erozyon + kenar-bağlı bileşen filtresi →
 * 3px renkli harf dilatasyonu. Parlaklık bazlı duvar atlaması yapılmaz;
 * yalnızca gerçek bağlı kontur bileşenleri (borderConnectedWallMask) ve
 * removedContourMask korunur, tüm izole iç harf gövdeleri maskelenir (#30).
 */
object InpaintPixelCore {

    const val BASE_EXTERIOR_TOLERANCE = 42f
    const val FALLBACK_TOLERANCE_FACTOR = 1.10f
    const val BG_TOLERANCE = 48f
    const val GLYPH_TOLERANCE = 56f
    const val COLORED_CHROMA = 28

    fun exteriorTolerance(fallbackLike: Boolean): Float =
        if (fallbackLike) BASE_EXTERIOR_TOLERANCE * FALLBACK_TOLERANCE_FACTOR
        else BASE_EXTERIOR_TOLERANCE

    /**
     * Kırpım genişletme (#31): FALLBACK/STITCH kutularında komşu-sınırlı geniş
     * bağlam (+%35 veya 45px, büyüğü). ONNX kutularında küçük pay. Sayfa sınırına kenetlenir.
     */
    fun expandCropRect(box: BubbleBox, fallbackLike: Boolean, pageWidth: Int, pageHeight: Int): BubbleBox {
        val (padX, padY) = if (fallbackLike) {
            maxOf((box.width * 0.35).toInt(), 45) to maxOf((box.height * 0.35).toInt(), 45)
        } else {
            12 to 12
        }
        return BubbleBox.of(
            box.left - padX,
            box.top - padY,
            box.right + padX,
            box.bottom + padY,
        ).clampTo(pageWidth.coerceAtLeast(1), pageHeight.coerceAtLeast(1))
            .let { clamped ->
                // Kenetleme kutuyu küçültmemeli: genişlik/yükseklik korunur (sayfa dışındaysa kaydırılır).
                val w = clamped.width.coerceAtMost(pageWidth)
                val h = clamped.height.coerceAtMost(pageHeight)
                val l = clamped.left.coerceIn(0, max(0, pageWidth - w))
                val t = clamped.top.coerceIn(0, max(0, pageHeight - h))
                BubbleBox(l, t, l + w, t + h)
            }
    }

    fun compute(pixels: IntArray, width: Int, height: Int, params: InpaintCoreParams): InpaintCoreResult {
        require(width > 0 && height > 0 && pixels.size >= width * height) { "Geçersiz kırpım" }
        val n = width * height
        val rect = params.bubbleRect
        fun idx(x: Int, y: Int) = y * width + x
        fun inRect(x: Int, y: Int) = x in rect.left until rect.right && y in rect.top until rect.bottom

        // 1) Exterior flood: kırpım sınırlarından komşu-benzerlik ile yayılır.
        val exterior = floodFromBorders(pixels, width, height, exteriorTolerance(params.fallbackLike))
        val interior = BooleanArray(n) { !exterior[it] }

        // 2) Baskın arka plan rengi: 5x5 tohum ızgarasında en sık kuantize renk.
        val dominantBg = dominantBackground(pixels, width, height, rect)

        // 3) bgFlood: tohumlardan baskın renge yakın piksellere yayılma.
        val bgFlood = floodSeeds(pixels, width, height, rect, dominantBg)

        // 4) Glif kümesi: interior içinde baskın renkten uzak pikseller (harfler + çerçeve).
        val glyph = BooleanArray(n) { i ->
            val x = i % width
            val y = i / width
            interior[i] && inRect(x, y) && colorDistance(pixels[i], dominantBg) > GLYPH_TOLERANCE
        }

        // 5) 2px dengeli erozyon (açma): ince köprüler kırılır; kesik kenarda istisna (#21).
        val eroded = erode(glyph, width, height, rect, params.touchesTop, params.touchesBottom, radius = 2)

        // 6) Bileşenler: kutu kenarına bağlı bileşen = duvar/çerçeve (korunur);
        //    diğerleri izole iç harf/nokta bileşenleridir (maskelenir).
        val maskedSeeds = extractIsolatedComponents(eroded, width, height, rect)
        val opened = dilate(maskedSeeds, width, height, radius = 2)
        val mask = BooleanArray(n) { i ->
            val x = i % width
            val y = i / width
            ((opened[i] && glyph[i]) || maskedSeeds[i]) && !bgFlood[i] && interior[i] && inRect(x, y)
        }

        // 7) 3px renkli harf dilatasyonu: mavi/mor vb. renkli harf saçaklarını da kapsa.
        dilateColored(pixels, mask, width, height, rect)

        // 8) Yöntem kararı: arka plan düzse SOLID, değilse TELEA.
        val method = resolveMethod(params.forcedMethod, pixels, width, height, rect, dominantBg)

        // 9) Hedef dikdörtgen: oyuk (LIR) / dikenli koruma / merkez dikdörtgen.
        val shape = when {
            params.onnxBubble -> BubbleShapeKind.OVAL_BUBBLE
            params.contourVerified -> BubbleShapeKind.ELLIPSE
            else -> BubbleShapeKind.RECTANGLE
        }
        val (targetRect, carved) = computeTargetRect(
            interior = interior,
            width = width,
            height = height,
            rect = rect,
            contourVerified = params.contourVerified,
            onnxBubble = params.onnxBubble,
        )

        return InpaintCoreResult(
            mask = mask,
            dominantBg = dominantBg,
            method = method,
            targetRect = targetRect,
            carvedCorner = carved,
            shape = shape,
        )
    }

    /** Güçlendirilmiş RGB + kroma mesafesi. */
    fun colorDistance(a: Int, b: Int): Float {
        val dr = ((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)
        val dg = ((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)
        val db = (a and 0xFF) - (b and 0xFF)
        val rgb = sqrt((dr * dr + dg * dg + db * db).toFloat())
        return rgb + 0.5f * abs(chroma(a) - chroma(b))
    }

    fun chroma(argb: Int): Int {
        val r = (argb shr 16) and 0xFF
        val g = (argb shr 8) and 0xFF
        val b = argb and 0xFF
        return max(r, max(g, b)) - min(r, min(g, b))
    }

    private fun floodFromBorders(pixels: IntArray, width: Int, height: Int, tolerance: Float): BooleanArray {
        val visited = BooleanArray(width * height)
        val queue = ArrayDeque<Int>()
        fun seed(i: Int) {
            if (!visited[i]) {
                visited[i] = true
                queue.addLast(i)
            }
        }
        for (x in 0 until width) {
            seed(x)
            seed((height - 1) * width + x)
        }
        for (y in 0 until height) {
            seed(y * width)
            seed(y * width + width - 1)
        }
        while (queue.isNotEmpty()) {
            val i = queue.removeFirst()
            val x = i % width
            val y = i / width
            val here = pixels[i]
            val neighbors = intArrayOf(
                if (x > 0) i - 1 else -1,
                if (x < width - 1) i + 1 else -1,
                if (y > 0) i - width else -1,
                if (y < height - 1) i + width else -1,
            )
            for (nb in neighbors) {
                if (nb >= 0 && !visited[nb] && colorDistance(pixels[nb], here) <= tolerance) {
                    visited[nb] = true
                    queue.addLast(nb)
                }
            }
        }
        return visited
    }

    private fun seedPoints(rect: BubbleBox): List<Pair<Int, Int>> {
        val points = mutableListOf<Pair<Int, Int>>()
        for (gy in 0 until 5) {
            for (gx in 0 until 5) {
                val x = rect.left + ((gx + 0.5) * rect.width / 5).toInt()
                val y = rect.top + ((gy + 0.5) * rect.height / 5).toInt()
                points += x.coerceIn(rect.left, (rect.right - 1).coerceAtLeast(rect.left)) to
                    y.coerceIn(rect.top, (rect.bottom - 1).coerceAtLeast(rect.top))
            }
        }
        return points
    }

    private fun dominantBackground(pixels: IntArray, width: Int, height: Int, rect: BubbleBox): Int {
        val seeds = seedPoints(rect).filter { (x, y) -> x in 0 until width && y in 0 until height }
        if (seeds.isEmpty()) return pixels.getOrElse(0) { 0xFFFFFFFF.toInt() }
        val counts = HashMap<Int, Int>()
        val sums = HashMap<Int, LongArray>()
        for ((x, y) in seeds) {
            val c = pixels[y * width + x]
            val key = ((c shr 16) and 0xF0) shl 20 or (((c shr 8) and 0xF0) shl 12) or ((c and 0xF0) shl 4)
            counts[key] = (counts[key] ?: 0) + 1
            val acc = sums.getOrPut(key) { LongArray(3) }
            acc[0] += (c shr 16) and 0xFF
            acc[1] += (c shr 8) and 0xFF
            acc[2] += c and 0xFF
        }
        val bestKey = counts.maxByOrNull { it.value }?.key ?: return pixels[seeds.first().let { it.second * width + it.first }]
        val acc = sums.getValue(bestKey)
        val count = counts.getValue(bestKey).toLong()
        val r = (acc[0] / count).toInt().coerceIn(0, 255)
        val g = (acc[1] / count).toInt().coerceIn(0, 255)
        val b = (acc[2] / count).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun floodSeeds(pixels: IntArray, width: Int, height: Int, rect: BubbleBox, dominantBg: Int): BooleanArray {
        val visited = BooleanArray(width * height)
        val queue = ArrayDeque<Int>()
        for ((x, y) in seedPoints(rect)) {
            if (x !in 0 until width || y !in 0 until height) continue
            val i = y * width + x
            if (!visited[i] && colorDistance(pixels[i], dominantBg) <= BG_TOLERANCE) {
                visited[i] = true
                queue.addLast(i)
            }
        }
        while (queue.isNotEmpty()) {
            val i = queue.removeFirst()
            val x = i % width
            val y = i / width
            val neighbors = intArrayOf(
                if (x > 0) i - 1 else -1,
                if (x < width - 1) i + 1 else -1,
                if (y > 0) i - width else -1,
                if (y < height - 1) i + width else -1,
            )
            for (nb in neighbors) {
                if (nb < 0 || visited[nb]) continue
                val nx = nb % width
                val ny = nb / width
                if (nx in rect.left until rect.right && ny in rect.top until rect.bottom &&
                    colorDistance(pixels[nb], dominantBg) <= BG_TOLERANCE
                ) {
                    visited[nb] = true
                    queue.addLast(nb)
                }
            }
        }
        return visited
    }

    private fun erode(source: BooleanArray, width: Int, height: Int, rect: BubbleBox, touchesTop: Boolean, touchesBottom: Boolean, radius: Int): BooleanArray {
        val out = BooleanArray(source.size)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val i = y * width + x
                if (!source[i]) continue
                // Kesik kenar istisnası: kutunun ilk/son satırları aşındırılmadan korunur (#21).
                val topEdge = touchesTop && y <= rect.top + radius
                val bottomEdge = touchesBottom && y >= rect.bottom - 1 - radius
                if (topEdge || bottomEdge) {
                    out[i] = true
                    continue
                }
                var all = true
                var dy = -radius
                while (dy <= radius && all) {
                    var dx = -radius
                    while (dx <= radius && all) {
                        val nx = x + dx
                        val ny = y + dy
                        if (nx !in 0 until width || ny !in 0 until height || !source[ny * width + nx]) {
                            all = false
                        }
                        dx++
                    }
                    dy++
                }
                out[i] = all
            }
        }
        return out
    }

    private fun dilate(source: BooleanArray, width: Int, height: Int, radius: Int): BooleanArray {
        val out = source.copyOf()
        for (y in 0 until height) {
            for (x in 0 until width) {
                if (!source[y * width + x]) continue
                for (dy in -radius..radius) {
                    for (dx in -radius..radius) {
                        val nx = x + dx
                        val ny = y + dy
                        if (nx in 0 until width && ny in 0 until height) {
                            out[ny * width + nx] = true
                        }
                    }
                }
            }
        }
        return out
    }

    /** Kenar-bağlı bileşenleri çıkar; izole bileşenlerin piksellerini döndürür. */
    private fun extractIsolatedComponents(source: BooleanArray, width: Int, height: Int, rect: BubbleBox): BooleanArray {
        val result = BooleanArray(source.size)
        val seen = BooleanArray(source.size)
        val stack = ArrayDeque<Int>()
        for (start in source.indices) {
            if (!source[start] || seen[start]) continue
            val component = mutableListOf<Int>()
            var touchesBorder = false
            seen[start] = true
            stack.addLast(start)
            while (stack.isNotEmpty()) {
                val i = stack.removeLast()
                component += i
                val x = i % width
                val y = i / width
                // Kutunun 2px kenar bandına değen bileşen = duvar/çerçeve (borderConnectedWallMask).
                if (x < rect.left + 2 || x >= rect.right - 2 || y < rect.top + 2 || y >= rect.bottom - 2) {
                    touchesBorder = true
                }
                val neighbors = intArrayOf(
                    if (x > 0) i - 1 else -1,
                    if (x < width - 1) i + 1 else -1,
                    if (y > 0) i - width else -1,
                    if (y < height - 1) i + width else -1,
                )
                for (nb in neighbors) {
                    if (nb >= 0 && source[nb] && !seen[nb]) {
                        seen[nb] = true
                        stack.addLast(nb)
                    }
                }
            }
            if (!touchesBorder) {
                for (i in component) result[i] = true
            }
        }
        return result
    }

    private fun dilateColored(pixels: IntArray, mask: BooleanArray, width: Int, height: Int, rect: BubbleBox) {
        val additions = BooleanArray(mask.size)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val i = y * width + x
                if (mask[i]) continue
                if (x !in rect.left until rect.right || y !in rect.top until rect.bottom) continue
                if (chroma(pixels[i]) < COLORED_CHROMA) continue
                var near = false
                for (dy in -3..3) {
                    for (dx in -3..3) {
                        val nx = x + dx
                        val ny = y + dy
                        if (nx in 0 until width && ny in 0 until height && mask[ny * width + nx]) {
                            near = true
                            break
                        }
                    }
                    if (near) break
                }
                if (near) additions[i] = true
            }
        }
        for (i in mask.indices) {
            if (additions[i]) mask[i] = true
        }
    }

    private fun resolveMethod(forced: CleanMethod, pixels: IntArray, width: Int, height: Int, rect: BubbleBox, dominantBg: Int): CleanMethod {
        if (forced != CleanMethod.AUTO) return forced
        // Düzlük ölçütü: baskın renge yakın pikseller / (yakın + ara ton pikseller).
        // Güçlü mürekkep (harf/çerçeve) paydada sayılmaz.
        var near = 0
        var mid = 0
        for (y in rect.top until rect.bottom) {
            for (x in rect.left until rect.right) {
                if (x !in 0 until width || y !in 0 until height) continue
                val d = colorDistance(pixels[y * width + x], dominantBg)
                when {
                    d <= BG_TOLERANCE -> near++
                    d <= GLYPH_TOLERANCE -> mid++
                }
            }
        }
        val flatness = if (near + mid == 0) 1f else near.toFloat() / (near + mid)
        return if (flatness >= 0.90f) CleanMethod.SOLID else CleanMethod.TELEA
    }

    private fun centerRect(rect: BubbleBox, insetFraction: Float): BubbleBox {
        val dx = (rect.width * insetFraction).toInt()
        val dy = (rect.height * insetFraction).toInt()
        return BubbleBox.of(rect.left + dx, rect.top + dy, rect.right - dx, rect.bottom - dy)
            .let { if (it.width <= 0 || it.height <= 0) rect else it }
    }

    private fun quadrantOccupancy(interior: BooleanArray, width: Int, rect: BubbleBox): List<Float> {
        val midX = (rect.left + rect.right) / 2
        val midY = (rect.top + rect.bottom) / 2
        val quadrants = listOf(
            rect.left until midX to (rect.top until midY),
            midX until rect.right to (rect.top until midY),
            rect.left until midX to (midY until rect.bottom),
            midX until rect.right to (midY until rect.bottom),
        )
        return quadrants.map { (xs, ys) ->
            var total = 0
            var inside = 0
            for (y in ys) {
                for (x in xs) {
                    total++
                    if (interior[y * width + x]) inside++
                }
            }
            if (total == 0) 0f else inside.toFloat() / total
        }
    }

    private fun isVerifiedCarvedCorner(interior: BooleanArray, width: Int, rect: BubbleBox): Boolean {
        val occ = quadrantOccupancy(interior, width, rect)
        val minOcc = occ.minOrNull() ?: 0f
        val maxOcc = occ.maxOrNull() ?: 0f
        // Asimetrik oyuk: bir köşe boş, diğerleri dolu.
        return minOcc < 0.35f && maxOcc >= 0.60f
    }

    /** Histogram tabanlı en büyük iç dikdörtgen (LIR). */
    fun largestInscribedRectangle(binary: BooleanArray, width: Int, height: Int, region: BubbleBox): BubbleBox? {
        val heights = IntArray(max(1, region.width))
        var best: BubbleBox? = null
        var bestArea = 0L
        val stack = ArrayDeque<Int>()
        for (y in region.top until region.bottom) {
            for (lx in 0 until region.width) {
                val x = region.left + lx
                heights[lx] = if (binary[y * width + x]) heights[lx] + 1 else 0
            }
            stack.clear()
            for (lx in 0..region.width) {
                val cur = if (lx < region.width) heights[lx] else 0
                while (stack.isNotEmpty() && cur < heights[stack.last()]) {
                    val h = heights[stack.removeLast()]
                    val leftIdx = if (stack.isEmpty()) 0 else stack.last() + 1
                    val w = lx - leftIdx
                    val area = h.toLong() * w
                    if (area > bestArea && h > 0 && w > 0) {
                        bestArea = area
                        val topY = y - h + 1
                        best = BubbleBox.of(region.left + leftIdx, topY, region.left + leftIdx + w, y + 1)
                    }
                }
                stack.addLast(lx)
            }
        }
        return best
    }

    private fun computeTargetRect(
        interior: BooleanArray,
        width: Int,
        height: Int,
        rect: BubbleBox,
        contourVerified: Boolean,
        onnxBubble: Boolean,
    ): Pair<BubbleBox, Boolean> {
        val carved = contourVerified && isVerifiedCarvedCorner(interior, width, rect)
        val candidate: BubbleBox? = if (carved) {
            largestInscribedRectangle(interior, width, height, rect)
        } else {
            // Satır kırpma (trimTail): çerçeve bandı (2px) dışındaki satırlarda
            // doluluk eşiğinin altındaki baş/son satırlar atılır.
            var top = rect.top + 2
            var bottom = rect.bottom - 2
            while (top < bottom && rowOccupancy(interior, width, rect, top) < 0.20f) top++
            while (bottom > top && rowOccupancy(interior, width, rect, bottom - 1) < 0.20f) bottom--
            if (bottom > top) BubbleBox(rect.left, top, rect.right, bottom) else null
        }

        val fallback = centerRect(rect, insetFraction = 0.10f)
        if (candidate == null) return fallback to false

        // Dikenli koruma: kalan yükseklik <%50 veya merkez kayması >%15 ise
        // (doğrulanmış oyuk hariç) iptal et, tam merkez dikdörtgeni kullan.
        val heightRatio = candidate.height.toFloat() / rect.height.coerceAtLeast(1)
        val shiftX = abs(candidate.centerX - rect.centerX) / rect.width.coerceAtLeast(1)
        val shiftY = abs(candidate.centerY - rect.centerY) / rect.height.coerceAtLeast(1)
        val spiky = heightRatio < 0.50f || shiftX > 0.15f || shiftY > 0.15f
        val result = if (spiky && !carved) fallback else candidate
        // ONNX baloncuk: hedef dikdörtgen kutu içinde kalır (#26).
        val clamped = if (onnxBubble) {
            BubbleBox.of(
                result.left.coerceIn(rect.left, rect.right),
                result.top.coerceIn(rect.top, rect.bottom),
                result.right.coerceIn(rect.left, rect.right),
                result.bottom.coerceIn(rect.top, rect.bottom),
            ).let { if (it.width <= 0 || it.height <= 0) fallback else it }
        } else {
            result
        }
        return clamped to carved
    }

    private fun rowOccupancy(interior: BooleanArray, width: Int, rect: BubbleBox, y: Int): Float {
        // Çerçeve duvarları (2px yan bantlar) doluluk hesabına katılmaz.
        val from = rect.left + 2
        val until = rect.right - 2
        val count = (until - from).coerceAtLeast(0)
        if (count <= 0) return 0f
        var inside = 0
        for (x in from until until) {
            if (interior[y * width + x]) inside++
        }
        return inside.toFloat() / count
    }
}
