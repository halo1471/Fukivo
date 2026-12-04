package com.example.panelceviri.data.repository

import com.example.panelceviri.data.files.LibraryFileStore
import com.example.panelceviri.data.local.ChapterDao
import com.example.panelceviri.data.local.FolderDao
import com.example.panelceviri.data.local.entity.ChapterEntity
import com.example.panelceviri.data.local.entity.FolderEntity
import com.example.panelceviri.domain.library.InvalidMoveException
import com.example.panelceviri.domain.library.LibraryNaming
import com.example.panelceviri.domain.library.LibraryTree
import com.example.panelceviri.domain.model.Chapter
import com.example.panelceviri.domain.model.Folder
import com.example.panelceviri.domain.repository.LibraryRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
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
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
) : LibraryRepository {

    override fun observeFolders(parentId: Long?): Flow<List<Folder>> =
        folderDao.observeChildren(parentId).map { folders -> folders.map { it.toDomain() } }

    override fun observeAllFolders(): Flow<List<Folder>> =
        folderDao.observeAll().map { folders -> folders.map { it.toDomain() } }

    override fun observeChapters(folderId: Long): Flow<List<Chapter>> =
        chapterDao.observeByFolder(folderId).map { chapters -> chapters.map { it.toDomain() } }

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
    )
}
