package com.example.panelceviri.ml.ocr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import kotlin.math.max

/**
 * İkinci geçiş OCR için bitmap varyantları üretir: beyaz padding,
 * kontrast/ikili eşikleme ve invert. Kaynak bitmap değiştirilmez;
 * varyantların sahibi çağıran taraftır ve recycle etmelidir.
 */
object OcrVariants {

    fun paddedWhite(source: Bitmap, padPx: Int): Bitmap {
        val w = source.width + padPx * 2
        val h = source.height + padPx * 2
        val out = Bitmap.createBitmap(max(1, w), max(1, h), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(source, padPx.toFloat(), padPx.toFloat(), Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    fun binaryThreshold(source: Bitmap, threshold: Int = 180): Bitmap {
        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(source.width * source.height)
        source.getPixels(pixels, 0, source.width, 0, 0, source.width, source.height)
        for (i in pixels.indices) {
            val pixel = pixels[i]
            val luminance = (0.299 * Color.red(pixel) + 0.587 * Color.green(pixel) +
                0.114 * Color.blue(pixel)).toInt()
            pixels[i] = if (luminance >= threshold) Color.WHITE else Color.BLACK
        }
        out.setPixels(pixels, 0, source.width, 0, 0, source.width, source.height)
        return out
    }

    /**
     * max(R,G,B) invert varyantı (#53): koyu renkli harflerin (koyu kırmızı/mavi/mor)
     * siyah baloncukta parlaklığa göre kaybolmasını önler; her piksel
     * `255 - max(R,G,B)` gri değerine çevrilir.
     */
    fun invertedMaxChannelPixel(argb: Int): Int {
        val r = Color.red(argb)
        val g = Color.green(argb)
        val b = Color.blue(argb)
        val v = 255 - maxOf(r, g, b)
        return Color.rgb(v, v, v)
    }

    fun invertedMaxChannel(source: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(source.width * source.height)
        source.getPixels(pixels, 0, source.width, 0, 0, source.width, source.height)
        for (i in pixels.indices) {
            pixels[i] = invertedMaxChannelPixel(pixels[i])
        }
        out.setPixels(pixels, 0, source.width, 0, 0, source.width, source.height)
        return out
    }

    /** Ortalama parlaklık (adım 16 örneklemesi); koyu kırpım seçimi için. */
    fun meanLuminance(source: Bitmap): Float {
        val w = source.width
        val h = source.height
        if (w <= 0 || h <= 0) return 255f
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)
        var sum = 0L
        var count = 0
        var i = 0
        while (i < pixels.size) {
            val p = pixels[i]
            sum += (0.299 * Color.red(p) + 0.587 * Color.green(p) + 0.114 * Color.blue(p)).toLong()
            count++
            i += 16
        }
        return if (count == 0) 255f else sum.toFloat() / count
    }

    fun inverted(source: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(source.width * source.height)
        source.getPixels(pixels, 0, source.width, 0, 0, source.width, source.height)
        for (i in pixels.indices) {
            val pixel = pixels[i]
            pixels[i] = Color.rgb(
                255 - Color.red(pixel),
                255 - Color.green(pixel),
                255 - Color.blue(pixel),
            )
        }
        out.setPixels(pixels, 0, source.width, 0, 0, source.width, source.height)
        return out
    }
}
