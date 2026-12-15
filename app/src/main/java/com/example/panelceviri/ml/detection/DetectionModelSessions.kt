package com.example.panelceviri.ml.detection

import com.example.panelceviri.domain.detection.DetectionModelKind
import com.example.panelceviri.domain.detection.ModelSessionReleaser
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Model silme akışında açık ONNX oturumlarını kapatır (Aşama 13.1).
 *
 * Ascon oturumu tek örnektir ve model türünden bağımsız tutulur; bu yüzden
 * her silmede kapatılır. Aşama 13.2'de Paddle det/rec oturumları da buraya
 * eklenecek.
 */
@Singleton
class DetectionModelSessions @Inject constructor(
    private val onnxBubbleDetector: OnnxBubbleDetector,
) : ModelSessionReleaser {

    override suspend fun release(kind: DetectionModelKind) {
        onnxBubbleDetector.releaseSessions()
    }
}
