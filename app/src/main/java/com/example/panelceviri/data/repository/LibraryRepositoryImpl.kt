package com.example.panelceviri.data.repository

import com.example.panelceviri.data.files.LibraryFileStore
import com.example.panelceviri.data.local.ChapterDao
import com.example.panelceviri.data.local.FolderDao
import com.example.panelceviri.data.local.PageDao
import com.example.panelceviri.data.local.entity.ChapterEntity
import com.example.panelceviri.data.local.entity.FolderEntity
import com.example.panelceviri.domain.library.InvalidMoveException
import com.example.panelceviri.domain.library.LibraryNaming
import com.example.panelceviri.domain.library.LibraryTree
import com.example.panelceviri.domain.model.Chapter
import com.example.panelceviri.domain.model.Folder
import com.example.panelceviri.domain.repository.ChapterCover
import com.example.panelceviri.domain.repository.LibraryRepository
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * Room kayıtları ile `filesDir/library` altındaki fiziksel dizinleri birlikte yönetir.
 * Tüm dosya işlemleri IO dispatcher üzerinde çalışır.
 */
class LibraryRepositoryImpl(
    private val folderDao: FolderDao,
    private val chapterDao: ChapterDao,
    private val fileStore: LibraryFileStore,
    private val pageDao: PageDao? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
) : LibraryRepository {

    override fun observeFolders(parentId: Long?): Flow<List<Folder>> =
        folderDao.observeChildren(parentId).map { folders -> folders.map { it.toDomain() } }

    override fun observeAllFolders(): Flow<List<Folder>> =
        folderDao.observeAll().map { folders -> folders.map { it.toDomain() } }

    override fun observeChapters(folderId: Long): Flow<List<Chapter>> =
        chapterDao.observeByFolder(folderId).map { chapters -> chapters.map { it.toDomain() } }

    override fun observeChapterCovers(): Flow<List<ChapterCover>> =
        pageDao?.observeFirstPageCovers()?.map { covers ->
            covers.map { cover ->
                ChapterCover(
                    chapterId = cover.chapterId,
                    folderId = cover.folderId,
                    path = cover.originalPath,
                )
            }
        } ?: flowOf(emptyList())

    override fun observeDownloadedChapters(mangaUrl: String): Flow<List<Chapter>> =
        chapterDao.observeByMangaUrl(mangaUrl).map { chapters -> chapters.map { it.toDomain() } }

    override suspend fun getFolder(folderId: Long): Folder? = withContext(ioDispatcher) {
        folderDao.getById(folderId)?.toDomain()
    }

    override suspend fun getFolderPathNames(folderId: Long?): List<String> =
        withContext(ioDispatcher) {
            if (folderId == null) emptyList() else chainNames(foldersById(), folderId)
        }

    override suspend fun findChapterBySourceUrl(sourceUrl: String): Chapter? =
        withContext(ioDispatcher) {
            if (sourceUrl.isBlank()) {
                null
            } else {
                chapterDao.getBySourceUrl(sourceUrl)?.toDomain()
            }
        }

    override suspend fun ensureRootFolder(name: String): Folder = withContext(ioDispatcher) {
        val safeName = validName(name)
        folderDao.getRootByName(safeName)?.toDomain() ?: createFolder(parentId = null, name = safeName)
    }

    override suspend fun createFolder(parentId: Long?, name: String): Folder =
        withContext(ioDispatcher) {
            val all = foldersById()
            require(parentId == null || parentId in all) { "Üst klasör bulunamadı" }
            val safeName = validName(name)

            val parentDirectory = fileStore.directoryFor(chainNames(all, parentId))
            val reservedNames = siblingNames(all, parentId, exceptId = null)
            val directory = fileStore.createDirectory(parentDirectory, safeName, reservedNames)

            val entity = FolderEntity(
                parentId = parentId,
                name = directory.name,
                createdAt = now(),
            )
            val id = try {
                folderDao.insert(entity)
            } catch (throwable: Throwable) {
                directory.deleteRecursively()
                throw throwable
            }
            entity.copy(id = id).toDomain()
        }

    override suspend fun renameFolder(folderId: Long, newName: String): Folder =
        withContext(ioDispatcher) {
            val all = foldersById()
            val folder = all[folderId] ?: throw IllegalArgumentException("Klasör bulunamadı")
            val safeName = validName(newName)

            val oldDirectory = fileStore.directoryFor(chainNames(all, folderId))
            val sourceExisted = oldDirectory.exists()
            val newDirectory = fileStore.renameDirectory(
                source = oldDirectory,
                desiredName = safeName,
                reservedNames = siblingNames(all, folder.parentId, exceptId = folder.id),
            )

            val updated = folder.copy(name = newDirectory.name)
            try {
                folderDao.update(updated)
            } catch (throwable: Throwable) {
                if (sourceExisted) {
                    newDirectory.renameTo(oldDirectory)
                } else {
                    newDirectory.deleteRecursively()
                }
                throw throwable
            }
            updated.toDomain()
        }

    override suspend fun moveFolders(folderIds: Set<Long>, targetParentId: Long?) =
        withContext(ioDispatcher) {
            if (folderIds.isEmpty()) return@withContext

            val all = foldersById()
            if (targetParentId != null && targetParentId !in all) {
                throw IllegalArgumentException("Hedef klasör bulunamadı")
            }
            if (targetParentId != null && targetParentId in folderIds) {
                throw InvalidMoveException()
            }

            val domainFolders = all.values.map { it.toDomain() }
            folderIds.forEach { folderId ->
                require(folderId in all) { "Klasör bulunamadı" }
                if (!LibraryTree.canMove(domainFolders, folderId, targetParentId)) {
                    throw InvalidMoveException()
                }
            }

            folderIds.forEach { folderId ->
                val currentFolders = foldersById()
                val folder = currentFolders[folderId] ?: return@forEach
                if (folder.parentId == targetParentId) return@forEach

                val sourceDirectory = fileStore.directoryFor(chainNames(currentFolders, folderId))
                val sourceExisted = sourceDirectory.exists()
                val targetDirectory = fileStore.directoryFor(
                    chainNames(currentFolders, targetParentId),
                )
                val destination = fileStore.moveDirectory(
                    source = sourceDirectory,
                    targetParent = targetDirectory,
                    desiredName = folder.name,
                    reservedNames = siblingNames(
                        currentFolders,
                        targetParentId,
                        exceptId = folder.id,
                    ),
                )

                val updated = folder.copy(
                    parentId = targetParentId,
                    name = destination.name,
                )
                try {
                    folderDao.update(updated)
                } catch (throwable: Throwable) {
                    if (sourceExisted) {
                        destination.renameTo(sourceDirectory)
                    } else {
                        destination.deleteRecursively()
                    }
                    throw throwable
                }
            }
        }

    override suspend fun deleteFolders(folderIds: Set<Long>) = withContext(ioDispatcher) {
        if (folderIds.isEmpty()) return@withContext

        val all = foldersById()
        val selected = folderIds.filterTo(mutableSetOf()) { it in all }
        if (selected.isEmpty()) return@withContext

        // Bir üst klasör seçiliyse alt klasörü ayrıca silmeye gerek yok.
        val roots = selected.filterNot { hasSelectedAncestor(it, selected, all) }
        roots.forEach { folderId ->
            val folder = all[folderId] ?: return@forEach
            val directory = fileStore.directoryFor(chainNames(all, folderId))
            fileStore.deleteDirectory(directory)
            folderDao.deleteById(folder.id)
        }
    }

    override suspend fun renameChapter(chapterId: Long, newName: String): Chapter =
        withContext(ioDispatcher) {
            val chapter = chapterDao.getById(chapterId)
                ?: throw IllegalArgumentException("Bölüm bulunamadı")
            val safeName = validName(newName)

            val all = foldersById()
            val oldDirectory = fileStore.chapterDirectory(
                chainNames(all, chapter.folderId),
                chapter.title,
            )
            val sourceExisted = oldDirectory.exists()
            val reservedNames = chapterDao.getByFolder(chapter.folderId)
                .filter { it.id != chapterId }
                .mapTo(mutableSetOf()) { it.title }

            val newDirectory = fileStore.renameDirectory(
                source = oldDirectory,
                desiredName = safeName,
                reservedNames = reservedNames,
            )

            val updated = chapter.copy(title = newDirectory.name)
            try {
                chapterDao.update(updated)
            } catch (throwable: Throwable) {
                if (sourceExisted) {
                    newDirectory.renameTo(oldDirectory)
                } else {
                    newDirectory.deleteRecursively()
                }
                throw throwable
            }

            recomputePagePaths(chapterId, newDirectory)
            updated.toDomain()
        }

    override suspend fun deleteChapter(chapterId: Long) = withContext(ioDispatcher) {
        deleteChapterInternal(chapterId)
    }

    override suspend fun deleteChapters(chapterIds: Set<Long>) = withContext(ioDispatcher) {
        chapterIds.forEach { chapterId -> deleteChapterInternal(chapterId) }
    }

    private suspend fun deleteChapterInternal(chapterId: Long) {
        val chapter = chapterDao.getById(chapterId) ?: return
        val all = foldersById()
        val directory = fileStore.chapterDirectory(chainNames(all, chapter.folderId), chapter.title)
        if (directory.exists()) {
            fileStore.deleteDirectory(directory)
        }
        pageDao?.deleteByChapter(chapterId)
        chapterDao.deleteById(chapterId)
    }

    override suspend fun moveChapters(chapterIds: Set<Long>, targetParentId: Long?) =
        withContext(ioDispatcher) {
            if (chapterIds.isEmpty() || targetParentId == null) return@withContext

            val all = foldersById()
            if (targetParentId !in all) {
                throw IllegalArgumentException("Hedef klasör bulunamadı")
            }

            val targetDirectory = fileStore.directoryFor(chainNames(all, targetParentId))

            chapterIds.forEach { chapterId ->
                val currentFolders = foldersById()
                val chapter = chapterDao.getById(chapterId) ?: return@forEach
                if (chapter.folderId == targetParentId) return@forEach

                val sourceDirectory = fileStore.chapterDirectory(
                    chainNames(currentFolders, chapter.folderId),
                    chapter.title,
                )
                val sourceExisted = sourceDirectory.exists()
                val reservedNames = chapterDao.getByFolder(targetParentId)
                    .filter { it.id != chapterId }
                    .mapTo(mutableSetOf()) { it.title }

                val destination = fileStore.moveDirectory(
                    source = sourceDirectory,
                    targetParent = targetDirectory,
                    desiredName = chapter.title,
                    reservedNames = reservedNames,
                )

                val updated = chapter.copy(
                    folderId = targetParentId,
                    title = destination.name,
                )
                try {
                    chapterDao.update(updated)
                } catch (throwable: Throwable) {
                    if (sourceExisted) {
                        destination.renameTo(sourceDirectory)
                    } else {
                        destination.deleteRecursively()
                    }
                    throw throwable
                }

                recomputePagePaths(chapterId, destination)
            }
        }

    private suspend fun recomputePagePaths(chapterId: Long, chapterDirectory: File) {
        val pages = pageDao?.getByChapter(chapterId).orEmpty()
        pages.forEach { page ->
            val fileName = File(page.originalPath).name
            val newPath = File(chapterDirectory, fileName).absolutePath
            if (newPath != page.originalPath) {
                pageDao?.update(page.copy(originalPath = newPath))
            }
        }
    }

    private suspend fun foldersById(): Map<Long, FolderEntity> =
        folderDao.getAllOnce().associateBy { it.id }

    private fun siblingNames(
        all: Map<Long, FolderEntity>,
        parentId: Long?,
        exceptId: Long?,
    ): Set<String> = all.values
        .asSequence()
        .filter { it.parentId == parentId && it.id != exceptId }
        .mapTo(mutableSetOf()) { it.name }

    private fun chainNames(all: Map<Long, FolderEntity>, folderId: Long?): List<String> {
        val names = ArrayDeque<String>()
        val visited = mutableSetOf<Long>()
        var currentId = folderId
        while (currentId != null) {
            if (!visited.add(currentId)) break
            val folder = all[currentId] ?: break
            names.addFirst(folder.name)
            currentId = folder.parentId
        }
        return names.toList()
    }

    private fun hasSelectedAncestor(
        folderId: Long,
        selected: Set<Long>,
        all: Map<Long, FolderEntity>,
    ): Boolean {
        val visited = mutableSetOf<Long>()
        var parentId = all[folderId]?.parentId
        while (parentId != null) {
            if (parentId in selected) return true
            if (!visited.add(parentId)) break
            parentId = all[parentId]?.parentId
        }
        return false
    }

    private fun validName(rawName: String): String {
        val safeName = LibraryNaming.sanitizeName(rawName)
        require(safeName.isNotBlank()) { "Klasör adı boş olamaz" }
        return safeName
    }

    private fun FolderEntity.toDomain(): Folder = Folder(
        id = id,
        parentId = parentId,
        name = name,
        createdAt = createdAt,
    )

    private fun ChapterEntity.toDomain(): Chapter = Chapter(
        id = id,
        folderId = folderId,
        title = title,
        sourceUrl = sourceUrl,
        pageCount = pageCount,
        status = status,
        createdAt = createdAt,
        sourceId = sourceId,
        mangaUrl = mangaUrl,
        chapterUrl = chapterUrl,
    )
}
