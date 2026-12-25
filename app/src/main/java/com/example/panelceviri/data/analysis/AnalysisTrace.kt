package com.example.panelceviri.data.analysis

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.example.panelceviri.BuildConfig
import com.example.panelceviri.domain.analysis.BubbleBox
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * Aktif teşhis oturumunun tek taşıyıcısı. Üretimde Hilt singleton'u;
 * saf JVM testlerinde doğrudan `TraceScope()` örneklenir (oturum yoksa NoOp).
 */
@Singleton
class TraceScope @Inject constructor() {

    @Volatile
    var current: TraceSession? = null
        private set

    fun attach(session: TraceSession?) {
        current = session
    }
}

/**
 * Teşhis izi çekirdeği.
 *
 * Debug kapalıyken [TraceSession.NOOP] döner: dosya açılmaz, JSON üretilmez,
 * bitmap sıkıştırılmaz, callback çağrılmaz. Açıkken oturum başına
 * `run-<zaman>-<id>/trace.jsonl` ve `img/<traceId>__<stage>.png` yazılır,
 * oturum kapanışında aynı klasöre `.zip` üretilir.
 *
 * Saklama: son [MAX_RUNS] oturum ve toplam en fazla [MAX_BYTES] tutulur.
 * API anahtarı/token gibi gizli bilgiler yazılmaz.
 */
@Singleton
class AnalysisTrace @Inject constructor(
    @ApplicationContext private val context: Context,
    private val detectionSettings: DetectionSettingsStore,
    private val traceScope: TraceScope,
) {

    /** Testlerde kök dizin (C: diskine yazmamak için D: altındaki geçici klasör verilir). */
    @Volatile
    private var testRoot: File? = null

    @Volatile
    internal var detailedPagesOverride: Set<Int>? = null

    fun rootDir(): File = testRoot
        ?: context.getExternalFilesDir("debug_trace")
        ?: File(context.filesDir, "debug_trace")

    /** Yalnız testler için: kalıcı DataStore ayarına dokunmadan kök dizini sabitler. */
    internal fun useRootForTest(root: File) {
        testRoot = root
    }

    suspend fun isEnabled(): Boolean {
        if (!BuildConfig.DEBUG) return false
        val settingEnabled = runCatching { detectionSettings.debugTraceEnabledNow() }.getOrDefault(false)
        return traceRecordingAllowed(BuildConfig.DEBUG, settingEnabled)
    }

    /** Aktif oturum (yoksa null). Çeviri hattı aynı oturuma bağlanmak için kullanır. */
    fun currentSession(): TraceSession? = traceScope.current

    /** startRun'un sahip olduğu (endRun'da kapatılacak) oturumlar. */
    private val ownedSessions: MutableSet<TraceSession> = java.util.Collections.newSetFromMap(
        java.util.concurrent.ConcurrentHashMap(),
    )

    /**
     * Üretim girişi: ayar açıksa yeni bir oturum açar, kapalıysa [TraceSession.NOOP].
     * Aktif bir kapsam (ör. testlerde [withTraceEnabled]) varsa aynı oturum
     * paylaşılır ve [endRun] onu kapatmaz.
     */
    suspend fun startRun(
        batchId: String,
        detailedPages: Set<Int>? = detailedPagesOverride,
    ): TraceSession {
        if (!BuildConfig.DEBUG) return TraceSession.NOOP
        traceScope.current?.takeIf { it.enabled }?.let { return it }
        if (!isEnabled()) return TraceSession.NOOP
        return runCatching {
            val session = createSession(rootDir(), batchId, detailedPages)
            pruneRuns(rootDir())
            ownedSessions += session
            traceScope.attach(session)
            session
        }.getOrElse { throwable ->
            Log.w(TAG, "Teşhis izi açılamadı", throwable)
            TraceSession.NOOP
        }
    }

    suspend fun endRun(session: TraceSession) {
        if (session === TraceSession.NOOP) return
        // Paylaşılan (kapsam sahipli) oturum burada kapatılmaz.
        if (!ownedSessions.remove(session)) return
        runCatching {
            session.finish()
            if (traceScope.current === session) traceScope.attach(null)
        }.onFailure { Log.w(TAG, "Teşhis izi kapatılamadı", it) }
    }

    /**
     * Test kapsamı: verilen [runId]/[batchId] ile geçici oturum açar; kapsam
     * bitince oturum kapanır ve kalıcı ayar eskisi gibi kalır.
     */
    suspend fun <T> withTraceEnabled(
        runId: String,
        batchId: String = "test",
        detailedPages: Set<Int>? = emptySet(),
        rootDir: File = rootDir(),
        block: suspend (TraceSession) -> T,
    ): T {
        if (!BuildConfig.DEBUG) return block(TraceSession.NOOP)
        val session = createSession(rootDir, batchId, detailedPages, forcedRunId = runId)
        val previous = traceScope.current
        traceScope.attach(session)
        return try {
            block(session)
        } finally {
            runCatching { session.finish() }
            traceScope.attach(previous)
        }
    }

    private fun createSession(
        root: File,
        batchId: String,
        detailedPages: Set<Int>?,
        forcedRunId: String? = null,
    ): TraceSession {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val id = UUID.randomUUID().toString().take(6)
        val runId = forcedRunId ?: "run-$stamp-$id"
        val runDir = File(root, runId)
        val imgDir = File(runDir, IMG_DIR)
        runDir.mkdirs()
        imgDir.mkdirs()
        return TraceSession(runId = runId, batchId = batchId, detailedPages = detailedPages, runDir = runDir)
    }

    /** Son [MAX_RUNS] oturumu tut; toplam boyut [MAX_BYTES] üstündeyse en eskileri sil. */
    internal fun pruneRuns(root: File, keepRuns: Int = MAX_RUNS, maxBytes: Long = MAX_BYTES) {
        runCatching {
            val entries = (root.listFiles() ?: return).filter {
                it.name.startsWith("run-") && (it.isDirectory || it.extension == "zip")
            }
            // Aynı oturumun klasörü ve zip'i tek grup sayılır (ad öneki).
            val grouped = entries.groupBy { entry ->
                entry.name.removeSuffix(".zip")
            }.toSortedMap(compareByDescending { it })
            var kept = 0
            var total = 0L
            for ((_, files) in grouped) {
                val size = files.sumOf { entry ->
                    if (entry.isDirectory) {
                        entry.walkTopDown().filter { it.isFile }.sumOf { it.length() }
                    } else {
                        entry.length()
                    }
                }
                val keep = kept < keepRuns && (total + size) <= maxBytes
                if (keep) {
                    kept += 1
                    total += size
                } else {
                    files.forEach { file -> file.deleteRecursively() }
                }
            }
        }.onFailure { Log.w(TAG, "Teşhis izi temizliği başarısız", it) }
    }

    suspend fun clearAllTraces() = withContext(Dispatchers.IO) {
        runCatching {
            (rootDir().listFiles() ?: emptyArray()).forEach { it.deleteRecursively() }
        }.onFailure { Log.w(TAG, "Teşhis izleri temizlenemedi", it) }
        Unit
    }

    companion object {
        private const val TAG = "AnalysisTrace"
        internal const val IMG_DIR = "img"
        internal const val MAX_RUNS = 3
        internal const val MAX_BYTES = 250L * 1024 * 1024
    }
}

/**
 * Tek teşhis oturumu. [isEnabled] false iken (NOOP) tüm çağrılar anında döner.
 *
 * Bitmap güvenliği: [saveBitmap] bitmap'i çağıran thread'de senkron PNG'ye sıkıştırır;
 * arka plana yalnız ByteArray gider. Orijinal bitmap asla recycle edilmez.
 */
class TraceSession internal constructor(
    val runId: String,
    val batchId: String,
    val detailedPages: Set<Int>?,
    private val runDir: File?,
) {

    private val isEnabled: Boolean get() = runDir != null && runDir.exists()

    val enabled: Boolean get() = isEnabled

    private val json = Json

    private val finished = AtomicBoolean(false)
    private val dropped = AtomicInteger(0)
    private val writerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lines = Channel<String>(capacity = LINE_BUFFER)
    private val writerJob: Job = if (runDir == null) {
        Job().also { it.complete() }
    } else {
        lines.let { channel ->
            writerScope.launch {
                val file = File(runDir, TRACE_FILE)
                file.parentFile?.mkdirs()
                file.bufferedWriter(Charsets.UTF_8).use { writer ->
                    for (line in channel) {
                        runCatching { writer.write(line); writer.newLine() }
                    }
                }
            }
        }
    }
    private val pendingImages = mutableListOf<Job>()
    private val imageLock = Any()
    private val usedTraceIds = HashSet<String>()

    fun isDetailed(pageNumber: Int): Boolean {
        if (!isEnabled) return false
        val pages = detailedPages ?: return true
        return pageNumber in pages
    }

    /**
     * Benzersiz trace kimliği: `p<sayfa>-<stableId ilk 10>`; aynı sayfada çakışırsa
     * sonuna sıra eki eklenir. Tam bubbleId JSON satırında ayrıca taşınır.
     */
    fun traceId(pageNumber: Int, bubbleId: String): String {
        if (!isEnabled) return ""
        val base = "p$pageNumber-" + bubbleId.take(10)
        synchronized(usedTraceIds) {
            var id = base
            var suffix = 2
            while (!usedTraceIds.add(id)) {
                id = "$base-$suffix"
                suffix += 1
            }
            return id
        }
    }

    /** Tek JSON satırı. [fields] değerleri: primitif, String, koleksiyon, map, BubbleBox. */
    fun event(
        pageNumber: Int,
        type: String,
        traceId: String? = null,
        fields: Map<String, Any?> = emptyMap(),
    ) {
        if (!isEnabled) return
        runCatching {
            val line = buildJsonObject {
                put("ts", JsonPrimitive(System.currentTimeMillis()))
                put("runId", JsonPrimitive(runId))
                put("batchId", JsonPrimitive(batchId))
                put("pageNumber", JsonPrimitive(pageNumber))
                if (!traceId.isNullOrBlank()) put("traceId", JsonPrimitive(traceId))
                put("event", JsonPrimitive(type))
                for ((key, value) in fields) {
                    put(key, value.toJsonElement())
                }
            }.toString()
            if (!lines.trySend(line).isSuccess) dropped.incrementAndGet()
        }
    }

    /**
     * Detaylı sayfalarda (veya [force]) PNG yazar. Sıkıştırma çağıran thread'de
     * senkron yapılır; bitmap başka thread'e geçmez ve asla recycle edilmez.
     */
    fun saveBitmap(
        pageNumber: Int,
        traceId: String,
        stage: String,
        bitmap: Bitmap?,
        force: Boolean = false,
    ) {
        if (!isEnabled || bitmap == null || bitmap.isRecycled) return
        if (!force && !isDetailed(pageNumber)) return
        if (traceId.isBlank()) return
        runCatching {
            val bytes = ByteArrayOutputStream().use { out ->
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) return
                out.toByteArray()
            }
            val target = File(File(runDir, AnalysisTrace.IMG_DIR), "${traceId}__$stage.png")
            synchronized(imageLock) {
                pendingImages += writerScope.launch {
                    runCatching { target.writeBytes(bytes) }
                }
            }
        }
    }

    /** Kuyruktaki satır ve görselleri bitirir, ardından oturum ZIP'ini üretir. */
    suspend fun finish() {
        if (!isEnabled || !finished.compareAndSet(false, true)) return
        runCatching {
            if (dropped.get() > 0) {
                lines.trySend(
                    buildJsonObject {
                        put("ts", JsonPrimitive(System.currentTimeMillis()))
                        put("runId", JsonPrimitive(runId))
                        put("batchId", JsonPrimitive(batchId))
                        put("event", JsonPrimitive("trace_dropped_lines"))
                        put("dropped", JsonPrimitive(dropped.get()))
                    }.toString(),
                )
            }
            lines.close()
            writerJob.join()
            val images = synchronized(imageLock) { pendingImages.toList() }
            images.forEach { it.join() }
            runDir?.let { exportRunZip(it) }
        }
    }

    /** Aynı oturum klasörünü `run-<...>.zip` olarak sıkıştırır. */
    suspend fun exportRunZip(): File? = withContext(Dispatchers.IO) {
        val dir = runDir ?: return@withContext null
        runCatching { exportRunZip(dir) }.getOrNull()
    }

    private fun exportRunZip(dir: File): File? = runCatching {
        val zipFile = File(dir.parentFile, dir.name + ".zip")
        if (zipFile.exists() && zipFile.lastModified() >= newestModified(dir)) return zipFile
        ZipOutputStream(FileOutputStream(zipFile).buffered()).use { zip ->
            dir.walkTopDown().filter { it.isFile }.sortedBy { it.path }.forEach { file ->
                val name = file.relativeTo(dir).invariantSeparatorsPath
                zip.putNextEntry(ZipEntry(name))
                file.inputStream().buffered().use { input -> input.copyTo(zip) }
                zip.closeEntry()
            }
        }
        zipFile
    }.getOrNull()

    private fun newestModified(dir: File): Long =
        dir.walkTopDown().filter { it.isFile }.maxOfOrNull { it.lastModified() } ?: 0L

    private fun Any?.toJsonElement(): JsonElement = when (this) {
        null -> JsonNull
        is JsonElement -> this
        is Boolean -> JsonPrimitive(this)
        is Number -> JsonPrimitive(this)
        is String -> JsonPrimitive(this)
        is BubbleBox -> buildJsonObject {
            put("left", JsonPrimitive(left))
            put("top", JsonPrimitive(top))
            put("right", JsonPrimitive(right))
            put("bottom", JsonPrimitive(bottom))
        }
        is Map<*, *> -> JsonObject(entries.associate { it.key.toString() to it.value.toJsonElement() })
        is Iterable<*> -> JsonArray(map { it.toJsonElement() })
        is Array<*> -> JsonArray(map { it.toJsonElement() })
        else -> JsonPrimitive(toString())
    }

    companion object {
        private const val TRACE_FILE = "trace.jsonl"
        private const val LINE_BUFFER = 1024

        /** Kapalıyken kullanılan tek örnek: hiçbir iş yapmaz. */
        val NOOP = TraceSession(runId = "noop", batchId = "noop", detailedPages = emptySet(), runDir = null)
    }
}

/** Teşhis izi yalnızca debug derlemesinde ve kullanıcı ayarı açıkken kaydedilir. */
internal fun traceRecordingAllowed(debugBuild: Boolean, settingEnabled: Boolean): Boolean =
    debugBuild && settingEnabled

/** İki metnin kısa SHA-256 öneki (gizli içerik olmadan anahtar alanlarını ayırt etmek için). */
internal fun shortHash(value: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }.take(12)
}

/** Dosya adı için güvenli sadeleştirme (traceId zaten güvenli; ek girdiler için). */
internal fun safeFileToken(value: String): String =
    value.replace(Regex("[^A-Za-z0-9._-]"), "_").take(120)
