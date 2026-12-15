package com.example.panelceviri.ml.detection

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * ONNX Runtime oturum tutucusu (Aşama 13).
 *
 * Her yuva (slot) adı için ayrı oturum tutulur: Ascon tek oturum kullanırken
 * Paddle det/rec aynı anda iki oturum ister. Aynı yuvada anahtar (dosya yolu +
 * boyut/değişim zamanı) değişirse eski oturum kapatılıp yenisi kurulur.
 * `setIntraOpNumThreads(2)` / `setInterOpNumThreads(1)` pil dostudur.
 * Çağrılar `Dispatchers.Default`/IO üzerinden yapılmalıdır.
 */
class OnnxSessionHolder {

    private val mutex = Mutex()

    @Volatile
    private var environment: OrtEnvironment? = null

    private val sessions = mutableMapOf<String, OrtSession>()
    private val loadedKeys = mutableMapOf<String, String>()

    /** Varsayılan yuva için oturum (geriye dönük uyumlu API). */
    suspend fun obtain(
        key: String,
        intraOpThreads: Int = 2,
        interOpThreads: Int = 1,
        loader: () -> ByteArray,
    ): OrtSession? = obtainNamed(DEFAULT_SLOT, key, intraOpThreads, interOpThreads, loader)

    /** [slot] için oturum döndürür; yükleme başarısızsa null (çağıran yedeğe düşer). */
    suspend fun obtainNamed(
        slot: String,
        key: String,
        intraOpThreads: Int = 2,
        interOpThreads: Int = 1,
        loader: () -> ByteArray,
    ): OrtSession? = mutex.withLock {
        sessions[slot]?.let { current ->
            if (loadedKeys[slot] == key) return@withLock current
        }
        closeSlotLocked(slot)
        val created = runCatching {
            val env = environment ?: OrtEnvironment.getEnvironment().also { environment = it }
            val options = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(intraOpThreads)
                setInterOpNumThreads(interOpThreads)
            }
            env.createSession(loader(), options)
        }.onFailure { throwable ->
            // Sessiz yutma yok: LDPlayer gibi ADB'siz ortamlarda sebep
            // en azından Log.w ile görünür olur; CancellationException hariç.
            if (throwable !is CancellationException) {
                Log.w(
                    TAG,
                    "ONNX oturumu kurulamadı slot=$slot key=$key: " +
                        "${throwable.javaClass.simpleName}: ${throwable.message}",
                    throwable,
                )
            }
        }.getOrNull()
        if (created != null) {
            sessions[slot] = created
            loadedKeys[slot] = key
        }
        created
    }

    fun sessionFor(slot: String = DEFAULT_SLOT): OrtSession? = sessions[slot]

    /** Girdi şekli (NCHW); oturum yoksa boş liste. */
    fun inputShape(slot: String = DEFAULT_SLOT): List<Int> = runCatching {
        (sessions[slot]?.inputInfo?.values?.firstOrNull() as? TensorInfo)
            ?.shape?.map { it.toInt() } ?: emptyList()
    }.getOrDefault(emptyList())

    /** İlk çıktının şekli (NCHW vb.); oturum yoksa boş liste. */
    fun outputShape(slot: String = DEFAULT_SLOT): List<Int> = runCatching {
        (sessions[slot]?.outputInfo?.values?.firstOrNull() as? TensorInfo)
            ?.shape?.map { it.toInt() } ?: emptyList()
    }.getOrDefault(emptyList())

    fun environmentOrNull(): OrtEnvironment? = environment

    /** [slot] verilirse yalnız o yuva, verilmezse tüm yuvalar kapatılır. */
    suspend fun close(slot: String? = null) {
        mutex.withLock {
            if (slot == null) {
                sessions.keys.toList().forEach { closeSlotLocked(it) }
            } else {
                closeSlotLocked(slot)
            }
        }
    }

    private fun closeSlotLocked(slot: String) {
        runCatching { sessions[slot]?.close() }
        sessions.remove(slot)
        loadedKeys.remove(slot)
    }

    companion object {
        private const val TAG = "OnnxSession"
        const val DEFAULT_SLOT = "default"
    }
}
