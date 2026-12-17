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

/**
 * AI temizleme modellerini uygulama özel depolamasında yönetir.
 *
 * Yol: `getExternalFilesDir("ai_models")/lama.onnx` (erişilemezse
 * `filesDir/ai_models/lama.onnx`). İndirme OkHttp ile akışlıdır, `.tmp`
 * üzerinden yazılır, SHA-256 doğrulanır ve atomik taşınır. Cihazda model
 * yoksa [isReady] false döner; çağıranlar sessizce mevcut yedeğe düşer.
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
    }
}
