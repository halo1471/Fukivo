package com.example.panelceviri.data.model

import android.content.Context
import android.util.Log
import com.example.panelceviri.domain.analysis.DetectionPipelineMode
import com.example.panelceviri.domain.detection.DetectionModel
import com.example.panelceviri.domain.detection.DetectionModelKind
import com.example.panelceviri.domain.detection.DetectionModelRegistry
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * İndirilen modellerin deposu: `filesDir/models/<alt-klasör>` (Aşama 13.2).
 *
 * Dosyalar APK'ya gömülmez. Her model indirme/içe aktarma sonunda SHA-256 ve
 * boyut doğrulanır; `models.json` yalnızca doğrulanmış dosyaları kaydeder.
 * Eski/bozuk dosya çalışma anında kullanılmaz (boyut ya da sözlük sayısı
 * uyuşmazsa kurulu sayılmaz).
 *
 * Alt klasör düzeni (izolasyon): Ascon `models/ascon`, Paddle `models/paddle`.
 * Önceki sürümde `models/` köküne inmiş geçerli dosyalar [ensureMigrated] ile
 * SHA koruyarak otomatik taşınır; kullanıcı yeniden indirme yapmaz.
 */
@Singleton
class ModelStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }
    private val mutex = Mutex()

    @Volatile
    private var manifestCache: ModelManifest? = null

    @Volatile
    private var migrated = false

    @Serializable
    data class ManifestEntry(
        val fileName: String,
        val sha256: String,
        val sizeBytes: Long,
        val version: String,
        val installedAt: Long = 0L,
        /** YAML'dan çıkarılan sözlük için giriş sayısı; diğer modellerde 0. */
        val dictionaryEntries: Int = 0,
        /**
         * Paddle Rec deneme çıkarımıyla doğrulanan son çıktı sınıf sayısı
         * (beklenen: sözlük girişi + 2). 0 = henüz doğrulanmadı.
         */
        val recClassCount: Int = 0,
    )

    @Serializable
    data class ModelManifest(
        val entries: Map<String, ManifestEntry> = emptyMap(),
    )

    fun directory(): File = File(context.filesDir, DIR_NAME)

    fun subdirName(kind: DetectionModelKind): String = when (kind) {
        DetectionModelKind.ASCON_BUBBLE -> ASCON_SUBDIR
        DetectionModelKind.PADDLE_DET,
        DetectionModelKind.PADDLE_REC,
        DetectionModelKind.PADDLE_DICT -> PADDLE_SUBDIR
        DetectionModelKind.ONNX_LEGACY -> ONNX_SUBDIR
    }

    fun fileFor(model: DetectionModel): File =
        File(File(directory(), subdirName(model.kind)), model.fileName)

    fun partFileFor(model: DetectionModel): File =
        File(File(directory(), subdirName(model.kind)), model.fileName + ".part")

    /**
     * Modelin alt klasörünü (`models/ascon` veya `models/paddle`) oluşturur.
     * Tüm yazma yolları (indirme `.part`, SAF import, sözlük yazımı, taşıma)
     * dosyayı açmadan önce bunu çağırır; alt klasör yokken açılan dosya
     * ENOENT verir (13.1/13.2 cihaz hatasının kök nedeni).
     */
    fun ensureModelDir(model: DetectionModel) {
        File(directory(), subdirName(model.kind)).mkdirs()
    }

    /**
     * Eski `models/` köküne indirilmiş geçerli dosyaları alt klasörlere taşır
     * (tek seferlik; aynı SHA/boyut korunur, manifest kayıtları dosya adıyla
     * eşleştiği için değişmez). Tüm okuma/indirme yolları başında çağrılır.
     */
    suspend fun ensureMigrated() {
        if (migrated) return
        mutex.withLock {
            if (migrated) return@withLock
            withContext(Dispatchers.IO) {
                for (model in DetectionModelRegistry.all) {
                    // Alt klasör legacy olsa da olmasa da her durumda oluşur
                    // (taze kurulumda .part yazımının ENOENT vermemesi için).
                    ensureModelDir(model)
                    val legacy = File(directory(), model.fileName)
                    val target = fileFor(model)
                    if (legacy.isFile && !target.isFile) {
                        val legacyLength = legacy.length()
                        val moved = runCatching { legacy.renameTo(target) }
                            .onFailure { throwable ->
                                Log.w(TAG, "Model taşınamadı-rename: ${model.fileName}", throwable)
                            }
                            .getOrDefault(false)
                        if (!moved) {
                            runCatching { legacy.copyTo(target, overwrite = true) }
                                .onFailure { throwable ->
                                    Log.w(TAG, "Model taşınamadı-copy: ${model.fileName}", throwable)
                                }
                        }
                        val targetOk = target.isFile && target.length() == legacyLength
                        if (targetOk) {
                            if (legacy.isFile && !legacy.delete()) {
                                Log.w(TAG, "Taşınan eski model dosyası silinemedi: ${model.fileName}")
                            }
                            Log.i(TAG, "Model alt klasöre taşındı: ${model.fileName} → ${target.parent}")
                        } else {
                            // Yarım/bozuk hedef: legacy korunur (sonraki açılışta
                            // yeniden denenir); yarım hedef temizlenir.
                            Log.w(
                                TAG,
                                "Model taşıma doğrulanamadı, eski dosya korunuyor: " +
                                    "${model.fileName} (hedef=${target.length()}/$legacyLength)",
                            )
                            if (target.isFile) runCatching { target.delete() }
                        }
                    } else if (legacy.isFile && target.isFile) {
                        // Hedef zaten var: boyutlar birebir eşleşiyorsa eskisi
                        // silinir; eşleşmiyorsa legacy korunur (güvenli).
                        if (target.length() == legacy.length()) {
                            if (!legacy.delete()) {
                                Log.w(TAG, "Eski model dosyası silinemedi: ${model.fileName}")
                            }
                        } else {
                            Log.w(
                                TAG,
                                "Model hedefi boyut uyumsuzluğu; eski dosya korunuyor: " +
                                    "${model.fileName} (hedef=${target.length()} legacy=${legacy.length()})",
                            )
                        }
                    }
                    val legacyPart = File(directory(), model.fileName + ".part")
                    if (legacyPart.isFile) {
                        runCatching { legacyPart.delete() }
                    }
                }
            }
            migrated = true
        }
    }

    fun isInstalled(model: DetectionModel): Boolean {
        val file = fileFor(model)
        if (!file.isFile || file.length() <= 0L) return false
        if (model.extractYamlDictionary) {
            val entry = manifest().entries[model.fileName] ?: return false
            return entry.version == model.version &&
                entry.dictionaryEntries == model.expectedDictionaryEntries
        }
        return file.length() == model.sizeBytes
    }

    fun isModeInstalled(mode: DetectionPipelineMode): Boolean {
        if (!mode.needsAnyModel) return true
        return DetectionModelRegistry.requiredFor(mode).all { isInstalled(it) }
    }

    fun paddleInstalled(): Boolean = listOf(
        DetectionModelRegistry.PADDLE_DET,
        DetectionModelRegistry.PADDLE_REC,
        DetectionModelRegistry.PADDLE_DICT,
    ).all { isInstalled(it) }

    fun bubbleInstalled(): Boolean = isInstalled(DetectionModelRegistry.ASCON_BUBBLE)

    /**
     * Rec çıkarımı sözlükle doğrulandı mı? Deneme çıkarımı son çıktı sınıf
     * sayısı == sözlük girişi + 2 (blank + boşluk) olmalı (Baş Mimar şartı 2).
     */
    fun isRecVerified(): Boolean {
        val dict = DetectionModelRegistry.PADDLE_DICT
        val expected = dict.expectedDictionaryEntries + 2
        val entry = manifest().entries[DetectionModelRegistry.PADDLE_REC.fileName] ?: return false
        return entry.recClassCount == expected
    }

    fun recVerifiedClassCount(): Int =
        manifest().entries[DetectionModelRegistry.PADDLE_REC.fileName]?.recClassCount ?: 0

    /** Doğrulama sonucunu manifest'e işler (0 = doğrulanamadı/sıfırlama). */
    suspend fun registerRecVerification(classCount: Int) {
        mutex.withLock {
            val current = manifest()
            val fileName = DetectionModelRegistry.PADDLE_REC.fileName
            val existing = current.entries[fileName]
            if (existing == null) {
                if (classCount == 0) return@withLock
                writeManifest(
                    current.copy(
                        entries = current.entries + (
                            fileName to ManifestEntry(
                                fileName = fileName,
                                sha256 = DetectionModelRegistry.PADDLE_REC.sha256,
                                sizeBytes = DetectionModelRegistry.PADDLE_REC.sizeBytes,
                                version = DetectionModelRegistry.PADDLE_REC.version,
                                installedAt = System.currentTimeMillis(),
                                recClassCount = classCount,
                            )
                            ),
                    ),
                )
            } else {
                writeManifest(
                    current.copy(
                        entries = current.entries +
                            (fileName to existing.copy(recClassCount = classCount)),
                    ),
                )
            }
        }
    }

    /** Kurulu modellerin kısa SHA-256 damgası; moda göre parmak izi. */
    fun fingerprintFor(mode: DetectionPipelineMode): String {
        val required = DetectionModelRegistry.requiredFor(mode)
        if (required.isEmpty()) return "none"
        return required.joinToString(";") { model ->
            val short = model.sha256.take(12)
            if (isInstalled(model)) short else "missing"
        }
    }

    fun installedKinds(): Set<DetectionModelKind> = DetectionModelRegistry.all
        .filter { isInstalled(it) }
        .map { it.kind }
        .toSet()

    fun installedBytes(): Long = DetectionModelRegistry.all.sumOf { model ->
        val file = fileFor(model)
        if (isInstalled(model) && file.isFile) file.length() else 0L
    }

    /** SHA-256 (hex, küçük harf). Akış hâlinde hesaplar; dosyayı belleğe almaz. */
    suspend fun sha256(file: File): String = withContext(Dispatchers.IO) {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { stream ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = stream.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Doğrulanmış dosyayı manifeste işler; atomik yazım. */
    suspend fun registerInstalled(
        model: DetectionModel,
        sha256: String,
        sizeBytes: Long,
        dictionaryEntries: Int = 0,
    ) {
        mutex.withLock {
            val current = manifest()
            val entry = ManifestEntry(
                fileName = model.fileName,
                sha256 = sha256,
                sizeBytes = sizeBytes,
                version = model.version,
                installedAt = System.currentTimeMillis(),
                dictionaryEntries = dictionaryEntries,
            )
            val updated = current.copy(entries = current.entries + (model.fileName to entry))
            writeManifest(updated)
        }
    }

    suspend fun unregister(fileName: String) {
        mutex.withLock {
            val current = manifest()
            if (fileName !in current.entries) return@withLock
            writeManifest(current.copy(entries = current.entries - fileName))
        }
    }

    private fun manifest(): ModelManifest {
        manifestCache?.let { return it }
        val file = File(directory(), MANIFEST_NAME)
        val parsed = if (file.isFile) {
            runCatching { json.decodeFromString<ModelManifest>(file.readText(Charsets.UTF_8)) }
                .getOrDefault(ModelManifest())
        } else {
            ModelManifest()
        }
        manifestCache = parsed
        return parsed
    }

    private fun writeManifest(manifest: ModelManifest) {
        val dir = directory()
        dir.mkdirs()
        val target = File(dir, MANIFEST_NAME)
        val tmp = File(dir, MANIFEST_NAME + ".tmp")
        tmp.writeText(json.encodeToString(manifest), Charsets.UTF_8)
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            tmp.delete()
            error("Model manifesti yazılamadı")
        }
        manifestCache = manifest
    }

    companion object {
        private const val TAG = "ModelStore"
        const val DIR_NAME = "models"
        const val MANIFEST_NAME = "models.json"
        const val ASCON_SUBDIR = "ascon"
        const val PADDLE_SUBDIR = "paddle"
        const val ONNX_SUBDIR = "onnx"
    }
}
