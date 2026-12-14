package com.example.panelceviri.data.archive

import com.example.panelceviri.data.files.ImageFormat
import com.example.panelceviri.data.files.ImageTypeDetector
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.ZipInputStream

data class ExtractedImage(
    val relativePath: String,
    val file: File,
    val format: ImageFormat,
    val sha256: String,
    val size: Long,
)

data class ExtractedArchive(
    val root: File,
    val images: List<ExtractedImage>,
    val jsonFiles: Map<String, File>,
    val skippedJunk: Int,
    val skippedUnsupported: Int,
    val entryCount: Int,
    val directoryPaths: List<String> = emptyList(),
) {
    val format: ArchiveFormat by lazy {
        ArchiveFormat.fromEntryNames(jsonFiles.keys + images.map { it.relativePath })
    }
}

/**
 * ZIP arşivini güvenli biçimde geçici köke açar. Zip-Slip, çöp, entry/toplam
 * boyut ve entry sayısı denetimleri burada uygulanır.
 */
object ArchiveExtractor {

    fun extract(
        input: InputStream,
        destinationRoot: File,
        limits: ArchiveLimits = ArchiveLimits.DEFAULT,
    ): ExtractedArchive {
        if (!destinationRoot.exists() && !destinationRoot.mkdirs() && !destinationRoot.isDirectory) {
            throw ArchiveFormatException("Geçici arşiv klasörü oluşturulamadı")
        }
        val root = destinationRoot.canonicalFile
        val images = mutableListOf<ExtractedImage>()
        val jsonFiles = linkedMapOf<String, File>()
        val directoryPaths = linkedSetOf<String>()
        val usedPaths = mutableSetOf<String>()
        val totalBytes = AtomicLong(0L)
        var entryCount = 0
        var skippedJunk = 0
        var skippedUnsupported = 0

        ZipInputStream(BufferedInputStream(input)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entryCount++
                if (entryCount > limits.maxEntryCount) {
                    throw ArchiveLimitExceededException(
                        "Arşiv entry sayısı sınırı aşıldı: $entryCount > ${limits.maxEntryCount}",
                    )
                }
                val rawName = entry.name
                val isDirectory = entry.isDirectory || rawName.endsWith('/') || rawName.endsWith('\\')
                if (ArchiveJunkFilter.isJunk(rawName)) {
                    skippedJunk++
                    zip.closeEntry()
                    continue
                }
                if (isDirectory) {
                    val target = resolveSafeZipEntry(root, rawName, limits.maxPathDepth)
                    if (!target.exists() && !target.mkdirs() && !target.isDirectory) {
                        throw ArchiveFormatException("Arşiv klasörü oluşturulamadı: ${target.name}")
                    }
                    directoryPaths += target.relativeTo(root).invariantSeparatorsPath
                    zip.closeEntry()
                    continue
                }

                val target = resolveSafeZipEntry(root, rawName, limits.maxPathDepth)
                val canonical = target.canonicalPath
                if (!usedPaths.add(canonical.lowercase())) {
                    throw ArchiveSecurityException("Yinelenen arşiv yolu: $rawName")
                }
                target.parentFile?.let { parent ->
                    if (!parent.exists() && !parent.mkdirs() && !parent.isDirectory) {
                        throw ArchiveFormatException("Arşiv klasörü oluşturulamadı: ${parent.name}")
                    }
                }

                val relative = target.relativeTo(root).invariantSeparatorsPath
                val isJson = rawName.endsWith(".json", ignoreCase = true)
                val digest = MessageDigest.getInstance("SHA-256")

                if (isJson) {
                    val buffer = ByteArrayOutputStream()
                    copyBoundedStream(
                        input = zip,
                        output = buffer,
                        maxEntryBytes = minOf(limits.maxEntryBytes, limits.maxJsonBytes),
                        totalCounter = totalBytes,
                        maxTotalBytes = limits.maxTotalBytes,
                        digest = digest,
                    )
                    target.writeBytes(buffer.toByteArray())
                    jsonFiles[relative] = target
                } else {
                    FileOutputStream(target).use { output ->
                        copyBoundedStream(
                            input = zip,
                            output = output,
                            maxEntryBytes = limits.maxEntryBytes,
                            totalCounter = totalBytes,
                            maxTotalBytes = limits.maxTotalBytes,
                            digest = digest,
                        )
                    }
                    val format = detectImage(target)
                    if (format == null) {
                        skippedUnsupported++
                        target.delete()
                        zip.closeEntry()
                        continue
                    }
                    images += ExtractedImage(
                        relativePath = relative,
                        file = target,
                        format = format,
                        sha256 = digest.digest().joinToString("") { "%02x".format(it) },
                        size = target.length(),
                    )
                }
                zip.closeEntry()
            }
        }

        return ExtractedArchive(
            root = root,
            images = images,
            jsonFiles = jsonFiles,
            skippedJunk = skippedJunk,
            skippedUnsupported = skippedUnsupported,
            entryCount = entryCount,
            directoryPaths = directoryPaths.toList(),
        )
    }

    private fun detectImage(file: File): ImageFormat? {
        val header = ByteArray(16)
        val read = file.inputStream().use { it.read(header) }
        if (read <= 0) return null
        return ImageTypeDetector.detect(header.copyOf(read))
    }
}
