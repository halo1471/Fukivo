package com.example.panelceviri.data.model

import android.content.Context
import android.net.Uri
import com.example.panelceviri.data.download.WifiAvailability
import com.example.panelceviri.data.settings.DownloadSettingsStore
import com.example.panelceviri.domain.analysis.DetectionFingerprintProvider
import com.example.panelceviri.domain.analysis.DetectionPipelineMode
import com.example.panelceviri.domain.detection.DetectionModel
import com.example.panelceviri.domain.detection.DetectionModelKind
import com.example.panelceviri.domain.detection.DetectionModelRegistry
import com.example.panelceviri.domain.detection.ModelInstallPlan
import com.example.panelceviri.domain.detection.ModelSessionReleaser
import com.example.panelceviri.ml.ocr.paddle.PaddleDictionaryParser
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** Tek bir modelin indirilememe nedeni. */
data class ModelFailure(
    val kind: DetectionModelKind,
    val fileName: String,
    val message: String,
)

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

    /** İstenen tüm dosyalar doğrulandı; "hazır" mesajı buna bağlıdır. */
    data class Done(val installed: List<DetectionModelKind>) : ModelDownloadState

    /** Kısmi indirme: bazı dosyalar kuruldu, bazıları hata verdi. */
    data class Partial(
        val installed: List<DetectionModelKind>,
        val failed: List<ModelFailure>,
    ) : ModelDownloadState

    data class Warning(val message: String) : ModelDownloadState

    data class Error(val message: String) : ModelDownloadState
}

/** [ModelDownloadRepository.downloadMissing] sonucu. */
sealed interface DownloadOutcome {
    data class Completed(
        val installed: List<DetectionModelKind>,
        val failed: List<ModelFailure>,
    ) : DownloadOutcome

    data object NoModelsNeeded : DownloadOutcome

    data object WifiRequired : DownloadOutcome

    data object Cancelled : DownloadOutcome
}

/**
 * Yerel algılama modellerinin indiricisi (Aşama 13.1).
 *
 * Kurallar:
 * - URL'ler commit hash'ine sabittir; dal adı kullanılmaz.
 * - `Content-Length` beklenen boyutla uyuşmazsa ve akış sonunda bayt sayısı
 *   ya da SHA-256 tutmazsa dosya `models/` dizinine taşınmaz.
 * - İndirme `.part` dosyasına yapılır; yalnız doğrulama sonrası atomik rename
 *   ile hedefe taşınır. Hata/iptalde `.part` silinir.
 * - "Eksik tüm modelleri indir" **tüm** kayıt defterini dolaşır; böylece
 *   Paddle modelleri seçilemeden kilitli kalma kısır döngüsü kırılır.
 * - Her model bağımsız indirilir; biri hata verse bile kalanlar denenir ve
 *   sonuç [ModelDownloadState.Partial] olarak dürüstçe raporlanır.
 * - Wi-Fi kuralı Ayarlar'daki "Yalnızca Wi-Fi" anahtarına uyar; kural açıkken
 *   Wi-Fi yoksa indirme başlatılmaz ve [ModelDownloadState.Warning] yayınlanır.
 * - `inference.yml` indirilirse içinden yalnızca `character_dict` listesi
 *   çıkarılıp `ppocr_v6_dict.txt` olarak yazılır (18.708 giriş doğrulanır).
 */
@Singleton
class ModelDownloadRepository @Inject constructor(
    private val client: OkHttpClient,
    private val wifiAvailability: WifiAvailability,
    private val modelStore: ModelStore,
    private val fingerprintProvider: DetectionFingerprintProvider,
    private val downloadSettings: DownloadSettingsStore,
    private val sessionReleaser: ModelSessionReleaser,
    @ApplicationContext private val context: Context,
) {

    private val _state = MutableStateFlow<ModelDownloadState>(ModelDownloadState.Idle)
    val state: StateFlow<ModelDownloadState> = _state.asStateFlow()

    @Volatile
    private var cancelRequested = false

    val totalDownloadBytes: Long get() = DetectionModelRegistry.totalDownloadBytes

    fun installedKinds(): Set<DetectionModelKind> = modelStore.installedKinds()

    /** Kayıt defteri sırasına göre eksik modeller (taşıma sonrası taze okuma). */
    suspend fun missingKindsAfterMigration(): List<DetectionModelKind> {
        modelStore.ensureMigrated()
        return ModelInstallPlan.missingKinds(installedKinds())
    }

    fun missingKinds(): List<DetectionModelKind> = ModelInstallPlan.missingKinds(installedKinds())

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
     * Verilen (veya verilmezse tüm eksik) modelleri indirir. Kurulu ve
     * doğrulanmış dosyalar atlanır. Biri hata verse bile kalanlar denenir.
     */
    suspend fun downloadMissing(
        kinds: List<DetectionModelKind> = missingKinds(),
    ): DownloadOutcome = withContext(Dispatchers.IO) {
        modelStore.ensureMigrated()
        val requested = kinds.distinct()
            .map(DetectionModelRegistry::forKind)
            .filterNot { isModelInstalled(it) }
        if (requested.isEmpty()) {
            _state.value = ModelDownloadState.Idle
            return@withContext DownloadOutcome.NoModelsNeeded
        }
        if (downloadSettings.wifiOnly.first() && !wifiAvailability.isOnWifi.value) {
            val message = "Modeller yalnız Wi-Fi üzerinden indirilebilir. " +
                "Wi-Fi'a bağlanıp yeniden deneyin."
            _state.value = ModelDownloadState.Warning(message)
            return@withContext DownloadOutcome.WifiRequired
        }
        cancelRequested = false
        val total = requested.sumOf { it.sizeBytes }
        var doneBytes = 0L
        val installed = mutableListOf<DetectionModelKind>()
        val failed = mutableListOf<ModelFailure>()
        for (model in requested) {
            if (isModelInstalled(model)) {
                doneBytes += model.sizeBytes
                installed += model.kind
                continue
            }
            if (cancelRequested) {
                _state.value = ModelDownloadState.Idle
                return@withContext DownloadOutcome.Cancelled
            }
            _state.value = ModelDownloadState.Running(
                kind = model.kind,
                fileName = model.fileName,
                bytesDownloaded = 0L,
                totalBytesForAll = total,
                bytesDownloadedForAll = doneBytes,
            )
            val outcome = try {
                downloadSingle(model) { downloaded ->
                    _state.value = ModelDownloadState.Running(
                        kind = model.kind,
                        fileName = model.fileName,
                        bytesDownloaded = downloaded,
                        totalBytesForAll = total,
                        bytesDownloadedForAll = doneBytes + downloaded,
                    )
                }
            } catch (cancelled: CancellationException) {
                _state.value = ModelDownloadState.Idle
                throw cancelled
            }
            outcome.fold(
                onSuccess = {
                    doneBytes += model.sizeBytes
                    installed += model.kind
                },
                onFailure = { throwable ->
                    failed += ModelFailure(
                        kind = model.kind,
                        fileName = model.fileName,
                        message = throwable.message ?: "Model indirilemedi",
                    )
                },
            )
        }
        fingerprintProvider.invalidate()
        _state.value = if (failed.isEmpty()) {
            ModelDownloadState.Done(installed)
        } else {
            ModelDownloadState.Partial(installed, failed)
        }
        DownloadOutcome.Completed(installed, failed)
    }

    /**
     * Modeli siler: yalnız `filesDir/models` altındaki dosya ve manifest
     * kaydı kaldırılır; Room/Kütüphane verisine dokunulmaz. Açık ONNX oturumu
     * hemen kapatılır ([ModelSessionReleaser]).
     */
    suspend fun delete(kind: DetectionModelKind): Boolean = withContext(Dispatchers.IO) {
        modelStore.ensureMigrated()
        val model = DetectionModelRegistry.forKind(kind)
        runCatching { sessionReleaser.release(kind) }
        val file = modelStore.fileFor(model)
        val removed = !file.exists() || file.delete()
        modelStore.partFileFor(model).delete()
        modelStore.unregister(model.fileName)
        fingerprintProvider.invalidate()
        _state.value = ModelDownloadState.Idle
        removed
    }

    /**
     * SAF ile seçilen `.onnx`, `inference.yml` veya `.txt` dosyasını kurar.
     * `.onnx` resmî dosyayla bayt eşitliği (boyut + SHA-256) ister; sözlük
     * dosyası 18.708 giriş kuralına uymalıdır.
     */
    suspend fun importFromUri(kind: DetectionModelKind, uri: Uri): Result<Unit> =
        withContext(Dispatchers.IO) {
            modelStore.ensureMigrated()
            val model = DetectionModelRegistry.forKind(kind)
            try {
                val bytes = context.contentResolver.openInputStream(uri)?.use { stream ->
                    stream.readBytes()
                } ?: error("Dosya açılamadı: ${model.fileName}")
                require(bytes.isNotEmpty()) { "Dosya boş: ${model.fileName}" }
                if (model.extractYamlDictionary) {
                    installDictionary(model, bytes)
                } else {
                    installOnnx(model, bytes)
                }
                runCatching { sessionReleaser.release(kind) }
                fingerprintProvider.invalidate()
                _state.value = ModelDownloadState.Idle
                Result.success(Unit)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (throwable: Throwable) {
                Result.failure(throwable)
            }
        }

    /** Tek model indirir; hata/iptalde `.part` silinir, hedef dosya yazılmaz. */
    private suspend fun downloadSingle(
        model: DetectionModel,
        onProgress: (Long) -> Unit,
    ): Result<Unit> {
        val part = modelStore.partFileFor(model)
        modelStore.ensureModelDir(model)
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
        } catch (cancelled: CancellationException) {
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
        modelStore.ensureModelDir(model)
        val target = modelStore.fileFor(model)
        if (model.extractYamlDictionary) {
            val entries = PaddleDictionaryParser.parse(part.readText(Charsets.UTF_8))
            require(entries.size == model.expectedDictionaryEntries) {
                "Sözlük giriş sayısı beklenenden farklı: ${entries.size}/${model.expectedDictionaryEntries}"
            }
            val temporary = File(target.absolutePath + ".tmp")
            temporary.writeText(ModelDictionaryImport.serialize(entries), Charsets.UTF_8)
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

    /** SAF'tan gelen `.onnx`: resmî boyut ve SHA-256 eşleşmesi zorunlu. */
    private suspend fun installOnnx(model: DetectionModel, bytes: ByteArray) {
        require(bytes.size.toLong() == model.sizeBytes) {
            "Dosya boyutu beklenenden farklı: ${bytes.size}/${model.sizeBytes} (${model.fileName})"
        }
        val sha = sha256Hex(bytes)
        require(sha.equals(model.sha256, ignoreCase = true)) {
            "Dosya resmî modelle eşleşmiyor (SHA-256): ${model.fileName}"
        }
        modelStore.ensureModelDir(model)
        val part = modelStore.partFileFor(model)
        part.writeBytes(bytes)
        finalizeVerified(model, part, bytes.size.toLong())
        modelStore.registerInstalled(model, sha, bytes.size.toLong(), 0)
    }

    /** SAF'tan gelen sözlük (`inference.yml` veya `.txt`): 18.708 giriş kuralı. */
    private suspend fun installDictionary(model: DetectionModel, bytes: ByteArray) {
        val entries = ModelDictionaryImport.parse(
            text = bytes.toString(Charsets.UTF_8),
            expectedEntries = model.expectedDictionaryEntries,
        )
        val content = ModelDictionaryImport.serialize(entries).toByteArray(Charsets.UTF_8)
        modelStore.ensureModelDir(model)
        val part = modelStore.partFileFor(model)
        part.writeBytes(content)
        val target = modelStore.fileFor(model)
        val temporary = File(target.absolutePath + ".tmp")
        temporary.writeBytes(content)
        if (target.exists()) target.delete()
        check(temporary.renameTo(target)) { "Sözlük dosyası yazılamadı: ${model.fileName}" }
        part.delete()
        check(target.length() > 0L) { "Boş sözlük dosyası: ${model.fileName}" }
        modelStore.registerInstalled(
            model = model,
            sha256 = sha256Hex(content),
            sizeBytes = target.length(),
            dictionaryEntries = entries.size,
        )
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun isModelInstalled(model: DetectionModel): Boolean = modelStore.isInstalled(model)
}
