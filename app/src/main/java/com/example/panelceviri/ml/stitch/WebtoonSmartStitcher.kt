package com.example.panelceviri.ml.stitch

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import java.io.File
import kotlin.math.abs
import kotlin.math.min

/** Akıllı dilimleme sonucu: yeni güvenli sayfalar ve kaynak sayfa sayısı. */
data class StitchResult(
    val outputFiles: List<File>,
    val sourcePageCount: Int,
    val totalMs: Long,
    /** Güvenli boşluk bulunamayıp MAX_SLICE_HEIGHT_PX'te zorunlu kesim sayısı. */
    val emergencyCuts: Int = 0,
)

/**
 * Webtoon/manhwa akıllı yeniden dilimleyici (Koharu `strip.rs` algoritmasından
 * esinli; MIT/Apache-2.0). Tüm serilerde genel çalışır:
 *
 * - Yalnızca dikey şerit serilere dokunur ([isWebtoonSeries]): sayfa genişlikleri
 *   aynı (±%3), toplam yükseklik 2×[TARGET_HEIGHT_PX]'den büyük ve dikey karakterde.
 * - Bir satır "düz"dür ([isFlatRow]): 5 px kenar payı atılır; ardışık pikseller
 *   arasındaki en büyük kanal farkı [MAX_CHANNEL_STEP]'i satırın ≥%98'inde geçmez.
 *   Baloncuk çerçevesi/metni geçen satır asla düz çıkmaz.
 * - Güvenli kesim ([findSafeCutY]): en az [MIN_GUTTER_ROWS] ardışık düz satır,
 *   kesim hedefi [TARGET_HEIGHT_PX]'e en yakın bandın merkezi.
 * - [restitchFiles] akışlıdır: 77 sayfa tek dev bitmap'e birleştirilmez; en fazla
 *   [MAX_SLICE_HEIGHT_PX] + bir sayfa boyunda tampon (~10-25 MB) kullanılır.
 */
object WebtoonSmartStitcher {

    const val TARGET_HEIGHT_PX = 1920
    const val MIN_SLICE_HEIGHT_PX = 1200
    const val MAX_SLICE_HEIGHT_PX = 3600
    const val MIN_GUTTER_ROWS = 30
    const val EDGE_MARGIN_PX = 5

    /** Komşu piksel çiftleri arasında izin verilen en büyük kanal farkı (sıfır istisna). */
    const val ADJACENT_MAX_DIFF = 20

    /** Satır boyunca izin verilen en büyük kanal aralığı (max - min). */
    const val ROW_RANGE_MAX_DIFF = 32
    const val WIDTH_TOLERANCE = 0.03f

    /** Genişlik tutarlılığı: sayfaların en az bu oranı medyan genişlikte olmalı. */
    const val MIN_WIDTH_CONSISTENCY = 0.90f

    /**
     * Webtoon uygunluk kapısı: en az 2 sayfa, sayfaların en az %90'ı medyan
     * genişlikte (±%3), toplam yükseklik > 2×[TARGET_HEIGHT_PX] ve ortalama sayfa
     * dikey (yükseklik ≥ genişlik). Tek tük küçük logo/banner sayfası seriyi elemez;
     * klasik manga sayfaları veya yatay çift sayfalar false döner.
     */
    fun isWebtoonSeries(dimensions: List<Pair<Int, Int>>): Boolean {
        if (dimensions.size < 2) return false
        if (dimensions.any { it.first <= 0 || it.second <= 0 }) return false
        val widths = dimensions.map { it.first }
        val reference = widths.sorted()[widths.size / 2]
        val tolerance = maxOf(1, (reference * WIDTH_TOLERANCE).toInt())
        val consistent = widths.count { abs(it - reference) <= tolerance }
        if (consistent.toFloat() / widths.size.toFloat() < MIN_WIDTH_CONSISTENCY) return false
        val totalHeight = dimensions.sumOf { it.second }
        if (totalHeight <= 2 * TARGET_HEIGHT_PX) return false
        val averageWidth = widths.average()
        val averageHeight = dimensions.map { it.second }.average()
        return averageHeight >= averageWidth
    }

    /**
     * Satır düz mü (kesin kural): 5 px kenar payı atılır; satırdaki TÜM ardışık
     * piksel çiftleri `max(|ΔR|,|ΔG|,|ΔB|) <= [ADJACENT_MAX_DIFF]` ve satırın
     * global kanal aralığı `[ROW_RANGE_MAX_DIFF]` altında olmalı. Tek bir ince
     * baloncuk çizgisi veya çerçevesiz beyaz baloncuk/gri zemin farkı satırı eler.
     */
    fun isFlatRow(row: IntArray, width: Int, margin: Int = EDGE_MARGIN_PX): Boolean {
        if (width <= 2 * margin + 1) return false
        var minR = 255
        var maxR = 0
        var minG = 255
        var maxG = 0
        var minB = 255
        var maxB = 0
        var previous = 0
        for (x in margin until width - margin) {
            val pixel = row[x]
            val r = (pixel shr 16) and 0xFF
            val g = (pixel shr 8) and 0xFF
            val b = pixel and 0xFF
            if (x > margin) {
                val diff = maxOf(
                    abs(r - ((previous shr 16) and 0xFF)),
                    abs(g - ((previous shr 8) and 0xFF)),
                    abs(b - (previous and 0xFF)),
                )
                if (diff > ADJACENT_MAX_DIFF) return false
            }
            if (r < minR) minR = r
            if (r > maxR) maxR = r
            if (g < minG) minG = g
            if (g > maxG) maxG = g
            if (b < minB) minB = b
            if (b > maxB) maxB = b
            previous = pixel
        }
        return maxR - minR <= ROW_RANGE_MAX_DIFF &&
            maxG - minG <= ROW_RANGE_MAX_DIFF &&
            maxB - minB <= ROW_RANGE_MAX_DIFF
    }

    /**
     * [sliceStart]'tan itibaren [MIN_SLICE_HEIGHT_PX]..[MAX_SLICE_HEIGHT_PX]
     * aralığında en az [MIN_GUTTER_ROWS] ardışık düz satır süren bantların
     * merkezlerinden [TARGET_HEIGHT_PX]'e en yakınını döndürür; yoksa null.
     */
    fun findSafeCutY(flatRows: BooleanArray, sliceStart: Int, bufferHeight: Int): Int? {
        val from = (sliceStart + MIN_SLICE_HEIGHT_PX).coerceAtMost(bufferHeight)
        val to = min(sliceStart + MAX_SLICE_HEIGHT_PX, bufferHeight)
        if (to <= from) return null
        var best: Int? = null
        var bestDistance = Int.MAX_VALUE
        var runStart = -1
        fun consider(runEnd: Int) {
            if (runStart < 0 || runEnd - runStart < MIN_GUTTER_ROWS) return
            val center = (runStart + runEnd) / 2
            val distance = abs(center - (sliceStart + TARGET_HEIGHT_PX))
            if (distance < bestDistance) {
                bestDistance = distance
                best = center
            }
        }
        for (y in from until to) {
            if (flatRows[y]) {
                if (runStart < 0) runStart = y
            } else {
                consider(y)
                runStart = -1
            }
        }
        consider(to)
        return best
    }

    /** Acil kesim: tampon [MAX_SLICE_HEIGHT_PX]'i aştıysa OOM koruması. */
    fun emergencyCutY(sliceStart: Int, bufferHeight: Int): Int? =
        if (bufferHeight - sliceStart >= MAX_SLICE_HEIGHT_PX) sliceStart + MAX_SLICE_HEIGHT_PX else null

    /**
     * Sayfa dosyalarını akışlı olarak güvenli dilimlere böler ve [outputDir]'e
     * kayıpsız PNG yazar. Tampon genişliği İLK sayfa değil, sayfaların baskın
     * (medyan) genişliğidir: afiş/logo sayfaları tüm bölümü ezmez. Tam eşleşen
     * sayfa 1:1 çizilir, %3 tolerans içindeki sayfa en/boy korunarak ölçeklenir,
     * aykırı genişlikteki sayfa esnetilmeden orijinal boyutuyla müstakil yazılır.
     * Tek dev bitmap yok: tampon en fazla [MAX_SLICE_HEIGHT_PX] + bir sayfa
     * boyundadır. Geçici Bitmap'ler try/finally ile geri dönüştürülür.
     * IO/CPU çağıranın dispatcher'ında çalışmalıdır.
     */
    fun restitchFiles(files: List<File>, outputDir: File): StitchResult {
        require(files.isNotEmpty()) { "kaynak sayfa yok" }
        if (!outputDir.isDirectory && !outputDir.mkdirs() && !outputDir.isDirectory) {
            error("çıktı klasörü oluşturulamadı: ${outputDir.absolutePath}")
        }
        val started = System.currentTimeMillis()
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val measured = files.map { file ->
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            bounds.outWidth to bounds.outHeight
        }
        val widths = measured.map { it.first }.filter { it > 0 }.sorted()
        require(widths.isNotEmpty()) { "sayfa boyutu okunamadı" }
        // Baskın (medyan) genişlik: afiş/logo sayfası tüm bölümü ezmez.
        val width = widths[widths.size / 2]
        val tolerance = (width * WIDTH_TOLERANCE).toInt()
        var maxScaledHeight = 1
        for ((pageWidth, pageHeight) in measured) {
            val scaled = when {
                pageWidth <= 0 || pageHeight <= 0 -> 1
                kotlin.math.abs(pageWidth - width) <= tolerance ->
                    (pageHeight.toLong() * width / pageWidth).toInt().coerceAtLeast(1)
                else -> pageHeight
            }
            maxScaledHeight = maxOf(maxScaledHeight, scaled)
        }

        val capacity = MAX_SLICE_HEIGHT_PX + maxScaledHeight
        val work = Bitmap.createBitmap(width, capacity, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(work)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        var usedHeight = 0
        var flatValid = 0
        var emergencyCuts = 0
        val outputs = mutableListOf<File>()
        val flatRows = BooleanArray(capacity)
        val rowPixels = IntArray(width)

        fun saveSlice(from: Int, to: Int) {
            val height = to - from
            if (height <= 0) return
            val slice = Bitmap.createBitmap(work, 0, from, width, height)
            try {
                val file = File(outputDir, String.format("%04d.png", outputs.size + 1))
                file.outputStream().buffered().use { out ->
                    if (!slice.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                        error("dilim yazılamadı: ${file.name}")
                    }
                }
                outputs += file
            } finally {
                if (!slice.isRecycled) slice.recycle()
            }
        }

        fun shiftRemainder(cutY: Int) {
            val remaining = usedHeight - cutY
            if (remaining <= 0) {
                usedHeight = 0
                flatValid = 0
                return
            }
            val temp = Bitmap.createBitmap(work, 0, cutY, width, remaining)
            try {
                canvas.drawColor(0, android.graphics.PorterDuff.Mode.CLEAR)
                canvas.drawBitmap(temp, 0f, 0f, null)
            } finally {
                if (!temp.isRecycled) temp.recycle()
            }
            System.arraycopy(flatRows, cutY, flatRows, 0, remaining)
            usedHeight = remaining
            flatValid = remaining
        }

        fun drainCuts() {
            while (usedHeight >= MIN_SLICE_HEIGHT_PX) {
                // Düz satır bayrakları artımlı: yalnız yeni satırlar taranır.
                for (y in flatValid until usedHeight) {
                    work.getPixels(rowPixels, 0, width, 0, y, width, 1)
                    flatRows[y] = isFlatRow(rowPixels, width)
                }
                flatValid = usedHeight
                var cut = findSafeCutY(flatRows, 0, usedHeight)
                if (cut == null) {
                    cut = emergencyCutY(0, usedHeight) ?: return
                    emergencyCuts++
                }
                saveSlice(0, cut)
                shiftRemainder(cut)
            }
        }

        fun flushBuffer() {
            if (usedHeight > 0) saveSlice(0, usedHeight)
            usedHeight = 0
            flatValid = 0
        }

        /** Aykırı genişlikteki sayfayı esnetmeden orijinal boyutuyla yazar. */
        fun writeStandalone(page: Bitmap) {
            val file = File(outputDir, String.format("%04d.png", outputs.size + 1))
            file.outputStream().buffered().use { out ->
                if (!page.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    error("sayfa yazılamadı: ${file.name}")
                }
            }
            outputs += file
        }

        for (file in files) {
            val page = BitmapFactory.decodeFile(file.absolutePath) ?: error("sayfa açılamadı: ${file.name}")
            try {
                val pageWidth = page.width
                val pageHeight = page.height
                if (kotlin.math.abs(pageWidth - width) > tolerance) {
                    // Aykırı genişlik (afiş/logo): tamponu boşalt, sayfayı kendi boyutuyla koru.
                    flushBuffer()
                    writeStandalone(page)
                } else {
                    val scaledHeight = if (pageWidth == width) {
                        pageHeight
                    } else {
                        (pageHeight.toLong() * width / pageWidth).toInt().coerceAtLeast(1)
                    }
                    if (usedHeight + scaledHeight > capacity) error("tampon taştı")
                    canvas.drawBitmap(
                        page,
                        Rect(0, 0, pageWidth, pageHeight),
                        Rect(0, usedHeight, width, usedHeight + scaledHeight),
                        paint,
                    )
                    usedHeight += scaledHeight
                }
            } finally {
                if (!page.isRecycled) page.recycle()
            }
            drainCuts()
        }
        flushBuffer()
        work.recycle()
        return StitchResult(
            outputFiles = outputs,
            sourcePageCount = files.size,
            totalMs = System.currentTimeMillis() - started,
            emergencyCuts = emergencyCuts,
        )
    }
}
