package com.example.panelceviri.data.archive

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.example.panelceviri.data.files.Hashing
import com.example.panelceviri.data.files.ImageDimensions
import com.example.panelceviri.data.files.LibraryFileStore
import com.example.panelceviri.data.files.PageFileNames
import com.example.panelceviri.data.files.WebtoonRestitcher
import com.example.panelceviri.data.local.ChapterDao
import com.example.panelceviri.data.local.DetectedBubbleDao
import com.example.panelceviri.data.local.FolderDao
import com.example.panelceviri.data.local.PageDao
import com.example.panelceviri.data.local.PageReviewDao
import com.example.panelceviri.data.local.PanelCeviriDatabase
import com.example.panelceviri.data.local.StitchedBubbleDao
import com.example.panelceviri.data.local.entity.ChapterEntity
import com.example.panelceviri.data.local.entity.FolderEntity
import com.example.panelceviri.data.local.entity.PageEntity
import androidx.room.withTransaction
import com.example.panelceviri.domain.library.LibraryNaming
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.SequenceInputStream
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ArchiveImportResult(
    val chapterCount: Int,
    val pageCount: Int,
    val skippedJunk: Int,
    val skippedUnsupported: Int,
    val warnings: List<String>,
)

data class ArchiveImportProgress(
    val stage: String,
    val completed: Int,
    val total: Int,
)

data class ImportedChapter(
    val chapterId: Long,
    val title: String,
    val pageCount: Int,
)

/**
 * `.cbz`/`.ptz` ve SAF görsel klasörü içe aktarma. Tüm sayfalar önce
 * `library/.tmp/import-*` altında hazırlanır; hata/iptalde kütüphanede yarım
 * bölüm kalmaz. Başarılı hazırlıkta dizinler taşınır ve Room kayıtları tek
 * transaction'da yazılır.
 */
@Singleton
class ArchiveImporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: PanelCeviriDatabase,
    private val folderDao: FolderDao,
    private val chapterDao: ChapterDao,
    private val pageDao: PageDao,
    private val bubbleDao: DetectedBubbleDao,
    private val stitchDao: StitchedBubbleDao,
    private val pageReviewDao: PageReviewDao,
    private val fileStore: LibraryFileStore,
    private val renderWarmer: PtzRenderWarmer,
    private val restitcher: WebtoonRestitcher,
) {

    suspend fun importArchive(
        uri: Uri,
        targetFolderId: Long?,
        fallbackName: String,
        onProgress: (ArchiveImportProgress) -> Unit = { },
    ): ArchiveImportResult = withContext(Dispatchers.IO) {
        val displayName = queryDisplayName(uri) ?: fallbackName
        val baseName = displayName.substringBeforeLast('.', displayName).ifBlank { "Arşiv" }
        val tempRoot = createTempRoot()
        try {
            onProgress(ArchiveImportProgress("Arşiv açılıyor", 0, 1))
            val input = context.contentResolver.openInputStream(uri)
                ?: throw ArchiveFormatException("Arşiv okunamadı")
            val extracted = input.use { stream ->
                val header = ByteArray(ZIP_MAGIC_SIZE)
                var read = 0
                while (read < header.size) {
                    val count = stream.read(header, read, header.size - read)
                    if (count <= 0) break
                    read += count
                }
                if (read < header.size || !ArchiveMagic.isZip(header)) {
                    throw ArchiveFormatException(
                        "Seçilen dosya bir .cbz/.ptz (ZIP) arşivi değil.",
                    )
                }
                // Doğrulanan ilk baytlar akışın başına geri eklenir.
                ArchiveExtractor.extract(
                    input = SequenceInputStream(
                        ByteArrayInputStream(header.copyOf(read)),
                        stream,
                    ),
                    destinationRoot = tempRoot,
                    limits = ArchiveLimits.DEFAULT,
                )
            }
            val chapters = ArchiveContentAnalyzer.analyze(extracted, fallbackTitle = baseName)
            val result = commit(
                extracted = extracted,
                chapters = chapters,
                targetFolderId = targetFolderId,
                rootContainerName = baseName,
                onProgress = onProgress,
            )
            warmImportedChapters(result.chapters)
            result.result
        } finally {
            deleteQuietly(tempRoot)
        }
    }

    suspend fun importFolderTree(
        treeUri: Uri,
        targetFolderId: Long?,
        fallbackName: String,
        onProgress: (ArchiveImportProgress) -> Unit = { },
    ): ArchiveImportResult = withContext(Dispatchers.IO) {
        val tempRoot = createTempRoot()
        try {
            onProgress(ArchiveImportProgress("Klasör taranıyor", 0, 1))
            val scan = SafDocumentTree.scan(
                context = context,
                treeUri = treeUri,
                destinationRoot = tempRoot,
                limits = ArchiveLimits.DEFAULT,
            )
            val rootName = scan.rootName.ifBlank { fallbackName }
            val extracted = ExtractedArchive(
                root = tempRoot,
                images = scan.images,
                jsonFiles = emptyMap(),
                skippedJunk = scan.skippedJunk,
                skippedUnsupported = scan.skippedUnsupported,
                entryCount = scan.entryCount,
                directoryPaths = scan.directoryPaths,
            )
            val chapters = ArchiveContentAnalyzer.analyze(extracted, fallbackTitle = rootName)
            val result = commit(
                extracted = extracted,
                chapters = chapters,
                targetFolderId = targetFolderId,
                rootContainerName = rootName,
                onProgress = onProgress,
            )
            warmImportedChapters(result.chapters)
            result.result
        } finally {
            deleteQuietly(tempRoot)
        }
    }

    private data class PreparedPage(
        val sourceRelativePath: String,
        val fileName: String,
        val file: File,
        val width: Int,
        val height: Int,
        val sha256: String,
    )

    private data class PreparedChapter(
        val source: ExtractedChapter,
        val tempDirectory: File,
        val pages: List<PreparedPage>,
    )

    private data class MovedChapter(
        val source: ExtractedChapter,
        val prepared: PreparedChapter,
        val directory: File,
        val folderId: Long,
        val title: String,
    )

    private data class CommitOutcome(
        val result: ArchiveImportResult,
        val chapters: List<ImportedChapter>,
    )

    private suspend fun commit(
        extracted: ExtractedArchive,
        chapters: List<ExtractedChapter>,
        targetFolderId: Long?,
        rootContainerName: String,
        onProgress: (ArchiveImportProgress) -> Unit,
    ): CommitOutcome {
        val prepared = prepareChapters(extracted, chapters).map { item ->
            val dimensions = item.pages.map { it.width to it.height }
            val result = restitcher.restitchDirectory(item.tempDirectory, dimensions)
            if (result == null) {
                item
            } else {
                // SmartStitch sonrası sayfa meta verisi gerçek dilimlerden yeniden okunur.
                val files = item.tempDirectory.listFiles().orEmpty()
                    .filter { it.isFile }
                    .sortedBy { it.name }
                item.copy(
                    pages = files.mapIndexed { index, file ->
                        val bytes = file.readBytes()
                        val (width, height) = ImageDimensions.read(file)
                        PreparedPage(
                            sourceRelativePath = "smart-stitch/${index + 1}",
                            fileName = file.name,
                            file = file,
                            width = width,
                            height = height,
                            sha256 = Hashing.sha256(bytes),
                        )
                    },
                )
            }
        }
        val createdFolders = mutableListOf<CreatedFolder>()
        val movedChapters = mutableListOf<MovedChapter>()
        try {
            onProgress(ArchiveImportProgress("Klasörler hazırlanıyor", prepared.size, prepared.size))
            val folderIds = prepareFolderPaths(
                chapters = chapters,
                targetFolderId = targetFolderId,
                rootContainerName = rootContainerName,
                directoryPaths = extracted.directoryPaths,
                createdFolders = createdFolders,
            )

            var completed = 0
            val allFoldersAfterFolders = folderDao.getAllOnce().associateBy { it.id }
            fun resolveFolderDirectory(folderId: Long?): File {
                if (folderId == null) return fileStore.rootDirectory
                val folder = allFoldersAfterFolders[folderId] ?: return fileStore.rootDirectory
                return File(resolveFolderDirectory(folder.parentId), folder.name)
            }
            prepared.forEach { item ->
                val folderId = folderIds[item.source] ?: targetFolderId
                    ?: throw IOException("Bölüm için hedef klasör bulunamadı")
                val parentDirectory = resolveFolderDirectory(folderId)
                val chapterTitle = item.source.title.ifBlank { "Bölüm" }
                val existingTitles = chapterDao.getByFolder(folderId).mapTo(mutableSetOf()) { it.title }
                val finalName = LibraryNaming.uniqueName(
                    LibraryNaming.sanitizeName(chapterTitle).ifBlank { "Bölüm" },
                ) { candidate ->
                    candidate in existingTitles || File(parentDirectory, candidate).exists()
                }
                val targetDirectory = File(parentDirectory, finalName)
                moveDirectory(item.tempDirectory, targetDirectory)
                movedChapters += MovedChapter(
                    source = item.source,
                    prepared = item,
                    directory = targetDirectory,
                    folderId = folderId,
                    title = targetDirectory.name,
                )
                completed++
                onProgress(ArchiveImportProgress("Bölümler taşınıyor", completed, prepared.size))
            }

            val imported = mutableListOf<ImportedChapter>()
            var pageCount = 0
            val warnings = mutableListOf<String>()
            database.withTransaction {
                movedChapters.forEach { moved ->
                    val chapterEntity = ChapterEntity(
                        folderId = moved.folderId,
                        title = moved.title,
                        pageCount = moved.prepared.pages.size,
                        status = moved.source.status,
                        createdAt = System.currentTimeMillis(),
                    )
                    val chapterId = chapterDao.insert(chapterEntity)
                    val pagePaths = mutableMapOf<String, String>()
                    val pages = moved.prepared.pages.mapIndexed { index, page ->
                        val finalFile = File(moved.directory, page.fileName)
                        pagePaths[page.sourceRelativePath] = finalFile.absolutePath
                        PageEntity(
                            chapterId = chapterId,
                            index = index + 1,
                            originalPath = finalFile.absolutePath,
                            width = page.width,
                            height = page.height,
                            hash = page.sha256,
                        )
                    }
                    pageDao.insertAll(pages)
                    val restored = PtzEntityMapper.map(
                        chapterId = chapterId,
                        chapter = moved.source,
                        pagePaths = pagePaths,
                    )
                    warnings += restored.warnings
                    if (restored.bubbles.isNotEmpty()) bubbleDao.insertAll(restored.bubbles)
                    restored.stitches.forEach { stitchDao.upsert(it) }
                    restored.reviews.forEach { pageReviewDao.upsert(it) }
                    imported += ImportedChapter(
                        chapterId = chapterId,
                        title = moved.title,
                        pageCount = pages.size,
                    )
                    pageCount += pages.size
                }
            }
            onProgress(ArchiveImportProgress("Tamamlandı", prepared.size, prepared.size))
            return CommitOutcome(
                result = ArchiveImportResult(
                    chapterCount = imported.size,
                    pageCount = pageCount,
                    skippedJunk = extracted.skippedJunk,
                    skippedUnsupported = extracted.skippedUnsupported,
                    warnings = warnings.distinct(),
                ),
                chapters = imported,
            )
        } catch (throwable: Throwable) {
            movedChapters.forEach { deleteQuietly(it.directory) }
            createdFolders.asReversed().forEach { created ->
                deleteQuietly(created.directory)
                runCatching { folderDao.deleteById(created.id) }
            }
            throw throwable
        } finally {
            prepared.forEach { deleteQuietly(it.tempDirectory) }
        }
    }

    private data class CreatedFolder(
        val id: Long,
        val directory: File,
    )

    private suspend fun prepareFolderPaths(
        chapters: List<ExtractedChapter>,
        targetFolderId: Long?,
        rootContainerName: String,
        directoryPaths: List<String>,
        createdFolders: MutableList<CreatedFolder>,
    ): Map<ExtractedChapter, Long> {
        val allFolders = folderDao.getAllOnce().toMutableList()
        val byId = allFolders.associateBy { it.id }.toMutableMap()

        fun folderDirectory(folderId: Long?): File {
            if (folderId == null) return fileStore.rootDirectory
            val folder = byId[folderId] ?: return fileStore.rootDirectory
            return File(folderDirectory(folder.parentId), folder.name)
        }

        fun siblings(parentId: Long?): MutableSet<String> = allFolders
            .filter { it.parentId == parentId }
            .mapTo(mutableSetOf()) { it.name }

        suspend fun ensurePath(parentId: Long?, segments: List<String>): Long? {
            var currentId = parentId
            segments.forEach { raw ->
                val safe = LibraryNaming.sanitizeName(raw).ifBlank { "Klasör" }
                val existing = allFolders.firstOrNull {
                    it.parentId == currentId && it.name.equals(safe, ignoreCase = true)
                }
                if (existing != null) {
                    currentId = existing.id
                } else {
                    val parentDirectory = folderDirectory(currentId)
                    val directory = fileStore.createDirectory(
                        parent = parentDirectory,
                        desiredName = safe,
                        reservedNames = siblings(currentId),
                    )
                    val entity = FolderEntity(
                        parentId = currentId,
                        name = directory.name,
                        createdAt = System.currentTimeMillis(),
                    )
                    val id = try {
                        folderDao.insert(entity)
                    } catch (throwable: Throwable) {
                        deleteQuietly(directory)
                        throw throwable
                    }
                    val inserted = entity.copy(id = id)
                    allFolders += inserted
                    byId[id] = inserted
                    createdFolders += CreatedFolder(id = id, directory = directory)
                    currentId = id
                }
            }
            return currentId
        }

        val result = mutableMapOf<ExtractedChapter, Long>()
        val chapterDirectories = chapters
            .map { it.relativeDir }
            .filter { it.isNotBlank() }
            .toSet()

        chapters.forEach { chapter ->
            val rawSegments = chapter.relativeDir.split('/').filter { it.isNotBlank() }
            // ZIP'te son dizin bölümün kendisidir; üstündeki dizinler kütüphane klasörleridir.
            val parentSegments = if (rawSegments.size >= 2) rawSegments.dropLast(1) else emptyList()
            val parentId = if (parentSegments.isEmpty()) {
                targetFolderId ?: ensurePath(null, listOf(rootContainerName))
            } else {
                ensurePath(targetFolderId, parentSegments)
            }
            // Kök hedefte bölüm sahipsiz kalmasın: en az bir klasör açılır.
            result[chapter] = parentId
                ?: ensurePath(null, listOf(rootContainerName))
                ?: throw IOException("Bölüm için hedef klasör oluşturulamadı")
        }

        // Bölüm dizinleri dışındaki boş klasörleri de koru.
        directoryPaths
            .filterNot { it in chapterDirectories }
            .forEach { path ->
                val segments = path.split('/').filter { it.isNotBlank() }
                if (segments.isNotEmpty()) ensurePath(targetFolderId, segments)
            }
        return result
    }

    private suspend fun prepareChapters(
        extracted: ExtractedArchive,
        chapters: List<ExtractedChapter>,
    ): List<PreparedChapter> {
        val prepared = mutableListOf<PreparedChapter>()
        chapters.forEach { chapter ->
            val tempDirectory = File(extracted.root, "chapter-${UUID.randomUUID()}").apply {
                if (!mkdirs() && !isDirectory) throw IOException("Geçici bölüm klasörü oluşturulamadı")
            }
            val pages = chapter.pages.mapIndexed { index, page ->
                val fileName = PageFileNames.fileName(index + 1, chapter.pages.size, page.format.extension)
                val target = File(tempDirectory, fileName)
                page.file.copyTo(target, overwrite = true)
                val (width, height) = ImageDimensions.read(target)
                PreparedPage(
                    sourceRelativePath = page.relativePath,
                    fileName = fileName,
                    file = target,
                    width = if (width > 0) width else page.width,
                    height = if (height > 0) height else page.height,
                    sha256 = page.sha256,
                )
            }
            prepared += PreparedChapter(
                source = chapter,
                tempDirectory = tempDirectory,
                pages = pages,
            )
        }
        return prepared
    }

    private suspend fun warmImportedChapters(chapters: List<ImportedChapter>) {
        chapters.forEach { chapter ->
            runCatching { renderWarmer.warm(chapter.chapterId, maxPageIndex = 1) }
        }
    }

    private fun createTempRoot(): File {
        val tempRoot = File(fileStore.rootDirectory, ".tmp")
        if (!tempRoot.isDirectory && !tempRoot.mkdirs() && !tempRoot.isDirectory) {
            throw IOException("Geçici arşiv klasörü oluşturulamadı")
        }
        // Önceki yarıda kalmış içe aktarma artıklarını temizle.
        tempRoot.listFiles()
            ?.filter { it.isDirectory && it.name.startsWith("import-") }
            ?.forEach { deleteQuietly(it) }
        return File(tempRoot, "import-${UUID.randomUUID()}").apply {
            if (!mkdirs() && !isDirectory) throw IOException("Geçici arşiv klasörü oluşturulamadı")
        }
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0) cursor.getString(index) else null
        }
    }.getOrNull()

    private fun moveDirectory(source: File, target: File) {
        if (source.absolutePath == target.absolutePath) return
        if (source.renameTo(target)) return
        if (!target.mkdirs() && !target.isDirectory) {
            throw IOException("Bölüm klasörü oluşturulamadı: ${target.absolutePath}")
        }
        source.copyRecursively(target, overwrite = true)
        source.deleteRecursively()
        if (source.exists()) throw IOException("Geçici bölüm klasörü silinemedi")
    }
}

private const val ZIP_MAGIC_SIZE = 4
