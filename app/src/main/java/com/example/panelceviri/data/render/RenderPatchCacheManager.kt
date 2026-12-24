package com.example.panelceviri.data.render

import android.graphics.Bitmap
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * `cacheDir/render_patches` altında alpha WebP önbelleği: 200 MB LRU +
 * SHA-256 girdi hash'i (sürüm damgalı). Dosya silme yalnızca bu dizinle sınırlıdır;
 * orijinal sayfa görsellerine asla dokunulmaz.
 */
class RenderPatchCacheManager(
    private val directory: File,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
) {

    fun fileFor(inputHash: String): File = File(directory, "$inputHash.webp")

    fun styleFileFor(inputHash: String): File = File(directory, "$inputHash.style")

    fun directory(): File = directory

    /** Metin/stroke stilini küçük yan dosyaya yazar; görsel yeniden decode edilmez. */
    suspend fun putTextStyle(inputHash: String, textColor: Int, strokeColor: Int?) =
        withContext(Dispatchers.IO) {
            directory.mkdirs()
            val target = styleFileFor(inputHash)
            val tmp = File(directory, "$inputHash.style.tmp")
            val body = "${textColor.toUInt().toString(16)}|${strokeColor?.toUInt()?.toString(16) ?: "-"}"
            tmp.writeText(body)
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) tmp.delete()
        }

    /** Yan dosyadaki çözülmüş (textColor, strokeColor) çiftini okur; yoksa null. */
    suspend fun readTextStyle(inputHash: String): Pair<Int, Int?>? = withContext(Dispatchers.IO) {
        val file = styleFileFor(inputHash)
        if (!file.isFile) return@withContext null
        runCatching {
            val parts = file.readText().trim().split("|")
            if (parts.size != 2) return@runCatching null
            val text = parts[0].toLong(16).toInt()
            val stroke = if (parts[1] == "-") null else parts[1].toLong(16).toInt()
            text to stroke
        }.getOrNull()
    }

    suspend fun putBitmap(inputHash: String, bitmap: Bitmap): File = withContext(Dispatchers.IO) {
        val bytes = encodeWebp(bitmap)
        putBytesInternal(inputHash, bytes)
    }

    suspend fun putBytes(inputHash: String, bytes: ByteArray): File = withContext(Dispatchers.IO) {
        putBytesInternal(inputHash, bytes)
    }

    private fun putBytesInternal(inputHash: String, bytes: ByteArray): File {
        directory.mkdirs()
        val target = fileFor(inputHash)
        val tmp = File(directory, "$inputHash.webp.tmp")
        tmp.writeBytes(bytes)
        if (target.exists()) target.delete()
        check(tmp.renameTo(target)) { "Önbellek dosyası yazılamadı: $inputHash" }
        target.setLastModified(System.currentTimeMillis())
        evictIfNeeded()
        return target
    }

    fun totalBytes(): Long = directory.listFiles()?.sumOf { it.length() } ?: 0L

    /** En eski erişimli dosyaları 200 MB sınırının altına inene kadar siler (son yazılan korunur). */
    fun evictIfNeeded() {
        val files = directory.listFiles()?.filter { it.isFile && it.extension == "webp" } ?: return
        if (files.size <= 1) return
        var total = files.sumOf { it.length() }
        if (total <= maxBytes) return
        val sorted = files.sortedBy { it.lastModified() }
        for (file in sorted) {
            if (total <= maxBytes) break
            val len = file.length()
            if (file.delete()) {
                total -= len
                styleFileFor(file.nameWithoutExtension).delete()
            }
        }
    }

    /** Yalnızca bu önbellek dizini altındaki dosyaları siler (güvenlik sınırı). */
    suspend fun deleteFiles(paths: List<String>) {
        if (paths.isEmpty()) return
        withContext(Dispatchers.IO) {
            val root = directory.canonicalPath
            for (path in paths) {
                runCatching {
                    val file = File(path)
                    val canonical = file.canonicalPath
                    if (canonical.startsWith(root + File.separator) && file.exists()) {
                        file.delete()
                        if (file.extension == "webp") {
                            styleFileFor(file.nameWithoutExtension).delete()
                        }
                    }
                }
            }
        }
    }

    private fun encodeWebp(bitmap: Bitmap): ByteArray {
        val format = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSLESS
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }
        val stream = java.io.ByteArrayOutputStream()
        val quality = if (format == Bitmap.CompressFormat.WEBP_LOSSLESS) 100 else 100
        check(bitmap.compress(format, quality, stream)) { "WebP kodlanamadı" }
        return stream.toByteArray()
    }

    companion object {
        const val DIR_NAME = "render_patches"
        const val DEFAULT_MAX_BYTES: Long = 200L * 1024 * 1024
        /** Hash girdisi sürüm damgası; cleaner/layout değişiklikleri eski yama girdilerini yeniler. */
        const val VERSION_STAMP = "clean=v32|layout=v14|fallbackClean=v8"

        fun inputHash(
            pagePath: String,
            pageIndex: Int,
            left: Int,
            top: Int,
            right: Int,
            bottom: Int,
            text: String,
            cleanMethod: String,
            manualFontSizeSp: Float?,
            fontName: String = "PATRICK_HAND",
            minFontSizeSp: Float = 11f,
            maxFontSizeSp: Float = 25f,
            fontIdentity: String = "",
            version: String = VERSION_STAMP,
        ): String {
            val raw = listOf(
                version,
                pagePath,
                pageIndex.toString(),
                left.toString(), top.toString(), right.toString(), bottom.toString(),
                text,
                cleanMethod,
                manualFontSizeSp?.toString() ?: "-",
                fontName,
                minFontSizeSp.toString(),
                maxFontSizeSp.toString(),
                fontIdentity,
            ).joinToString("|")
            val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}
