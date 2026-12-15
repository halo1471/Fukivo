package com.example.panelceviri.ml.detection

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF

/**
 * Oval baloncuk konturu dışı 4 köşeyi maskeler: OCR yalnızca kontur içini görür.
 * Kaynak bitmap değiştirilmez; yeni bitmap döndürülür (sahibi çağırandır).
 */
object BubbleContourMask {

    fun maskOutsideBubbleContourForOcr(
        source: Bitmap,
        contourPoints: List<Pair<Int, Int>>? = null,
    ): Bitmap {
        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        // Kontur disi alan BEYAZ olur: ML Kit siyah dolguyu degil beyaz
        // zemini "bos" sayar; siyah dolgu bazi cihazlarda InputImage hatasi
        // uretiyordu. Beyaz dolgu kenar maskesiyle de uyumludur.
        canvas.drawColor(Color.WHITE)
        val clip = Path()
        if (contourPoints.isNullOrEmpty()) {
            clip.addOval(
                RectF(0f, 0f, source.width.toFloat(), source.height.toFloat()),
                Path.Direction.CW,
            )
        } else {
            clip.moveTo(contourPoints.first().first.toFloat(), contourPoints.first().second.toFloat())
            for ((x, y) in contourPoints.drop(1)) {
                clip.lineTo(x.toFloat(), y.toFloat())
            }
            clip.close()
        }
        canvas.save()
        canvas.clipPath(clip)
        canvas.drawBitmap(source, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        canvas.restore()
        return out
    }
}
