package com.example.panelceviri.data.archive

import java.io.BufferedOutputStream
import java.io.FileInputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Planı akışlı biçimde ZIP'e yazar. Dosya içerikleri belleğe alınmaz;
 * orijinal sayfa baytları olduğu gibi kopyalanır.
 */
object ArchiveZipWriter {

    fun write(
        plan: ArchiveExportPlan,
        output: OutputStream,
        onProgress: (completedPages: Int, totalPages: Int) -> Unit = { _, _ -> },
    ) {
        ZipOutputStream(BufferedOutputStream(output)).use { zip ->
            var completedPages = 0
            plan.entries.forEach { entry ->
                if (entry.name.endsWith('/')) {
                    val zipEntry = ZipEntry(entry.name).apply {
                        method = ZipEntry.STORED
                        size = 0L
                        compressedSize = 0L
                        crc = 0L
                        time = 0L
                    }
                    zip.putNextEntry(zipEntry)
                    zip.closeEntry()
                    return@forEach
                }

                val zipEntry = ZipEntry(entry.name).apply { time = 0L }
                zip.putNextEntry(zipEntry)
                when (val source = entry.source) {
                    is ArchiveEntrySource.FileSource -> {
                        FileInputStream(source.file).use { input ->
                            input.copyTo(zip, DEFAULT_BUFFER_SIZE)
                        }
                    }

                    is ArchiveEntrySource.BytesSource -> zip.write(source.bytes)
                    null -> Unit
                }
                zip.closeEntry()
                if (entry.isPage) {
                    completedPages++
                    onProgress(completedPages, plan.pageCount)
                }
            }
        }
    }
}
