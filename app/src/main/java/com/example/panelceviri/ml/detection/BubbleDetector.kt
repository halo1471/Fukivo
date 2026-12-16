package com.example.panelceviri.ml.detection

import android.graphics.Bitmap
import com.example.panelceviri.domain.analysis.BubbleBox
import com.example.panelceviri.domain.analysis.BubbleType
import com.example.panelceviri.domain.analysis.DetectionSource

/** Dedektör ham çıktısı; kutu, dedektörün çalıştığı bitmap koordinatlarındadır. */
data class RawDetection(
    val box: BubbleBox,
    val type: BubbleType,
    val detectionSource: DetectionSource,
    val score: Float,
    val bubbleRegionPresent: Boolean = false,
    val textHint: String? = null,
    val maxLineAngleDeg: Float = 0f,
    val maxLineHeightPx: Int = 0,
    /** Kutu çevresi zemin istatistiği (arka plan yazısı filtresi için, kalıcı değil). */
    val bgLum: Float? = null,
    val bgVariance: Float? = null,
    val bgSaturation: Float? = null,
    val fgSaturation: Float? = null,
    /** ONNX sınıf indeksi (0 bubble, 1 text_bubble, 2 text_free); ONNX değilse null. */
    val onnxClassIndex: Int? = null,
)

/** Aktif dedektörün kullanıcıya gösterilen bilgileri. */
data class DetectorInfo(
    val name: String,
    val modelAvailable: Boolean,
    val classLabels: List<String>,
    val inputWidth: Int,
    val inputHeight: Int,
)

interface BubbleDetector {
    val name: String
    suspend fun info(): DetectorInfo
    suspend fun detect(bitmap: Bitmap): List<RawDetection>
}
