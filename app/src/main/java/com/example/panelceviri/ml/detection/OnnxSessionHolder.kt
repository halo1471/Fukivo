package com.example.panelceviri.ml.detection

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * ONNX Runtime oturum tutucusu (Aşama 13 iskeleti).
 *
 * Aynı anda tek model yüklüdür; [obtain] anahtarı (dosya yolu + boyut/değişim
 * zamanı) değişirse eski oturum kapatılıp yenisi kurulur. `setIntraOpNumThreads(2)`
 * pil dostudur. Çağrılar `Dispatchers.Default`/IO üzerinden yapılmalıdır.
 *
 * Not: 13.1'de yalnız Ascon yolu kullanır; Paddle det/rec oturumları 13.2'de
 * bu tutucuya bağlanacak.
 */
class OnnxSessionHolder {

    private val mutex = Mutex()

    @Volatile
    private var environment: OrtEnvironment? = null

    @Volatile
    private var session: OrtSession? = null

    @Volatile
    private var loadedKey: String? = null

    /** [key] için oturum döndürür; yükleme başarısızsa null (çağıran yedeğe düşer). */
    suspend fun obtain(
        key: String,
        intraOpThreads: Int = 2,
        interOpThreads: Int = 1,
        loader: () -> ByteArray,
    ): OrtSession? = mutex.withLock {
        session?.let { current ->
            if (loadedKey == key) return@withLock current
        }
        closeLocked()
        val created = runCatching {
            val env = environment ?: OrtEnvironment.getEnvironment().also { environment = it }
            val options = OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(intraOpThreads)
                setInterOpNumThreads(interOpThreads)
            }
            env.createSession(loader(), options)
        }.getOrNull()
        if (created != null) {
            session = created
            loadedKey = key
        }
        created
    }

    /** Girdi şekli (NCHW); oturum yoksa boş liste. */
    fun inputShape(): List<Int> = runCatching {
        (session?.inputInfo?.values?.firstOrNull() as? TensorInfo)
            ?.shape?.map { it.toInt() } ?: emptyList()
    }.getOrDefault(emptyList())

    fun environmentOrNull(): OrtEnvironment? = environment

    suspend fun close() {
        mutex.withLock { closeLocked() }
    }

    private fun closeLocked() {
        runCatching { session?.close() }
        session = null
        loadedKey = null
    }
}
