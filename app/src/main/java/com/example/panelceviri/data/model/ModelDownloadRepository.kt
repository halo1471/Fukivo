package com.example.panelceviri.data.model

import com.example.panelceviri.data.download.WifiAvailability
import com.example.panelceviri.domain.analysis.DetectionFingerprintProvider
import com.example.panelceviri.domain.analysis.DetectionPipelineMode
import com.example.panelceviri.domain.detection.DetectionModel
import com.example.panelceviri.domain.detection.DetectionModelKind
import com.example.panelceviri.domain.detection.DetectionModelRegistry
import com.example.panelceviri.ml.ocr.paddle.PaddleDictionaryParser
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** Model indirme durumu (Ayarlar ekranı ve ilerleme çubuğu için). */
sealed interface ModelDownloadState {
    data object Idle : ModelDownloadState

    data class Running(
        val kind: DetectionModelKind,
        val fileName: String,
        val bytesDownloaded: Long,
        val totalBytesForAll: Long,
        val bytesDownloadedForAll: Long,
    ) : ModelDownloadState {
        val percent: Int
            get() = if (totalBytesForAll <= 0L) {
                0
            } else {
                ((bytesDownloadedForAll * 100L) / totalBytesForAll).toInt().coerceIn(0, 100)
            }
    }

    data class Done(val installed: List<DetectionModelKind>) : ModelDownloadState

    data class Warning(val message: String) : ModelDownloadState

    data class Error(val message: String) : ModelDownloadState
}

/**
 * Yerel algılama modellerinin indiricisi (Aşama 13).
 *
 * Kurallar:
 * - URL'ler commit hash'ine sabittir; dal adı kullanılmaz.
 * - `Content-Length` beklenen boyutla uyuşmazsa ve akış sonunda bayt sayısı
 *   ya da SHA-256 tutmazsa dosya `models/` dizinine taşınmaz.
 * - İndirme `.part` dosyasına yapılır; yalnız doğrulama sonrası atomik rename
 *   ile hedefe taşınır. Hata/iptalde `.part` silinir.
 * - Wi-Fi yoksa indirme **başlatılmaz**; [ModelDownloadState.Warning] yayınlanır.
 * - `inference.yml` indirilirse içinden yalnızca `character_dict` listesi
 *   çıkarılıp `ppocr_v6_dict.txt` olarak yazılır (18.708 giriş doğrulanır).
 */
@Singleton
class ModelDownloadRepository @Inject constructor(
    private val client: OkHttpClient,
    private val wifiAvailability: WifiAvailability,
    private val modelStore: ModelStore,
    private val fingerprintProvider: DetectionFingerprintProvider,
) {

    private val _state = MutableStateFlow<ModelDownloadState>(ModelDownloadState.Idle)
    val state: StateFlow<ModelDownloadState> = _state.asStateFlow()

    @Volatile
    private var cancelRequested = false

    val totalDownloadBytes: Long get() = DetectionModelRegistry.totalDownloadBytes

    fun installedKinds(): Set<DetectionModelKind> = modelStore.installedKinds()

    fun isModeInstalled(mode: DetectionPipelineMode): Boolean = modelStore.isModeInstalled(mode)

    /** Bekleyen indirmeyi iptal eder; bir sonraki parça yazımında `.part` silinir. */
    fun cancel() {
        cancelRequested = true
    }

    fun resetState() {
        if (_state.value !is ModelDownloadState.Running) {
            _state.value = ModelDownloadState.Idle
        }
    }

    /**
     * Mod için gereken tüm modelleri indirir. Zaten kurulu ve doğrulanmış
     * modeller atlanır. Dönüş: tümü hazırsa true.
     */
    suspend fun downloadFor(mode: DetectionPipelineMode): Boolean = withContext(Dispatchers.IO) {
        val required = DetectionModelRegistry.requiredFor(mode)
        if (required.isEmpty()) {
            _state.value = ModelDownloadState.Done(emptyList())
            return@withContext true
        }
        if (!wifiAvailability.isOnWifi.value) {
            _state.value = ModelDownloadState.Warning(
                "Modeller yalnız Wi-Fi üzerinden indirilebilir. Wi-Fi'a bağlanıp yeniden deneyin.",
            )
            return@withContext false
        }
        cancelRequested = false
        val total = required.sumOf { it.sizeBytes }
        var doneBytes = 0L
        val installed = mutableListOf<DetectionModelKind>()
        for (model in required) {
            if (isModelInstalled(model)) {
                doneBytes += model.sizeBytes
                installed += model.kind
                continue
            }
            _state.value = ModelDownloadState.Running(
                kind = model.kind,
                fileName = model.fileName,
                bytesDownloaded = 0L,
                totalBytesForAll = total,
                bytesDownloadedForAll = doneBytes,
            )
            val outcome = downloadSingle(model) { downloaded ->
                _state.value = ModelDownloadState.Running(
                    kind = model.kind,
                    fileName = model.fileName,
                    bytesDownloaded = downloaded,
                    totalBytesForAll = total,
                    bytesDownloadedForAll = doneBytes + downloaded,
                )
            }
            if (outcome.isFailure) {
                val message = outcome.exceptionOrNull()?.message ?: "Model indirilemedi"
                _state.value = if (cancelRequested) {
                    ModelDownloadState.Idle
                } else {
                    ModelDownloadState.Error(message)
                }
                return@withContext false
            }
            doneBytes += model.sizeBytes
            installed += model.kind
        }
        fingerprintProvider.invalidate()
        _state.value = ModelDownloadState.Done(installed)
        true
    }

    /** Tek model indirir; hata/iptalde `.part` silinir, hedef dosya yazılmaz. */
    private suspend fun downloadSingle(
        model: DetectionModel,
        onProgress: (Long) -> Unit,
    ): Result<Unit> {
        val part = modelStore.partFileFor(model)
        val directory = modelStore.directory()
        directory.mkdirs()
        if (part.exists()) part.delete()
        return try {
            val request = Request.Builder().url(model.url).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    error("İndirme başarısız (HTTP ${response.code}): ${model.fileName}")
                }
                val body = response.body ?: error("Boş yanıt: ${model.fileName}")
                val announced = body.contentLength()
                if (announced > 0 && announced != model.sizeBytes) {
                    error(
                        "Boyut uyuşmazlığı: ${model.fileName} beklenen=${model.sizeBytes} sunucu=$announced",
                    )
                }
                val digest = MessageDigest.getInstance("SHA-256")
                var written = 0L
                body.byteStream().use { input ->
                    part.outputStream().use { output ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            if (cancelRequested) error("İndirme iptal edildi")
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            written += read
                            if (written > model.sizeBytes) {
                                error("Beklenenden büyük dosya: ${model.fileName}")
                            }
                            onProgress(written)
                        }
                    }
                }
                if (written != model.sizeBytes) {
                    error("Eksik indirme: ${model.fileName} $written/${model.sizeBytes}")
                }
                val sha = digest.digest().joinToString("") { "%02x".format(it) }
                if (!sha.equals(model.sha256, ignoreCase = true)) {
                    error("SHA-256 uyuşmazlığı: ${model.fileName}")
                }
                finalizeVerified(model, part, written)
                modelStore.registerInstalled(model, sha, written, model.expectedDictionaryEntries)
            }
            Result.success(Unit)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            part.delete()
            throw cancelled
        } catch (throwable: Throwable) {
            part.delete()
            Result.failure(throwable)
        }
    }

    /**
     * Doğrulanmış `.part` dosyasını hedefe taşır. Sözlük modelinde YAML'dan
     * `character_dict` çıkarılır ve giriş sayısı doğrulanır.
     */
    private fun finalizeVerified(model: DetectionModel, part: File, sizeBytes: Long) {
        val target = modelStore.fileFor(model)
        if (model.extractYamlDictionary) {
            val entries = PaddleDictionaryParser.parse(part.readText(Charsets.UTF_8))
            require(entries.size == model.expectedDictionaryEntries) {
                "Sözlük giriş sayısı beklenenden farklı: ${entries.size}/${model.expectedDictionaryEntries}"
            }
            val temporary = File(target.absolutePath + ".tmp")
            temporary.writeText(entries.joinToString("\n"), Charsets.UTF_8)
            if (target.exists()) target.delete()
            check(temporary.renameTo(target)) { "Sözlük dosyası yazılamadı: ${model.fileName}" }
            part.delete()
        } else {
            if (target.exists()) target.delete()
            check(part.renameTo(target)) { "Model dosyası taşınamadı: ${model.fileName}" }
        }
        check(target.length() > 0L) { "Boş model dosyası: ${model.fileName}" }
        check(model.extractYamlDictionary || target.length() == sizeBytes) {
            "Boyut doğrulaması başarısız: ${model.fileName}"
        }
    }

    /**
     * SAF ile seçilen `.onnx` / sözlük dosyasını kurar. Resmî dosyalarla
     * bayt eşitliği (SHA-256) aranır; eşleşmezse kurulmaz.
     */
    suspend fun importBytes(model: DetectionModel, bytes: ByteArray): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                val sha = MessageDigest.getInstance("SHA-256")
                    .digest(bytes)
                    .joinToString("") { "%02x".format(it) }
                if (!sha.equals(model.sha256, ignoreCase = true)) {
                    error("Dosya resmî modelle eşleşmiyor (SHA-256): ${model.fileName}")
                }
                if (!model.extractYamlDictionary && bytes.size.toLong() != model.sizeBytes) {
                    error("Dosya boyutu beklenenden farklı: ${model.fileName}")
                }
                val part = modelStore.partFileFor(model)
                modelStore.directory().mkdirs()
                part.writeBytes(bytes)
                finalizeVerified(model, part, bytes.size.toLong())
                modelStore.registerInstalled(model, sha, bytes.size.toLong(), model.expectedDictionaryEntries)
                fingerprintProvider.invalidate()
                Result.success(Unit)
            } catch (throwable: Throwable) {
                modelStore.partFileFor(model).delete()
                Result.failure(throwable)
            }
        }

    private fun isModelInstalled(model: DetectionModel): Boolean = modelStore.isInstalled(model)
}
