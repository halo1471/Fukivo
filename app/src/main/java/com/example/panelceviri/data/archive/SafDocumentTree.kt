package com.example.panelceviri.data.archive

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.example.panelceviri.data.files.ImageTypeDetector
import com.example.panelceviri.domain.library.LibraryNaming
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class FolderScanResult(
    val rootName: String,
    val images: List<ExtractedImage>,
    val directoryPaths: List<String>,
    val skippedJunk: Int,
    val skippedUnsupported: Int,
    val entryCount: Int,
)

/**
 * SAF `OpenDocumentTree` sonucunu yerleşik `DocumentsContract` ile tarar.
 * `DocumentFile` kullanılmaz. Görseller geçici köke kopyalanır; magic number,
 * boyut ve SHA-256 doğrulaması burada yapılır.
 */
object SafDocumentTree {

    private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "avif", "gif")
    private val PROJECTION = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
    )

    suspend fun scan(
        context: Context,
        treeUri: Uri,
        destinationRoot: File,
        limits: ArchiveLimits = ArchiveLimits.DEFAULT,
    ): FolderScanResult = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val rootDocumentId = DocumentsContract.getTreeDocumentId(treeUri)
        val rootName = queryDisplayName(resolver, treeUri, rootDocumentId)
            ?.let { LibraryNaming.sanitizeName(it) }
            ?.takeIf { it.isNotBlank() } ?: "İçe aktarılan klasör"
        val images = mutableListOf<ExtractedImage>()
        val directoryPaths = linkedSetOf<String>()
        val totalBytes = AtomicLong(0L)
        var entryCount = 0
        var skippedJunk = 0
        var skippedUnsupported = 0

        directoryPaths += rootName

        fun scanDirectory(documentId: String, relativeSegments: List<String>) {
            if (relativeSegments.size > limits.maxPathDepth) {
                throw ArchiveSecurityException(
                    "Klasör yolu çok derin: ${archivePath(relativeSegments)}",
                )
            }
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, documentId)
            val cursor = resolver.query(childrenUri, PROJECTION, null, null, null) ?: return
            cursor.use {
                val idIndex = it.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIndex = it.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIndex = it.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                if (idIndex < 0 || nameIndex < 0 || mimeIndex < 0) return
                val siblingNames = mutableSetOf<String>()
                while (it.moveToNext()) {
                    entryCount++
                    if (entryCount > limits.maxEntryCount) {
                        throw ArchiveLimitExceededException(
                            "Klasör öğe sayısı sınırı aşıldı: $entryCount > ${limits.maxEntryCount}",
                        )
                    }
                    val childId = it.getString(idIndex) ?: continue
                    val rawName = it.getString(nameIndex) ?: continue
                    val mime = it.getString(mimeIndex).orEmpty()
                    if (ArchiveJunkFilter.isJunk(rawName)) {
                        skippedJunk++
                        continue
                    }
                    val safeName = uniqueName(
                        LibraryNaming.sanitizeName(rawName).ifBlank { "Öğe" },
                        siblingNames,
                    )
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        val childSegments = relativeSegments + safeName
                        directoryPaths += archivePath(childSegments)
                        scanDirectory(childId, childSegments)
                    } else {
                        if (!looksLikeImage(mime, safeName)) {
                            skippedUnsupported++
                            continue
                        }
                        val target = File(destinationRoot, archivePath(relativeSegments + safeName))
                            .canonicalFile
                        val rootPrefix = destinationRoot.canonicalPath + File.separator
                        if (!target.path.startsWith(rootPrefix)) {
                            throw ArchiveSecurityException("Klasör yolu hedef dışına çıkıyor")
                        }
                        target.parentFile?.mkdirs()
                        val digest = MessageDigest.getInstance("SHA-256")
                        val childUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                        val input = resolver.openInputStream(childUri) ?: continue
                        input.use { stream ->
                            FileOutputStream(target).use { output ->
                                copyBoundedStream(
                                    input = stream,
                                    output = output,
                                    maxEntryBytes = limits.maxEntryBytes,
                                    totalCounter = totalBytes,
                                    maxTotalBytes = limits.maxTotalBytes,
                                    digest = digest,
                                )
                            }
                        }
                        val header = ByteArray(16)
                        val read = target.inputStream().use { it.read(header) }
                        val format = if (read > 0) {
                            ImageTypeDetector.detect(header.copyOf(read))
                        } else {
                            null
                        }
                        if (format == null) {
                            skippedUnsupported++
                            deleteQuietly(target)
                            continue
                        }
                        images += ExtractedImage(
                            relativePath = target.relativeTo(destinationRoot)
                                .invariantSeparatorsPath,
                            file = target,
                            format = format,
                            sha256 = digest.digest().joinToString("") { "%02x".format(it) },
                            size = target.length(),
                        )
                    }
                }
            }
        }

        scanDirectory(rootDocumentId, listOf(rootName))
        FolderScanResult(
            rootName = rootName,
            images = images,
            directoryPaths = directoryPaths.toList(),
            skippedJunk = skippedJunk,
            skippedUnsupported = skippedUnsupported,
            entryCount = entryCount,
        )
    }

    private fun queryDisplayName(
        resolver: android.content.ContentResolver,
        treeUri: Uri,
        documentId: String,
    ): String? = runCatching {
        val documentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
        resolver.query(
            documentUri,
            arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val index = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            if (index >= 0) cursor.getString(index) else null
        }
    }.getOrNull()

    private fun looksLikeImage(mime: String, name: String): Boolean {
        if (mime.startsWith("image/", ignoreCase = true)) return true
        return name.substringAfterLast('.', "").lowercase() in IMAGE_EXTENSIONS
    }

    private fun uniqueName(desired: String, used: MutableSet<String>): String {
        var candidate = desired
        var index = 2
        while (!used.add(candidate.lowercase())) {
            val dot = desired.lastIndexOf('.')
            candidate = if (dot > 0) {
                "${desired.substring(0, dot)} ($index)${desired.substring(dot)}"
            } else {
                "$desired ($index)"
            }
            index++
        }
        return candidate
    }
}
