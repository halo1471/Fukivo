package com.example.panelceviri.domain.detection

import com.example.panelceviri.domain.analysis.DetectionPipelineMode

/**
 * Model kurulum planı ve güvenli mod düşüşü (Aşama 13.1, saf Kotlin).
 *
 * Aşama 13.1 hatası: "Modelleri indir" yalnız **aktif modun** istediği modeli
 * indiriyordu; varsayılan mod ([DetectionPipelineMode.ASCON_MLKIT]) için
 * yalnız Ascon iniyor, Paddle modelleri hiç inmiyor ve Paddle modları kalıcı
 * olarak kilitli kalıyordu. Bu nesne eksik listesini tüm kayıt defterinden
 * üretir; silme sonrası düşüş kuralı da burada tek yerde tutulur.
 */
object ModelInstallPlan {

    /**
     * Kayıt defteri sırasına göre eksik modeller (Ascon, Det, Rec, Sözlük).
     * ONNX_LEGACY (67 MB) toplu indirme listesine DAHİL DEĞİLDİR: yalnız
     * satırındaki tekil "İndir" ile kurulur (Baş Mimar şartı 4).
     */
    fun missingKinds(installed: Set<DetectionModelKind>): List<DetectionModelKind> =
        DetectionModelRegistry.all.map { it.kind }
            .filterNot { it == DetectionModelKind.ONNX_LEGACY || it in installed }

    /** Modun gerektirdiği tüm dosyalar kurulu mu? */
    fun isSatisfied(mode: DetectionPipelineMode, installed: Set<DetectionModelKind>): Boolean =
        DetectionModelRegistry.requiredFor(mode).all { it.kind in installed }

    /** "Tüm modeller hazır" yalnız dört dosya da doğrulandığında doğrudur. */
    fun allReady(installed: Set<DetectionModelKind>): Boolean = missingKinds(installed).isEmpty()

    fun paddleInstalled(installed: Set<DetectionModelKind>): Boolean =
        listOf(
            DetectionModelKind.PADDLE_DET,
            DetectionModelKind.PADDLE_REC,
            DetectionModelKind.PADDLE_DICT,
        ).all { it in installed }

    /**
     * Silme sonrası aktif mod artık karşılanamıyorsa güvenli düşüş:
     * Ascon duruyorsa [DetectionPipelineMode.ASCON_MLKIT], o da yoksa
     * [DetectionPipelineMode.MLKIT_FALLBACK]. Mod hâlâ karşılanıyorsa korunur.
     */
    fun fallbackAfterDelete(
        current: DetectionPipelineMode,
        installed: Set<DetectionModelKind>,
    ): DetectionPipelineMode {
        if (isSatisfied(current, installed)) return current
        if (isSatisfied(DetectionPipelineMode.ASCON_MLKIT, installed)) {
            return DetectionPipelineMode.ASCON_MLKIT
        }
        return DetectionPipelineMode.MLKIT_FALLBACK
    }

    fun displayName(kind: DetectionModelKind): String = when (kind) {
        DetectionModelKind.ASCON_BUBBLE -> "Ascon Baloncuk Dedektörü"
        DetectionModelKind.PADDLE_DET -> "PaddleOCR Det"
        DetectionModelKind.PADDLE_REC -> "PaddleOCR Rec"
        DetectionModelKind.PADDLE_DICT -> "PaddleOCR Sözlük"
        DetectionModelKind.ONNX_LEGACY -> "ONNX Eski Dedektör (RT-DETR)"
    }

    /**
     * Dürüst durum metni: kısmi kurulumda "hazır" denmez.
     * Yalnız Ascon varsa "Ascon indirildi (Paddle modelleri eksik)" der.
     */
    fun statusMessage(installed: Set<DetectionModelKind>): String {
        if (allReady(installed)) {
            return "Tüm modeller hazır. Mod seçimini değiştirebilirsiniz."
        }
        if (installed.isEmpty()) {
            return "Model kurulu değil; en az bir model indirin."
        }
        val ascon = DetectionModelKind.ASCON_BUBBLE in installed
        val paddle = paddleInstalled(installed)
        val anyPaddle = installed.any { it in PADDLE_KINDS }
        return when {
            ascon && !anyPaddle -> "Ascon indirildi (Paddle modelleri eksik)."
            !ascon && paddle -> "Paddle modelleri indirildi (Ascon eksik)."
            else -> {
                val missing = missingKinds(installed).joinToString(", ") { displayName(it) }
                "Eksik modeller: $missing"
            }
        }
    }

    private val PADDLE_KINDS = setOf(
        DetectionModelKind.PADDLE_DET,
        DetectionModelKind.PADDLE_REC,
        DetectionModelKind.PADDLE_DICT,
    )
}
