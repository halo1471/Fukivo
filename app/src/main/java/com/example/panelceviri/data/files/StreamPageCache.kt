package com.example.panelceviri.data.files

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Stream sayfalari icin kalici chapter key; sourceId + chapterUrl disk keyidir. */
data class ChapterCacheKey(
    val sourceId: String,
    val chapterUrl: String,
)

/** Cache root altinda chapter basina klasor, source Page.index sayfa adlari. */
class StreamPageCache(
    private val rootDirectory: File,
    private val maxBytes: Long = MAX_STREAM_CACHE_BYTES,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val mutex = Mutex()

    fun chapterDirectoryName(sourceId: String, chapterUrl: String): String =
        chapterDirectoryName(ChapterCacheKey(sourceId, chapterUrl))

    fun chapterDirectoryName(key: ChapterCacheKey): String =
        sha256("${key.sourceId}\n${key.chapterUrl}")

    fun chapterDirectory(key: ChapterCacheKey): File = File(rootDirectory, chapterDirectoryName(key))

    fun pageFileName(pageIndex: Int, format: ImageFormat): String {
        require(pageIndex >= 0) { "pageIndex negatif olamaz" }
        return "page-$pageIndex.${format.extension}"
    }

    suspend fun findCachedPage(key: ChapterCacheKey, pageIndex: Int): File? = mutex.withLock {
        if (pageIndex < 0) return@withLock null
        val directory = chapterDirectory(key)
        val cached = findCachedPageInDirectory(directory, pageIndex)
        if (cached != null) touchChapter(directory)
        cached
    }

    suspend fun hasCachedPage(key: ChapterCacheKey, pageIndex: Int): Boolean =
        findCachedPage(key, pageIndex) != null

    suspend fun cachedPageIndices(key: ChapterCacheKey): Set<Int> = mutex.withLock {
        val directory = chapterDirectory(key)
        directory.listFiles().orEmpty()
            .mapNotNull { file -> pageIndexOf(file) }
            .toSet()
    }

    suspend fun hasCompleteCache(key: ChapterCacheKey, pageCount: Int): Boolean {
        if (pageCount <= 0) return false
        val indices = cachedPageIndices(key)
        return (0 until pageCount).all { it in indices }
    }

    suspend fun formatOf(file: File): ImageFormat? = formatFromCacheFile(file)

    /**
     * Sayfa bytes zaten memory'de alinir; once temp, sonra ATOMIC_MOVE.
     * Magic number kontrolu Content-Type veya URL uzantisina guvenmez.
     */
    suspend fun store(
        key: ChapterCacheKey,
        pageIndex: Int,
        bytes: ByteArray,
        format: ImageFormat,
    ): File = mutex.withLock {
        require(pageIndex >= 0) { "pageIndex negatif olamaz" }
        require(bytes.isNotEmpty()) { "Bos sayfa cache'lenmez" }
        val detected = ImageTypeDetector.detect(bytes)
            ?: throw IllegalArgumentException("Gorsel magic number taninmadi")
        require(detected == format) { "Gorsel formati uyusmuyor: $detected != $format" }

        val directory = chapterDirectory(key).apply { mkdirs() }
        val finalName = pageFileName(pageIndex, format)
        val finalFile = File(directory, finalName)

        if (finalFile.exists()) {
            touchChapter(directory)
            trimLocked(protectedKey = key)
            return@withLock finalFile
        }

        val temporary = File(directory, ".$finalName.${UUID.randomUUID()}.tmp")
        try {
            temporary.writeBytes(bytes)
            try {
                Files.move(
                    temporary.toPath(),
                    finalFile.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: java.nio.file.FileAlreadyExistsException) {
                // Baska bir in-flight indirme ayni page'i once tamamladi.
            }
            touchChapter(directory)
            trimLocked(protectedKey = key)
            finalFile
        } finally {
            if (temporary.exists()) temporary.delete()
        }
    }

    /** Verilen aktif chapter silinmez; diger en eski chapterlardan temizle. */
    suspend fun trim(protectedKey: ChapterCacheKey? = null): Unit = mutex.withLock { trimLocked(protectedKey) }

    /** Called while mutex is already held. */
    private fun trimLocked(protectedKey: ChapterCacheKey?) {
        if (maxBytes <= 0L) return
        rootDirectory.mkdirs()
        val protectedDirectoryName = protectedKey?.let(::chapterDirectoryName)

        fun chapterDirectories(): List<File> = rootDirectory.listFiles().orEmpty()
            .filter { it.isDirectory && !it.name.startsWith(".") }
            .toList()

        fun totalBytes(): Long = chapterDirectories()
            .flatMap { directory -> directory.walkTopDown().filter { it.isFile }.toList() }
            .sumOf { it.length() }

        // Orphan tmp'leri LRU size'a katma; yarim temp cleanup.
        rootDirectory.walkTopDown()
            .filter { it.isFile && it.name.endsWith(".tmp") }
            .forEach { it.delete() }

        var currentBytes = totalBytes()
        if (currentBytes <= maxBytes) return

        val oldestFirst = chapterDirectories()
            .sortedWith(compareBy<File> { it.lastModified() }.thenBy { it.name })
        val evictable = oldestFirst.filterNot { it.name == protectedDirectoryName }

        for (directory in evictable) {
            if (currentBytes <= maxBytes) break
            val directoryBytes = directory.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            if (directory.deleteRecursively()) currentBytes -= directoryBytes
        }

        // protectedKey aktif chapter hicbir kosulda silinmez; mümkünse yalnizca
        // protected disi en eski chapterlardan silinir.
    }

    suspend fun sizeBytes(): Long = mutex.withLock {
        rootDirectory.walkTopDown()
            .filter { it.isFile && !it.name.endsWith(".tmp") }
            .sumOf { it.length() }
    }

    suspend fun clear(): Unit = mutex.withLock {
        rootDirectory.deleteRecursively()
        rootDirectory.mkdirs()
    }

    private fun touchChapter(directory: File) {
        if (!directory.isDirectory) return
        val timestamp = now()
        directory.setLastModified(timestamp)
    }

    private fun findCachedPageInDirectory(directory: File, pageIndex: Int): File? {
        val prefix = "page-$pageIndex."
        return directory.listFiles().orEmpty()
            .filter { file ->
                file.isFile &&
                    file.name.startsWith(prefix) &&
                    formatFromCacheFile(file) != null
            }
            .sortedByDescending { it.lastModified() }
            .firstOrNull()
    }

    private fun pageIndexOf(file: File): Int? {
        if (!file.isFile || !file.name.startsWith("page-")) return null
        val dot = file.name.indexOf('.')
        if (dot <= "page-".length) return null
        val index = file.name.substring("page-".length, dot).toIntOrNull() ?: return null
        if (formatFromCacheFile(file) == null) return null
        return index
    }

    companion object {
        const val MAX_STREAM_CACHE_BYTES: Long = 500L * 1024L * 1024L
        const val ROOT_DIRECTORY_NAME = "stream_pages"

        private fun formatFromCacheFile(file: File): ImageFormat? {
            val extension = file.extension.lowercase()
            return ImageFormat.entries.firstOrNull { it.extension == extension }
        }

        fun formatFromCacheFileName(fileName: String): ImageFormat? {
            val extension = fileName.substringAfterLast('.', "").lowercase()
            return ImageFormat.entries.firstOrNull { it.extension == extension }
        }
    }
}

private fun sha256(value: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
    return buildString(digest.size * 2) {
        digest.forEach { byte -> append("%02x".format(byte)) }
    }
}
