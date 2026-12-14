package com.example.panelceviri.data.archive

import com.example.panelceviri.domain.analysis.DetectedBubble
import com.example.panelceviri.domain.analysis.StitchedBubble
import com.example.panelceviri.domain.library.LibraryNaming
import java.io.File

/** Dışa aktarılacak tek sayfa. [file] orijinal sayfa dosyasıdır; salt okunur. */
data class ArchivePageData(
    val index: Int,
    val file: File,
    val width: Int,
    val height: Int,
    val sha256: String,
)

/** Bir bölümün arşive girecek tüm verisi. */
data class ArchiveChapterData(
    val title: String,
    val status: String,
    val pages: List<ArchivePageData>,
    val bubbles: List<DetectedBubble> = emptyList(),
    val stitches: List<StitchedBubble> = emptyList(),
    val approvedPages: Set<String> = emptySet(),
)

/** Klasör ağacındaki bölüm; [folderPath] seçilen kökten bölümün klasörüne kadar adlardır. */
data class ArchiveChapterExport(
    val folderPath: List<String>,
    val chapter: ArchiveChapterData,
)

data class ArchiveExportPlanRequest(
    val chapters: List<ArchiveChapterExport>,
    val format: ArchiveFormat,
    /** Tek bölüm doğrudan arşiv köküne yazılır (görseller kökte). */
    val singleChapterAtRoot: Boolean = false,
    val emptyFolders: List<List<String>> = emptyList(),
)

sealed interface ArchiveEntrySource {
    data class FileSource(val file: File) : ArchiveEntrySource
    data class BytesSource(val bytes: ByteArray) : ArchiveEntrySource
}

data class ArchiveEntrySpec(
    val name: String,
    val source: ArchiveEntrySource? = null,
    val isPage: Boolean = false,
)

data class ArchiveExportPlan(
    val entries: List<ArchiveEntrySpec>,
    val pageCount: Int,
)

/**
 * Arşiv yolunu ve JSON içeriğini üretir. Dosya kopyalama yapmaz; yalnız
 * deterministik bir plan oluşturur. Saf Kotlin'dir ve testlerde kolayca
 * doğrulanabilir.
 */
object ArchiveExportPlanBuilder {

    private const val META_FILE = "meta.json"
    private const val TRANSLATIONS_FILE = "translations.json"

    fun build(request: ArchiveExportPlanRequest): ArchiveExportPlan {
        require(request.chapters.isNotEmpty()) { "Dışa aktarılacak bölüm yok" }
        val allocator = PathAllocator()
        val entries = mutableListOf<ArchiveEntrySpec>()
        val usedEntries = mutableSetOf<String>()
        var pageCount = 0

        fun addDirectory(path: List<String>) {
            if (path.isEmpty()) return
            val name = archivePath(path) + "/"
            if (usedEntries.add(name.lowercase())) {
                entries += ArchiveEntrySpec(name = name)
            }
        }

        request.emptyFolders.forEach { folder ->
            val allocated = allocator.allocatePath(folder)
            allocated.indices.forEach { index ->
                addDirectory(allocated.take(index + 1))
            }
        }

        request.chapters.forEach { item ->
            val folderPath = allocator.allocatePath(item.folderPath)
            folderPath.indices.forEach { index ->
                addDirectory(folderPath.take(index + 1))
            }

            val chapterRoot = when {
                folderPath.isNotEmpty() -> {
                    val parent = archivePath(folderPath)
                    folderPath + allocator.allocateChild(parent, item.chapter.title)
                }

                request.singleChapterAtRoot -> emptyList()
                else -> {
                    listOf(allocator.allocateChild("", item.chapter.title))
                }
            }
            chapterRoot.indices.forEach { index ->
                addDirectory(chapterRoot.take(index + 1))
            }

            val pageFiles = linkMap()
            val pageNames = mutableSetOf<String>()
            val pages = item.chapter.pages.sortedBy { it.index }
            pages.forEach { page ->
                val desired = sanitizeArchiveFileName(page.file.name)
                val fileName = uniqueFileName(desired, pageNames)
                pageFiles[page.file.absolutePath] = fileName
                val entryName = archivePath(chapterRoot + fileName)
                if (usedEntries.add(entryName.lowercase())) {
                    entries += ArchiveEntrySpec(
                        name = entryName,
                        source = ArchiveEntrySource.FileSource(page.file),
                        isPage = true,
                    )
                    pageCount++
                }
            }

            if (request.format == ArchiveFormat.PTZ) {
                val meta = ArchiveMetaDto(
                    chapter = ArchiveChapterMetaDto(
                        title = item.chapter.title,
                        status = item.chapter.status,
                        pageCount = pages.size,
                    ),
                    pages = pages.map { page ->
                        ArchivePageMetaDto(
                            file = pageFiles[page.file.absolutePath].orEmpty(),
                            index = page.index,
                            width = page.width,
                            height = page.height,
                            sha256 = page.sha256,
                        )
                    },
                )
                val translations = ArchiveTranslationsDto(
                    bubbles = item.chapter.bubbles.mapNotNull { bubble ->
                        val pageFile = pageFiles[bubble.pagePath] ?: return@mapNotNull null
                        ArchiveJsonCodec.bubbleToDto(bubble, pageFile)
                    },
                    stitches = item.chapter.stitches.map { stitch ->
                        ArchiveJsonCodec.stitchToDto(stitch, pageFiles)
                    },
                    approvedPages = item.chapter.approvedPages.mapNotNull { pageFiles[it] }.distinct(),
                )
                addBytesEntry(
                    entries = entries,
                    used = usedEntries,
                    name = archivePath(chapterRoot + META_FILE),
                    bytes = ArchiveJsonCodec.encodeMeta(meta),
                )
                addBytesEntry(
                    entries = entries,
                    used = usedEntries,
                    name = archivePath(chapterRoot + TRANSLATIONS_FILE),
                    bytes = ArchiveJsonCodec.encodeTranslations(translations),
                )
            }
        }

        return ArchiveExportPlan(entries = entries, pageCount = pageCount)
    }

    private fun addBytesEntry(
        entries: MutableList<ArchiveEntrySpec>,
        used: MutableSet<String>,
        name: String,
        bytes: ByteArray,
    ) {
        if (!used.add(name.lowercase())) return
        entries += ArchiveEntrySpec(name = name, source = ArchiveEntrySource.BytesSource(bytes))
    }

    private fun uniqueFileName(desired: String, used: MutableSet<String>): String {
        if (used.add(desired.lowercase())) return desired
        val dot = desired.lastIndexOf('.')
        val base = if (dot > 0) desired.substring(0, dot) else desired
        val extension = if (dot > 0) desired.substring(dot) else ""
        var index = 2
        while (true) {
            val candidate = "$base ($index)$extension"
            if (used.add(candidate.lowercase())) return candidate
            index++
        }
    }

    private fun linkMap(): MutableMap<String, String> = mutableMapOf()

    /** Aynı üst yol altında klasörleri birleştirir; bölüm adlarını benzersizleştirir. */
    private class PathAllocator {
        private val children = mutableMapOf<String, MutableSet<String>>()
        private val folderLookup = mutableMapOf<String, MutableMap<String, String>>()

        fun allocatePath(segments: List<String>): List<String> {
            val result = mutableListOf<String>()
            segments.forEach { segment ->
                val parent = archivePath(result)
                result += resolveChild(parent, segment)
            }
            return result
        }

        fun allocateChild(parent: String, desired: String): String {
            val used = children.getOrPut(parent.lowercase()) { mutableSetOf() }
            val safe = LibraryNaming.sanitizeName(desired).ifBlank { "Bölüm" }
            var candidate = safe
            var index = 2
            while (!used.add(candidate.lowercase())) {
                candidate = "$safe ($index)"
                index++
            }
            return candidate
        }

        private fun resolveChild(parent: String, desired: String): String {
            val safe = LibraryNaming.sanitizeName(desired).ifBlank { "Klasör" }
            val lookup = folderLookup.getOrPut(parent.lowercase()) { mutableMapOf() }
            lookup[safe.lowercase()]?.let { return it }
            val allocated = allocateChild(parent, safe)
            lookup[safe.lowercase()] = allocated
            return allocated
        }
    }
}
