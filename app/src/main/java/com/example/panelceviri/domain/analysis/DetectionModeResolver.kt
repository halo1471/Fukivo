package com.example.panelceviri.domain.analysis

/**
 * İstenen algılama modunu kurulu model durumuna göre çözer (Aşama 13.2, saf).
 *
 * Eksik model uygulamayı engellemez; analiz her zaman çalışabilir bir hatta
 * düşer ve çağıran düşüşü loglar:
 * - Ascon yoksa baloncuk isteyen modlar Paddle'a (varsa) ya da ML Kit'e düşer.
 * - Paddle yoksa Paddle isteyen modlar Ascon'a (varsa) ya da ML Kit'e düşer.
 */
object DetectionModeResolver {

    fun resolve(
        requested: DetectionPipelineMode,
        asconInstalled: Boolean,
        paddleInstalled: Boolean,
    ): DetectionPipelineMode = when (requested) {
        DetectionPipelineMode.MLKIT_FALLBACK -> DetectionPipelineMode.MLKIT_FALLBACK
        DetectionPipelineMode.BUBBLE_PLUS_MLKIT ->
            if (asconInstalled) {
                DetectionPipelineMode.BUBBLE_PLUS_MLKIT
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
            asconInstalled -> DetectionPipelineMode.BUBBLE_PLUS_MLKIT
            else -> DetectionPipelineMode.MLKIT_FALLBACK
        }
    }
}
