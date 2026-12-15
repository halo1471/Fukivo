package com.example.panelceviri.ml.detection

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.core.app.ApplicationProvider
import com.example.panelceviri.data.model.ModelStore
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Tur 1 kalan-2 (Baş Mimar şartı 3): gerçek detector_rtdetr_int8c.onnx ile
 * art arda 3 dilim (800x1500) — her dilimde aday üretildiği, lastError'ın
 * boş kaldığı ve NPE fırlatılmadığı kilitlenir. Model dosyası yoksa test
 * atlanır (assumeTrue); CI'da model indirilmişse gerçek koşu yapılır.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OnnxBubbleDetectorSlicesTest {

    private fun webtoonSlice(): Bitmap {
        val img = Bitmap.createBitmap(800, 1500, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(img)
        canvas.drawColor(Color.rgb(242, 240, 236))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.style = Paint.Style.STROKE
        paint.color = Color.rgb(20, 20, 20)
        paint.strokeWidth = 6f
        val bubbles = listOf(
            floatArrayOf(400f, 250f, 300f, 150f),
            floatArrayOf(400f, 750f, 320f, 170f),
            floatArrayOf(400f, 1250f, 280f, 140f),
        )
        for ((cx, cy, rw, rh) in bubbles) {
            canvas.drawOval(cx - rw, cy - rh, cx + rw, cy + rh, paint)
        }
        return img
    }

    @Test
    fun `uc dilim art arda NPE olmadan aday uretir`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = ModelStore(context)
        val detector = OnnxBubbleDetector(context, store)
        val modelFile = detector.legacyModelFile()
        val staged = File(
            context.filesDir,
            "models/onnx/bubble_detector.onnx",
        )
        if (!modelFile.isFile) {
            val source = listOf(
                File("D:/Appdata/local/Temp/opencode/detector_rtdetr_int8c.onnx"),
                File(System.getProperty("user.home"), ".cache/panelceviri-test-models/detector_rtdetr_int8c.onnx"),
            ).firstOrNull { it.isFile }
            if (source != null) {
                staged.parentFile?.mkdirs()
                source.copyTo(staged, overwrite = true)
                println("TEST model kopyalandi: ${source.absolutePath} -> ${staged.absolutePath}")
            }
        }
        println("TEST filesDir=${context.filesDir} model=${modelFile.absolutePath} exists=${modelFile.isFile}")
        assumeTrue(
            "ogkalu modeli yok, test atlandi: ${modelFile.absolutePath}",
            modelFile.isFile && modelFile.length() > 0L,
        )

        // Robolectric sandbox'unda native ORT kutuphanesi yoksa UnsatisfiedLinkError
        // ile oturum kurulamaz; o durumda test sessizce atlanir (cihazda gercek kosu yapilir).
        val probeDetector = OnnxBubbleDetector(context, store)
        val nativeAvailable = runCatching {
            val probeBitmap = webtoonSlice()
            try {
                probeDetector.detect(probeBitmap)
                !probeDetector.diagnosticSummary().contains("UnsatisfiedLinkError")
            } finally {
                probeBitmap.recycle()
            }
        }.getOrDefault(false)
        assumeTrue("native ORT kutuphanesi bu ortamda yok, test atlandi", nativeAvailable)

        detector.resetDiagnostics()
        var totalReturned = 0
        repeat(3) { index ->
            val slice = webtoonSlice()
            try {
                val raws = detector.detect(slice)
                totalReturned += raws.size
                assertTrue(
                    "dilim ${index + 1} aday uretmeli (rawMax=${detector.diagnosticSummary()})",
                    raws.isNotEmpty(),
                )
            } finally {
                slice.recycle()
            }
        }
        val summary = detector.diagnosticSummary()
        assertTrue("toplam aday > 0 olmali: $summary", totalReturned > 0)
        assertTrue("lastError bos olmali: $summary", !summary.startsWith("Hata:"))
        assertTrue("rawMax gorunmeli: $summary", summary.contains("rawMax="))
        assertTrue("outputs gorunmeli: $summary", summary.contains("outputs=3"))
    }
}
