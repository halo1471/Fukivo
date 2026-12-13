package com.example.panelceviri.ml.ocr

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.example.panelceviri.domain.analysis.SourceLang
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.TextRecognizerOptionsInterface
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/** ML Kit Task await yardımcısı (ek bağımlılık olmadan). */
suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { continuation ->
    addOnSuccessListener { result ->
        if (continuation.isActive) continuation.resume(result)
    }
    addOnFailureListener { error ->
        if (continuation.isActive) continuation.resumeWithException(error)
    }
    addOnCanceledListener {
        if (continuation.isActive) continuation.cancel()
    }
    // ML Kit Task iptali desteklenmez; sonuç geldiğinde continuation zaten pasif olur.
}

/** Script başına recognizer fabrikası; istemciler yeniden kullanılır. */
object MlKitRecognizers {

    fun optionsFor(lang: SourceLang): TextRecognizerOptionsInterface = when (lang) {
        SourceLang.KOREAN -> KoreanTextRecognizerOptions.Builder().build()
        SourceLang.JAPANESE -> JapaneseTextRecognizerOptions.Builder().build()
        SourceLang.CHINESE -> ChineseTextRecognizerOptions.Builder().build()
        SourceLang.LATIN, SourceLang.AUTO -> TextRecognizerOptions.DEFAULT_OPTIONS
    }

    fun create(lang: SourceLang): TextRecognizer = TextRecognition.getClient(optionsFor(lang))

    /**
     * ML Kit'in 32 px alt sınırına karşı koruma: bitmap yeterince büyükse
     * aynen (kopyasız) döner; bir boyutu küçükse beyaz tuval üzerinde
     * ortalanmış padding'li geçici bitmap üretir. Boş/recycle edilmiş
     * bitmap'te null döner (çağıran InputImage oluşturmamalıdır).
     * Dönen geçici bitmap'in sahipliği çağırandadır.
     */
    fun ensureMlKitMinSize(bitmap: Bitmap, minPx: Int = 32): Bitmap? {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return null
        if (bitmap.width >= minPx && bitmap.height >= minPx) return bitmap
        val targetWidth = maxOf(bitmap.width, minPx)
        val targetHeight = maxOf(bitmap.height, minPx)
        val padded = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(padded)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(
            bitmap,
            (targetWidth - bitmap.width) / 2f,
            (targetHeight - bitmap.height) / 2f,
            Paint(Paint.FILTER_BITMAP_FLAG),
        )
        return padded
    }

    /**
     * Tek ML Kit giriş noktası. Küçük/boş bitmap'ler [ensureMlKitMinSize] ile
     * hazırlanır; yalnızca üretilen kopya recycle edilir, kaynak bitmap'e
     * dokunulmaz. Boş girdide null döner.
     */
    suspend fun process(recognizer: TextRecognizer, bitmap: Bitmap): Text? {
        val prepared = ensureMlKitMinSize(bitmap) ?: return null
        return try {
            recognizer.process(InputImage.fromBitmap(prepared, 0)).awaitResult()
        } finally {
            if (prepared !== bitmap) runCatching { prepared.recycle() }
        }
    }

    /** Satır açısı (varsa) ve satır yükseklikleri dahil toplu OCR sonucu. */
    fun toOcrResult(visionText: Text): OcrResult {
        val confidences = mutableListOf<Float>()
        var maxAngle = 0f
        var maxLineHeight = 0
        for (block in visionText.textBlocks) {
            for (line in block.lines) {
                runCatching {
                    val angle = line.angle
                    if (kotlin.math.abs(angle) > kotlin.math.abs(maxAngle)) maxAngle = angle
                }
                line.boundingBox?.let { rect ->
                    maxLineHeight = maxOf(maxLineHeight, rect.height())
                }
                for (element in line.elements) {
                    element.confidence?.let { confidences += it }
                }
            }
        }
        return OcrResult(
            text = visionText.text,
            confidence = confidences.takeIf { it.isNotEmpty() }?.average()?.toFloat(),
            maxLineAngleDeg = maxAngle,
            maxLineHeightPx = maxLineHeight,
        )
    }
}
