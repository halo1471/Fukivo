package com.example.panelceviri.domain.analysis

/**
 * İstenen algılama modunu kurulu model durumuna göre çözer (Aşama 13.2, saf).
 *
 * Eksik model uygulamayı engellemez; analiz her zaman çalışabilir bir hatta
 * düşer ve çağıran düşüşü loglar:
 * - Ascon yoksa baloncuk isteyen modlar Paddle'a (varsa) ya da ML Kit'e düşer.
 * - Paddle yoksa Paddle isteyen modlar Ascon'a (varsa) ya da ML Kit'e düşer.
 * - Eski ONNX asset'i yoksa [ONNX_MLKIT] logla [MLKIT_FALLBACK]'a düşer
 *   (Baş Mimar şartı 4).
 */
object DetectionModeResolver {

    fun resolve(
        requested: DetectionPipelineMode,
        asconInstalled: Boolean,
        paddleInstalled: Boolean,
        onnxAssetAvailable: Boolean = true,
    ): DetectionPipelineMode = when (requested) {
        DetectionPipelineMode.MLKIT_FALLBACK -> DetectionPipelineMode.MLKIT_FALLBACK
        DetectionPipelineMode.ONNX_MLKIT ->
            if (onnxAssetAvailable) {
                DetectionPipelineMode.ONNX_MLKIT
            } else {
                DetectionPipelineMode.MLKIT_FALLBACK
            }
        DetectionPipelineMode.ASCON_MLKIT ->
            if (asconInstalled) {
                DetectionPipelineMode.ASCON_MLKIT
            } else {
                DetectionPipelineMode.MLKIT_FALLBACK
            }
        DetectionPipelineMode.PADDLE_GROUPED ->
            if (paddleInstalled) {
                DetectionPipelineMode.PADDLE_GROUPED
            } else {
                DetectionPipelineMode.MLKIT_FALLBACK
            }
        DetectionPipelineMode.BUBBLE_PLUS_PADDLE -> when {
            asconInstalled && paddleInstalled -> DetectionPipelineMode.BUBBLE_PLUS_PADDLE
            paddleInstalled -> DetectionPipelineMode.PADDLE_GROUPED
            asconInstalled -> DetectionPipelineMode.ASCON_MLKIT
            else -> DetectionPipelineMode.MLKIT_FALLBACK
        }
    }
}
