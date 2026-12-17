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
 * Yol: `getExternalFilesDir("ai_models")/lama.onnx` (erişilemezse
 * `filesDir/ai_models/lama.onnx`). İndirme OkHttp ile akışlıdır, `.tmp`
 * üzerinden yazılır, SHA-256 doğrulanır ve atomik taşınır. Cihazda model
 * yoksa [isReady] false döner; çağıranlar sessizce mevcut yedeğe düşer.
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

    private val _state = MutableStateFlow<AiModelState>(
        if (isReady()) AiModelState.Ready else AiModelState.NotDownloaded,
    )
    val state: StateFlow<AiModelState> = _state.asStateFlow()

    private val _baberuState = MutableStateFlow<AiModelState>(
        if (isBaberuReady()) AiModelState.Ready else AiModelState.NotDownloaded,
    )
    val baberuState: StateFlow<AiModelState> = _baberuState.asStateFlow()

    /** Model dosyası: önce dış depolama, orada yoksa iç depolama. */
    fun modelFile(): File {
        val external = context.getExternalFilesDir(AI_MODELS_DIR)?.let { File(it, MODEL_NAME) }
        val internal = File(context.filesDir, "$AI_MODELS_DIR/$MODEL_NAME")
        return when {
            external != null && external.isFile -> external
            internal.isFile -> internal
            external != null -> external
            else -> internal
        }
    }

    fun isReady(): Boolean = runCatching {
        val file = modelFile()
        file.isFile && file.length() == MODEL_BYTES
    }.getOrDefault(false)

    /** Modeli indirir, SHA-256 doğrular ve atomik olarak yerleştirir. */
    suspend fun download(): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val target = modelFile()
            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, "${target.name}.tmp")
            _state.value = AiModelState.Downloading(0f)
            val request = Request.Builder().url(MODEL_URL).build()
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
            if (actual != MODEL_SHA256) {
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
        val removed = runCatching {
            listOf(
                modelFile(),
                File(context.filesDir, "$AI_MODELS_DIR/$MODEL_NAME"),
                context.getExternalFilesDir(AI_MODELS_DIR)?.let { File(it, MODEL_NAME) },
            ).filterNotNull().distinct().map { it.delete() }.any { it }
        }.getOrDefault(false)
        _state.value = if (isReady()) AiModelState.Ready else AiModelState.NotDownloaded
        removed
    }

    // ------------------------------------------------------------- Baberu OCR

    /** Baberu paket klasörü: önce dış depolama, orada paket varsa iç depolama. */
    fun baberuDir(): File {
        val external = context.getExternalFilesDir(AI_MODELS_DIR)?.let { File(it, BABERU_DIR) }
        val internal = File(context.filesDir, "$AI_MODELS_DIR/$BABERU_DIR")
        return when {
            external != null && external.isDirectory -> external
            internal.isDirectory -> internal
            external != null -> external
            else -> internal
        }
    }

    fun baberuFile(spec: ModelFileSpec): File = File(baberuDir(), spec.relativePath)

    /** Her dosya var ve boyutu beklenen değerde mi (ucuz kontrol; SHA indirmede). */
    fun isBaberuReady(): Boolean = runCatching {
        BABERU_FILES.all { spec ->
            val file = baberuFile(spec)
            file.isFile && file.length() == spec.bytes
        }
    }.getOrDefault(false)

    /** Baberu paketini indirir; her dosyayı SHA-256 doğrulayıp atomik yerleştirir. */
    suspend fun downloadBaberu(): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = baberuDir()
            dir.mkdirs()
            _baberuState.value = AiModelState.Downloading(0f)
            val totalBytes = BABERU_FILES.sumOf { it.bytes }.toFloat()
            var doneBytes = 0L
            for (spec in BABERU_FILES) {
                val target = baberuFile(spec)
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
        val removed = runCatching { baberuDir().deleteRecursively() }.getOrDefault(false)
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
            "https://huggingface.co/genshiai-daichi/baberu-ocr/resolve/main"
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
