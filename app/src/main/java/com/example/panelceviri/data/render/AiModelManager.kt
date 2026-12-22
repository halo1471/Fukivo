package com.example.panelceviri.data.render

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** LaMa modelinin indirme durumu. */
sealed interface AiModelState {
    data object NotDownloaded : AiModelState
    data class Downloading(val progress: Float) : AiModelState
    data object Ready : AiModelState
    data class Error(val message: String) : AiModelState
}

/** Model paketindeki tek dosya: göreli yol, indirme URL'si, SHA-256 ve boyut. */
data class ModelFileSpec(
    val relativePath: String,
    val url: String,
    val sha256: String,
    val bytes: Long,
)

/**
 * AI temizleme modellerini uygulama özel depolamasında yönetir.
 *
 * Birincil kök her Android sürümünde yazılabilir `filesDir/ai_models/`'tır
 * (Baberu ve LaMa aynı kökü kullanır). Eski sürümlerden kalan
 * `getExternalFilesDir("ai_models")` altındaki geçerli dosyalar yalnız okuma
 * yedeği olarak kabul edilir; indirme ve silme her zaman birincil kökte
 * çalışır. İndirme OkHttp ile akışlıdır, `.tmp` üzerinden yazılır, SHA-256
 * doğrulanır ve atomik taşınır. Cihazda model yoksa [isReady] false döner;
 * çağıranlar sessizce mevcut yedeğe düşer.
 *
 * Baberu OCR çok dosyalı bir pakettir (`ai_models/baberu/...`); her dosya
 * ayrı SHA-256 ile doğrulanır. LaMa durumu ([state]) ile Baberu durumu
 * ([baberuState]) ayrı akışlardır.
 */
@Singleton
class AiModelManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val client: OkHttpClient,
) {

    private var lamaSpecOverride: ModelFileSpec? = null
    private var baberuFilesOverride: List<ModelFileSpec>? = null

    /** Testler için küçük yerel sunucu modeli; üretimde birincil constructor kullanılır. */
    internal constructor(
        context: Context,
        client: OkHttpClient,
        lamaSpec: ModelFileSpec,
        baberuFiles: List<ModelFileSpec>,
    ) : this(context, client) {
        lamaSpecOverride = lamaSpec
        baberuFilesOverride = baberuFiles
    }

    private val lamaSpec: ModelFileSpec
        get() = lamaSpecOverride ?: ModelFileSpec(MODEL_NAME, MODEL_URL, MODEL_SHA256, MODEL_BYTES)

    private val baberuFiles: List<ModelFileSpec>
        get() = baberuFilesOverride ?: BABERU_FILES

    private val _state = MutableStateFlow<AiModelState>(
        if (isReady()) AiModelState.Ready else AiModelState.NotDownloaded,
    )
    val state: StateFlow<AiModelState> = _state.asStateFlow()

    private val _baberuState = MutableStateFlow<AiModelState>(
        if (isBaberuReady()) AiModelState.Ready else AiModelState.NotDownloaded,
    )
    val baberuState: StateFlow<AiModelState> = _baberuState.asStateFlow()

    /** Birincil yazılabilir kök: `filesDir/ai_models`. */
    private fun primaryRoot(): File = File(context.filesDir, AI_MODELS_DIR)

    /** Eski dış depolama kökü; yalnız okuma yedeği olarak kullanılır. */
    private fun legacyRoot(): File? = context.getExternalFilesDir(AI_MODELS_DIR)

    private fun primaryModelFile(): File = File(primaryRoot(), lamaSpec.relativePath)

    private fun legacyModelFile(): File? = legacyRoot()?.let { File(it, lamaSpec.relativePath) }

    private fun isValidModel(file: File?): Boolean =
        file != null && file.isFile && file.length() == lamaSpec.bytes

    /**
     * Model dosyası: önce birincil `filesDir/ai_models`, geçerli değilse eski
     * dış depolamadaki okunabilir yedek; ikisi de yoksa yazılabilir birincil yol.
     */
    fun modelFile(): File {
        val primary = primaryModelFile()
        if (isValidModel(primary)) return primary
        val legacy = legacyModelFile()
        if (isValidModel(legacy)) return legacy!!
        return primary
    }

    fun isReady(): Boolean = runCatching { isValidModel(modelFile()) }.getOrDefault(false)

    /** Modeli birincil köke indirir, SHA-256 doğrular ve atomik olarak yerleştirir. */
    suspend fun download(): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val target = primaryModelFile()
            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, "${target.name}.tmp")
            _state.value = AiModelState.Downloading(0f)
            val request = Request.Builder().url(lamaSpec.url).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) error("HTTP ${response.code}")
                val body = response.body ?: error("boş gövde")
                val total = body.contentLength()
                body.byteStream().use { input ->
                    tmp.outputStream().buffered().use { output ->
                        val buffer = ByteArray(256 * 1024)
                        var written = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            written += read
                            _state.value = AiModelState.Downloading(
                                if (total > 0) written.toFloat() / total.toFloat() else 0f,
                            )
                        }
                    }
                }
            }
            val actual = sha256(tmp)
            if (actual != lamaSpec.sha256) {
                tmp.delete()
                error("SHA-256 uyuşmuyor: $actual")
            }
            if (!moveAtomically(tmp, target)) {
                tmp.delete()
                error("atomik taşıma başarısız")
            }
            _state.value = AiModelState.Ready
            target
        }.onFailure { throwable ->
            Log.w(TAG, "LaMa modeli indirilemedi", throwable)
            _state.value = AiModelState.Error(throwable.message ?: "indirme hatası")
        }
    }

    suspend fun delete(): Boolean = withContext(Dispatchers.IO) {
        var removed = false
        for (file in listOfNotNull(primaryModelFile(), legacyModelFile())) {
            // Eski dış klasör silinemezse (EACCES) yut: birincil kök yeterli.
            if (runCatching { file.delete() }.getOrDefault(false)) removed = true
        }
        _state.value = if (isReady()) AiModelState.Ready else AiModelState.NotDownloaded
        removed
    }

    // ------------------------------------------------------------- Baberu OCR

    private fun primaryBaberuDir(): File = File(primaryRoot(), BABERU_DIR)

    private fun legacyBaberuDir(): File? = legacyRoot()?.let { File(it, BABERU_DIR) }

    private fun isBaberuReadyIn(dir: File?): Boolean = dir != null && baberuFiles.all { spec ->
        val file = File(dir, spec.relativePath)
        file.isFile && file.length() == spec.bytes
    }

    /** Baberu paket klasörü: birincil kök, geçerli değilse eski dış yedek. */
    fun baberuDir(): File {
        val primary = primaryBaberuDir()
        if (isBaberuReadyIn(primary)) return primary
        val legacy = legacyBaberuDir()
        if (isBaberuReadyIn(legacy)) return legacy!!
        return primary
    }

    fun baberuFile(spec: ModelFileSpec): File = File(baberuDir(), spec.relativePath)

    /** Her dosya var ve boyutu beklenen değerde mi (ucuz kontrol; SHA indirmede). */
    fun isBaberuReady(): Boolean = runCatching { isBaberuReadyIn(baberuDir()) }.getOrDefault(false)

    /** Baberu paketini birincil köke indirir; her dosyayı SHA-256 doğrulayıp atomik yerleştirir. */
    suspend fun downloadBaberu(): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = primaryBaberuDir()
            dir.mkdirs()
            _baberuState.value = AiModelState.Downloading(0f)
            val totalBytes = baberuFiles.sumOf { it.bytes }.toFloat()
            var doneBytes = 0L
            for (spec in baberuFiles) {
                val target = File(dir, spec.relativePath)
                target.parentFile?.mkdirs()
                if (target.isFile && target.length() == spec.bytes &&
                    sha256(target) == spec.sha256
                ) {
                    doneBytes += spec.bytes
                    continue
                }
                val tmp = File(target.parentFile, "${target.name}.tmp")
                val request = Request.Builder().url(spec.url).build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) error("HTTP ${response.code}: ${spec.relativePath}")
                    val body = response.body ?: error("boş gövde: ${spec.relativePath}")
                    body.byteStream().use { input ->
                        tmp.outputStream().buffered().use { output ->
                            val buffer = ByteArray(256 * 1024)
                            var written = 0L
                            while (true) {
                                val read = input.read(buffer)
                                if (read <= 0) break
                                output.write(buffer, 0, read)
                                written += read
                                _baberuState.value = AiModelState.Downloading(
                                    ((doneBytes + written) / totalBytes).coerceIn(0f, 1f),
                                )
                            }
                        }
                    }
                }
                val actual = sha256(tmp)
                if (actual != spec.sha256) {
                    tmp.delete()
                    error("SHA-256 uyuşmuyor: ${spec.relativePath} ($actual)")
                }
                if (!moveAtomically(tmp, target)) {
                    tmp.delete()
                    error("atomik taşıma başarısız: ${spec.relativePath}")
                }
                doneBytes += spec.bytes
            }
            _baberuState.value = AiModelState.Ready
            dir
        }.onFailure { throwable ->
            Log.w(TAG, "Baberu OCR modeli indirilemedi", throwable)
            _baberuState.value = AiModelState.Error(throwable.message ?: "indirme hatası")
        }
    }

    suspend fun deleteBaberu(): Boolean = withContext(Dispatchers.IO) {
        var removed = false
        for (dir in listOfNotNull(primaryBaberuDir(), legacyBaberuDir())) {
            // Eski dış klasör silinemezse (EACCES) yut: birincil kök yeterli.
            if (runCatching { dir.deleteRecursively() }.getOrDefault(false)) removed = true
        }
        _baberuState.value = if (isBaberuReady()) AiModelState.Ready else AiModelState.NotDownloaded
        removed
    }

    /** Dosyanın SHA-256 özeti (küçük parçalar hâlinde okunur). */
    internal fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Aynı dosya sisteminde rename atomiktir; hedef varsa önce silinir. */
    internal fun moveAtomically(source: File, target: File): Boolean {
        if (!source.isFile) return false
        if (target.exists() && !target.delete()) return false
        return source.renameTo(target)
    }

    companion object {
        private const val TAG = "AiModelManager"
        const val AI_MODELS_DIR = "ai_models"
        const val MODEL_NAME = "lama.onnx"
        const val MODEL_URL =
            "https://huggingface.co/ogkalu/lama-manga-onnx-dynamic/resolve/main/lama-manga-dynamic.onnx"
        const val MODEL_SHA256 = "de31ffa5ba26916b8ea35319f6c12151ff9654d4261bccf0583a69bb095315f9"
        const val MODEL_BYTES = 206_291_843L
        const val MODEL_LICENSE = "Apache-2.0"

        // Baberu OCR (Apache-2.0): genshiai-daichi/baberu-ocr, int4 vision + int8 decoder.
        const val BABERU_DIR = "baberu"
        const val BABERU_LICENSE = "Apache-2.0"
        private const val BABERU_BASE_URL =
            "https://huggingface.co/genshiai-daichi/baberu-ocr/resolve/v1.2"
        val BABERU_FILES: List<ModelFileSpec> = listOf(
            ModelFileSpec(
                relativePath = "onnx/vision_int4.onnx",
                url = "$BABERU_BASE_URL/onnx/vision_int4.onnx",
                sha256 = "1967ecef502e4c1e1e7c512ea0a2e06396b39ded87a8a9cc77bd7db2e981a361",
                bytes = 52_293_486L,
            ),
            ModelFileSpec(
                relativePath = "onnx/decoder_prefill_int8.onnx",
                url = "$BABERU_BASE_URL/onnx/decoder_prefill_int8.onnx",
                sha256 = "187a59cb61d3870f1f97c9eb027eb34ff19d023fba801cda113a13870be0b724",
                bytes = 35_133_596L,
            ),
            ModelFileSpec(
                relativePath = "onnx/decoder_step_int8.onnx",
                url = "$BABERU_BASE_URL/onnx/decoder_step_int8.onnx",
                sha256 = "46640b0b3db77f0f0eef660bbe5dc9126a5e0fb49eb2786b2edba7b0371d9769",
                bytes = 34_715_466L,
            ),
            ModelFileSpec(
                relativePath = "tokenizer/vocab.json",
                url = "$BABERU_BASE_URL/tokenizer/vocab.json",
                sha256 = "681de4eb83154a397af49e2ddae4705041b12a22e16fe00860b829e889e5f47c",
                bytes = 130_761L,
            ),
        )
        val BABERU_TOTAL_BYTES: Long = BABERU_FILES.sumOf { it.bytes }
    }
}
