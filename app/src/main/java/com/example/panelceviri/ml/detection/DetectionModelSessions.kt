package com.example.panelceviri.ml.detection

import android.util.Log
import com.example.panelceviri.domain.detection.DetectionModelKind
import com.example.panelceviri.domain.detection.ModelSessionReleaser
import com.example.panelceviri.ml.detection.ascon.AsconBubbleDetector
import com.example.panelceviri.ml.ocr.paddle.PaddleOcrEngine
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException

/**
 * Model silme/içe aktarma akışında açık ONNX oturumlarını kapatır (Aşama 13).
 *
 * Ascon silinince Ascon dedektörü, Paddle det/rec/sözlük silinince Paddle
 * motoru bırakılır; eski asset tabanlı ONNX oturumu silinemez (APK içi),
 * bu yüzden ona karşılık gelen bir yuva yoktur. Hatalar yutulmaz: Log.w
 * yazılır (silme akışı yine de sürer).
 */
@Singleton
class DetectionModelSessions @Inject constructor(
    private val asconBubbleDetector: AsconBubbleDetector,
    private val paddleOcrEngine: PaddleOcrEngine,
    private val onnxBubbleDetector: OnnxBubbleDetector,
) : ModelSessionReleaser {

    override suspend fun release(kind: DetectionModelKind) {
        try {
            when (kind) {
                DetectionModelKind.ASCON_BUBBLE -> asconBubbleDetector.releaseSessions()
                DetectionModelKind.PADDLE_DET,
                DetectionModelKind.PADDLE_REC,
                DetectionModelKind.PADDLE_DICT -> paddleOcrEngine.release()
                DetectionModelKind.ONNX_LEGACY -> onnxBubbleDetector.releaseSession()
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (throwable: Throwable) {
            Log.w(
                TAG,
                "ONNX oturumu bırakılamadı kind=$kind: " +
                    "${throwable.javaClass.simpleName}: ${throwable.message}",
                throwable,
            )
        }
    }

    companion object {
        private const val TAG = "ModelSessions"
    }
}
