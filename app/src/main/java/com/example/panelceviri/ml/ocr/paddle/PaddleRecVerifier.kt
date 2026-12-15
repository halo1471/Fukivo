package com.example.panelceviri.ml.ocr.paddle

import ai.onnxruntime.OnnxTensor
import android.util.Log
import com.example.panelceviri.data.model.ModelStore
import com.example.panelceviri.domain.detection.DetectionModelRegistry
import java.nio.FloatBuffer
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Rec doğrulama sonucu (Ayarlar'da dürüst durum metni için). */
sealed interface RecVerificationResult {
    /** Deneme çıkarımı son çıktı sınıf sayısı sözlükle uyumlu. */
    data class Verified(val classCount: Int) : RecVerificationResult

    /** Modeller eksik; doğrulama henüz yapılamaz (hata değil). */
    data object NotReady : RecVerificationResult

    /** Zaten doğrulanmış; tekrar çalıştırılmaz. */
    data object AlreadyVerified : RecVerificationResult

    /** Sınıf sayısı uyuşmuyor veya çıkarım başarısız; açık hata gösterilir. */
    data class Failed(val message: String) : RecVerificationResult
}

/**
 * PP-OCRv6 Rec modelinin sözlükle uyumunu tek deneme çıkarımıyla sınar
 * (Baş Mimar şartı 2, Aşama 13.1+13.2).
 *
 * - Girdi: `[1,3,48,32]` sıfır tensörü (Dispatchers.Default).
 * - Doğrulama: son çıktı sınıf boyutu == sözlük girişi + 2 (blank + boşluk =
 *   18.710). Tutmazsa Paddle modları seçilemez ve açık hata yazılır.
 * - Kullanıcının daha önce indirdiği 21 MB Rec dosyası ModelStore alt klasör
 *   taşınmasıyla korunur; doğrulama bir kez başarılı olduktan sonra tekrar
 *   çalıştırılmaz. Oturum iş bitince kapatılır.
 */
@Singleton
class PaddleRecVerifier @Inject constructor(
    private val modelStore: ModelStore,
) {

    // Ana dedektör oturumlarından bağımsız, verify'e özel yuva.
    private val sessionHolder = com.example.panelceviri.ml.detection.OnnxSessionHolder()

    suspend fun verify(): RecVerificationResult = withContext(Dispatchers.Default) {
        modelStore.ensureMigrated()
        if (!modelStore.paddleInstalled()) {
            // Sözlük/rec eksikken doğrulama yapılamaz; hata sayılmaz.
            if (modelStore.recVerifiedClassCount() != 0) {
                modelStore.registerRecVerification(0)
            }
            return@withContext RecVerificationResult.NotReady
        }
        if (modelStore.isRecVerified()) {
            return@withContext RecVerificationResult.AlreadyVerified
        }
        val dict = loadDictionary()
            ?: return@withContext RecVerificationResult.Failed(
                "Sözlük okunamadı; ppocr_v6_dict.txt kurulu değil veya bozuk.",
            )
        val recFile = modelStore.fileFor(DetectionModelRegistry.PADDLE_REC)
        val result = runCatching {
            val key = "${recFile.absolutePath}:${recFile.length()}:${recFile.lastModified()}"
            val session = sessionHolder.obtainNamed(VERIFY_SLOT, key) { recFile.readBytes() }
                ?: error("Rec oturumu kurulamadı: ${recFile.name}")
            val env = sessionHolder.environmentOrNull()
                ?: error("ONNX Runtime ortamı alınamadı")
            val inputName = session.inputInfo.keys.firstOrNull()
                ?: error("Rec girdi adı okunamadı")
            val width = REC_TRIAL_WIDTH
            val height = PaddlePreprocess.REC_HEIGHT
            val input = FloatArray(3 * height * width)
            OnnxTensor.createTensor(
                env,
                FloatBuffer.wrap(input),
                longArrayOf(1, 3, height.toLong(), width.toLong()),
            ).use { tensor ->
                session.run(mapOf(inputName to tensor)).use { results ->
                    if (results.size() == 0) error("Rec çıktısı boş")
                    // Çalışma anı tensör şekli önceliklidir: metadata şekli
                    // dinamik boyutlarda cihazda boş/sembolik dönebiliyor
                    // (LDPlayer kanıtı: []). Metadata yalnız fallback'tir.
                    val runtimeShape = (results[0] as? OnnxTensor)
                        ?.info?.shape?.map { it.toInt() } ?: emptyList()
                    val metadataShape = (session.outputInfo.values.firstOrNull()
                        as? ai.onnxruntime.TensorInfo)
                        ?.shape?.map { it.toInt() } ?: emptyList()
                    PaddleRecVerification.chooseShape(runtimeShape, metadataShape)
                }
            }
        }
        try {
            val evaluation = result.fold(
                onSuccess = { shape -> PaddleRecVerification.evaluate(shape, dict.size) },
                onFailure = { throwable ->
                    Result.failure(
                        IllegalStateException(
                            throwable.message ?: "Rec deneme çıkarımı başarısız",
                        ),
                    )
                },
            )
            evaluation.fold(
                onSuccess = { classCount ->
                    modelStore.registerRecVerification(classCount)
                    Log.i(TAG, "Rec doğrulandı: sınıf sayısı=$classCount (sözlük=${dict.size}+2)")
                    RecVerificationResult.Verified(classCount)
                },
                onFailure = { throwable ->
                    modelStore.registerRecVerification(0)
                    Log.w(TAG, "Rec doğrulanamadı: ${throwable.message}")
                    RecVerificationResult.Failed(throwable.message ?: "Rec doğrulanamadı")
                },
            )
        } finally {
            sessionHolder.close(VERIFY_SLOT)
        }
    }

    /** Kurulu sözlük girişleri; boşluk-glyph'ler korunur (trim yok). */
    private fun loadDictionary(): List<String>? {
        val file = modelStore.fileFor(DetectionModelRegistry.PADDLE_DICT)
        if (!file.isFile) return null
        val entries = runCatching {
            file.readLines(Charsets.UTF_8).dropLastWhile { it.isEmpty() }
        }.getOrNull() ?: return null
        val expected = DetectionModelRegistry.PADDLE_DICT.expectedDictionaryEntries
        if (entries.size != expected) return null
        return entries
    }

    companion object {
        private const val TAG = "PaddleRecVerifier"
        const val REC_TRIAL_WIDTH = 32
        const val VERIFY_SLOT = "rec-verify"
    }
}

/** Saf doğrulama kararı (birim test edilebilir). */
object PaddleRecVerification {

    fun expectedClassCount(dictionaryEntries: Int): Int = dictionaryEntries + 2

    /**
     * Çalışma anı şekli öncelikli: son boyutu pozitif olan ilk aday seçilir.
     * Metadata şekli dinamik boyutlarda boş veya -1'li dönebilir; çalışma
     * anı tensör şekli ([1,T,18710]) her zaman somuttur.
     */
    fun chooseShape(runtimeShape: List<Int>, metadataShape: List<Int>): List<Int> =
        listOf(runtimeShape, metadataShape).firstOrNull { candidate ->
            candidate.size >= 3 && (candidate.lastOrNull() ?: 0) > 0
        } ?: runtimeShape.ifEmpty { metadataShape }

    /**
     * Çıktı şekli `[batch, timeSteps, classCount]`: sınıf boyutu
     * sözlük girişi + 2 (blank + boşluk) olmalı (PP-OCRv6: 18.710).
     */
    fun evaluate(outputShape: List<Int>, dictionaryEntries: Int): Result<Int> {
        val classCount = outputShape.getOrNull(2)?.takeIf { it > 0 }
            ?: return Result.failure(
                IllegalStateException("Rec çıktı şekli okunamadı: $outputShape"),
            )
        val expected = expectedClassCount(dictionaryEntries)
        return if (classCount == expected) {
            Result.success(classCount)
        } else {
            Result.failure(
                IllegalStateException(
                    "Rec çıktı sınıf sayısı sözlükle uyumsuz: $classCount ≠ $expected " +
                        "(sözlük $dictionaryEntries giriş; model ve sözlük aynı " +
                        "kaynaktan indirilmeli)",
                ),
            )
        }
    }
}
