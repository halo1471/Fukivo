package com.example.panelceviri.data.archive

import com.example.panelceviri.data.files.ImageFormat
import com.example.panelceviri.domain.model.ChapterStatus
import java.io.File

data class ExtractedPage(
    val fileName: String,
    val file: File,
    val relativePath: String,
    val format: ImageFormat,
    val sha256: String,
    val width: Int = 0,
    val height: Int = 0,
)

data class ExtractedChapter(
    /** Arşiv köküne göre klasör yolu; kök görseller için boş. */
    val relativeDir: String,
    val title: String,
    val status: String,
    val pages: List<ExtractedPage>,
    val meta: ArchiveMetaDto? = null,
    val translations: ArchiveTranslationsDto? = null,
    val warnings: List<String> = emptyList(),
)

/**
 * Açılmış arşivdeki görselleri bölümlere ayırır, `meta.json` /
 * `translations.json` dosyalarını eşler ve `.ptz` SHA-256 doğrulamasını yapar.
 * `.cbz` arşivlerinde hash zaten [ArchiveExtractor] tarafından sıfırdan
 * hesaplanmıştır.
 */
object ArchiveContentAnalyzer {

    fun analyze(extracted: ExtractedArchive, fallbackTitle: String): List<ExtractedChapter> {
        if (extracted.images.isEmpty()) {
            throw ArchiveFormatException("Arşivde içe aktarılabilir görsel bulunamadı")
        }
        val byDirectory = extracted.images.groupBy { parentOf(it.relativePath) }
        val chapters = mutableListOf<ExtractedChapter>()
        byDirectory.forEach { (directory, images) ->
            val metaFile = jsonIn(directory, META_FILE, extracted)
            val translationsFile = jsonIn(directory, TRANSLATIONS_FILE, extracted)
            val meta = metaFile?.let { ArchiveJsonCodec.decodeMeta(it.readBytes()) }
            val translations = translationsFile?.let {
                ArchiveJsonCodec.decodeTranslations(it.readBytes())
            }
            if (meta != null && meta.schemaVersion != 1) {
                throw ArchiveFormatException("Desteklenmeyen .ptz şema sürümü: ${meta.schemaVersion}")
            }

            val warnings = mutableListOf<String>()
            val sortedImages = meta?.pages?.takeIf { it.isNotEmpty() }?.let { metaPages ->
                val byName = images.associateBy { it.file.name }
                val ordered = mutableListOf<ExtractedImage>()
                val seen = mutableSetOf<String>()
                metaPages.forEach { page ->
                    val image = byName[page.file]
                        ?: throw ArchiveFormatException("meta.json sayfası arşivde yok: ${page.file}")
                    if (!seen.add(page.file.lowercase())) {
                        throw ArchiveFormatException("meta.json yinelenen sayfa: ${page.file}")
                    }
                    if (page.sha256.isNotBlank() && !page.sha256.equals(image.sha256, true)) {
                        throw ArchiveFormatException(
                            "Sayfa SHA-256 uyuşmuyor: ${page.file}",
                        )
                    }
                    ordered += image
                }
                images.filterNot { it in ordered }.sortedWith(compareBy(NaturalSortComparator) { it.relativePath })
                    .also { extras ->
                        if (extras.isNotEmpty()) {
                            warnings += "${extras.size} görsel meta.json listesinde yok; sona eklendi."
                        }
                    }.forEach { ordered += it }
                ordered
            } ?: images.sortedWith(compareBy(NaturalSortComparator) { it.relativePath })

            val metaByFile = meta?.pages?.associateBy { it.file }.orEmpty()
            val pages = sortedImages.map { image ->
                val pageMeta = metaByFile[image.file.name]
                ExtractedPage(
                    fileName = image.file.name,
                    file = image.file,
                    relativePath = image.relativePath,
                    format = image.format,
                    sha256 = image.sha256,
                    width = pageMeta?.width ?: 0,
                    height = pageMeta?.height ?: 0,
                )
            }.let { built ->
                if (meta?.pages.isNullOrEmpty()) {
                    built.sortedWith(compareBy(NaturalSortComparator) { it.fileName })
                } else {
                    built.sortedBy { page -> metaByFile[page.fileName]?.index ?: Int.MAX_VALUE }
                }
            }

            if (pages.isEmpty()) return@forEach
            val title = meta?.chapter?.title?.takeIf { it.isNotBlank() }
                ?: directory.substringAfterLast('/').takeIf { it.isNotBlank() }
                ?: fallbackTitle
            val status = validateStatus(
                meta?.chapter?.status,
                hasTranslations = translations?.let(::hasTranslation) ?: false,
                hasAnalysis = !translations?.bubbles.isNullOrEmpty() ||
                    !translations?.stitches.isNullOrEmpty(),
            )
            chapters += ExtractedChapter(
                relativeDir = directory,
                title = title,
                status = status,
                pages = pages,
                meta = meta,
                translations = translations,
                warnings = warnings,
            )
        }
        if (chapters.isEmpty()) {
            throw ArchiveFormatException("Arşivde bölüm oluşturulamadı")
        }
        return chapters.sortedWith(
            compareBy(NaturalSortComparator) { it.relativeDir.ifBlank { it.title } },
        )
    }

    private fun hasTranslation(translations: ArchiveTranslationsDto): Boolean =
        translations.bubbles.any { !it.translatedText.isNullOrBlank() || !it.translateOverride.isNullOrBlank() } ||
            translations.stitches.any { !it.translatedText.isNullOrBlank() }

    private fun validateStatus(
        raw: String?,
        hasTranslations: Boolean,
        hasAnalysis: Boolean,
    ): String {
        val valid = setOf(
            ChapterStatus.RAW,
            ChapterStatus.ANALYZED,
            ChapterStatus.TRANSLATED,
            ChapterStatus.ERROR,
        )
        if (raw in valid) return raw!!
        return when {
            hasTranslations -> ChapterStatus.TRANSLATED
            hasAnalysis -> ChapterStatus.ANALYZED
            else -> ChapterStatus.RAW
        }
    }

    private fun jsonIn(
        directory: String,
        name: String,
        extracted: ExtractedArchive,
    ): File? = extracted.jsonFiles[if (directory.isBlank()) name else "$directory/$name"]

    private fun parentOf(path: String): String =
        path.substringBeforeLast('/', missingDelimiterValue = "")

    private const val META_FILE = "meta.json"
    private const val TRANSLATIONS_FILE = "translations.json"
}
