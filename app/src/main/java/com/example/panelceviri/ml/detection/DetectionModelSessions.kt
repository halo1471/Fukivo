package com.example.panelceviri.ml.detection

import com.example.panelceviri.domain.detection.DetectionModelKind
import com.example.panelceviri.domain.detection.ModelSessionReleaser
import com.example.panelceviri.ml.detection.ascon.AsconBubbleDetector
import com.example.panelceviri.ml.ocr.paddle.PaddleOcrEngine
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Model silme/içe aktarma akışında açık ONNX oturumlarını kapatır (Aşama 13).
 *
 * Ascon silinince Ascon dedektörü, Paddle det/rec/sözlük silinince Paddle
 * motoru bırakılır; eski asset tabanlı ONNX oturumu silinemez (APK içi),
 * bu yüzden ona karşılık gelen bir yuva yoktur.
 */
@Singleton
class DetectionModelSessions @Inject constructor(
    private val asconBubbleDetector: AsconBubbleDetector,
    private val paddleOcrEngine: PaddleOcrEngine,
) : ModelSessionReleaser {

    override suspend fun release(kind: DetectionModelKind) {
        when (kind) {
            DetectionModelKind.ASCON_BUBBLE -> asconBubbleDetector.releaseSessions()
            DetectionModelKind.PADDLE_DET,
            DetectionModelKind.PADDLE_REC,
            DetectionModelKind.PADDLE_DICT -> paddleOcrEngine.release()
        }
    }
}
