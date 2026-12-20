package com.example.panelceviri.data.analysis

import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/** `/health` sonucu: köprü hazır mı, Koharu kapalı mı, token yanlış mı, ağ yok mu? */
sealed interface KoharuHealthResult {
    data object Ready : KoharuHealthResult
    data object BridgeUpKoharuClosed : KoharuHealthResult
    data object Unauthorized : KoharuHealthResult
    data class Unreachable(val reason: String) : KoharuHealthResult
}

/** Köprüden dönen tek metin kutusu (sayfa koordinatında). */
@Serializable
data class KoharuBubbleDto(
    val left: Int = 0,
    val top: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0,
    val text: String = "",
    @SerialName("translated_text") val translatedText: String? = null,
    @SerialName("is_sfx") val isSfx: Boolean = false,
    @SerialName("text_color") val textColor: String? = null,
)

/** `inpaint,translate` gibi tespit içermeyen aşamalarda Koharu'ya geri konan mevcut blok. */
@Serializable
data class KoharuBlockDto(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val text: String,
    @SerialName("is_sfx") val isSfx: Boolean = false,
)

/** `POST /process_page` yanıtı. */
@Serializable
data class KoharuPageResponse(
    val width: Int = 0,
    val height: Int = 0,
    val mode: String? = null,
    @SerialName("duration_ms") val durationMs: Long = 0,
    val bubbles: List<KoharuBubbleDto> = emptyList(),
    @SerialName("inpainted_image_base64") val inpaintedImageBase64: String? = null,
    @SerialName("inpainted_mime") val inpaintedMime: String? = null,
    @SerialName("rendered_image_base64") val renderedImageBase64: String? = null,
    @SerialName("is_full_rendered") val isFullRendered: Boolean = false,
)

/**
 * Koharu PC Bridge HTTP istemcisi (OkHttp).
 *
 * Kısa connect timeout (2 sn) PC kapalıyken hızlı offline yedeğe düşürür;
 * 20 saniyelik devre kesici (circuit breaker) aynı bölümde her sayfada
 * yeniden 2 sn beklemeyi önler. Ayar değişince veya "Bağlantıyı Test Et"
 * çağrılınca [resetCooldown] ile sıfırlanır.
 */
@Singleton
class KoharuBridgeClient @Inject constructor(client: OkHttpClient) {

    private val http: OkHttpClient = client.newBuilder()
        .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .writeTimeout(WRITE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    private var cooldownUntilMs = 0L

    /** Kısa ömürlü sağlık önbelleği: otomatik tetikleme her sayfada 2 sn beklemez. */
    @Volatile
    private var healthCache: Triple<String, Long, Boolean>? = null

    /** Ayar değişince veya kullanıcı test isteyince bekleme süresini sıfırlar. */
    fun resetCooldown() {
        cooldownUntilMs = 0L
        healthCache = null
    }

    /**
     * Otomatik işleme kapısı: köprü kısa süre önce hazır bulunduysa true.
     * Devre kesici açıksa veya PC kapalıysa false döner (offline motor boşuna koşmaz).
     */
    suspend fun isKoharuReady(baseUrl: String, token: String): Boolean {
        val now = System.currentTimeMillis()
        healthCache?.let { (url, until, ready) ->
            if (url == baseUrl && now < until) return ready
        }
        if (inCooldown()) return false
        val ready = checkHealth(baseUrl, token) == KoharuHealthResult.Ready
        healthCache = Triple(baseUrl, now + HEALTH_CACHE_MS, ready)
        return ready
    }

    private fun inCooldown(): Boolean = System.currentTimeMillis() < cooldownUntilMs

    private fun startCooldown() {
        cooldownUntilMs = System.currentTimeMillis() + COOLDOWN_MS
    }

    /** `GET /health`: köprü ve Koharu durumu. */
    suspend fun checkHealth(baseUrl: String, token: String): KoharuHealthResult =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(baseUrl.trimEnd('/') + HEALTH_PATH)
                .apply { if (token.isNotBlank()) header(TOKEN_HEADER, token) }
                .get()
                .build()
            try {
                http.newCall(request).execute().use { response ->
                    when {
                        response.code == 401 -> KoharuHealthResult.Unauthorized
                        !response.isSuccessful ->
                            KoharuHealthResult.Unreachable("HTTP ${response.code}")
                        else -> {
                            val body = response.body?.string().orEmpty()
                            val ready = runCatching {
                                json.parseToJsonElement(body).jsonObject["koharu_ready"]
                                    ?.jsonPrimitive?.booleanOrNull
                            }.getOrNull() == true
                            if (ready) KoharuHealthResult.Ready
                            else KoharuHealthResult.BridgeUpKoharuClosed
                        }
                    }
                }
            } catch (error: IOException) {
                KoharuHealthResult.Unreachable(error.message ?: error::class.java.simpleName)
            }
        }

    /**
     * Sayfayı köprüye yollar. `null` = PC kapalı / ağ yok / 503 / geçersiz yanıt:
     * çağıran sessizce telefon içi offline hatta devam eder.
     */
    suspend fun processPage(
        baseUrl: String,
        token: String,
        pagePath: String,
        includeSfx: Boolean,
        fullTranslate: Boolean = false,
        stages: Set<String>? = null,
        blocks: List<KoharuBlockDto>? = null,
    ): KoharuPageResponse? = withContext(Dispatchers.IO) {
        if (inCooldown()) return@withContext null
        val file = File(pagePath)
        if (!file.isFile) return@withContext null
        val mime = when (file.extension.lowercase()) {
            "png" -> "image/png"
            "webp" -> "image/webp"
            "jpg", "jpeg" -> "image/jpeg"
            else -> return@withContext null
        }
        val orderedStages = stages.orEmpty()
            .filter { it in STAGE_ORDER }
            .sortedBy { STAGE_ORDER.indexOf(it) }
        val stageOrModeQuery = if (orderedStages.isNotEmpty()) {
            "stages=" + orderedStages.joinToString(",")
        } else {
            "mode=" + if (fullTranslate) "full" else "clean"
        }
        val url = baseUrl.trimEnd('/') + PROCESS_PATH +
            "?" + stageOrModeQuery +
            "&include_sfx=" + if (includeSfx) "1" else "0"
        val requestBuilder = Request.Builder()
            .url(url)
            .apply { if (token.isNotBlank()) header(TOKEN_HEADER, token) }
        if (!blocks.isNullOrEmpty()) {
            val encodedBlocks = java.util.Base64.getEncoder().encodeToString(
                json.encodeToString(blocks).toByteArray(Charsets.UTF_8),
            )
            requestBuilder.header(BLOCKS_HEADER, encodedBlocks)
        }
        val request = requestBuilder
            .post(file.readBytes().toRequestBody(mime.toMediaType()))
            .build()
        val call = http.newCall(request)
        val response = try {
            call.awaitResponse()
        } catch (error: IOException) {
            // İptal kaynaklı IOException devre kesiciyi açmaz; iptal yukarı taşınır.
            if (call.isCanceled() || !currentCoroutineContext().isActive) {
                throw CancellationException("Koharu isteği iptal edildi")
            }
            // Bağlantı/zaman aşımı: devre kesiciyi aç, bölüm boyunca bekleme olmasın.
            startCooldown()
            return@withContext null
        }
        response.use {
            if (!it.isSuccessful) return@withContext null
            val body = it.body?.string() ?: return@withContext null
            runCatching { json.decodeFromString<KoharuPageResponse>(body) }.getOrNull()
        }
    }

    /**
     * OkHttp çağrısını iptal edilebilir şekilde bekler: coroutine iptalinde
     * `call.cancel()` çalışır, böylece PC'de süren uzun istek anında kesilir.
     */
    private suspend fun Call.awaitResponse(): Response =
        suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { runCatching { cancel() } }
            enqueue(
                object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (continuation.isCancelled) return
                        continuation.resumeWithException(e)
                    }

                    override fun onResponse(call: Call, response: Response) {
                        continuation.resume(response) { _, value, _ -> value.close() }
                    }
                },
            )
        }

    companion object {
        const val CONNECT_TIMEOUT_SECONDS = 2L
        // Ilk sayfada Koharu modelleri yuklerken zaman asimina dusup sessizce
        // offline'a kaymamak icin genis okuma suresi.
        const val READ_TIMEOUT_SECONDS = 90L
        const val WRITE_TIMEOUT_SECONDS = 15L
        const val COOLDOWN_MS = 20_000L
        const val HEALTH_CACHE_MS = 15_000L
        const val TOKEN_HEADER = "X-Bridge-Token"
        const val BLOCKS_HEADER = "X-Bridge-Blocks"
        const val HEALTH_PATH = "/health"
        const val PROCESS_PATH = "/process_page"
        val STAGE_ORDER = listOf("detect", "recognize", "inpaint", "translate")
    }
}
