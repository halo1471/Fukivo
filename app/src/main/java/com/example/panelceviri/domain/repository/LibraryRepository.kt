package com.example.panelceviri.domain.repository

import com.example.panelceviri.domain.model.Chapter
import com.example.panelceviri.domain.model.Folder
import kotlinx.coroutines.flow.Flow

/**
 * Kütüphane klasörleri ve bölümleri için veri erişim sözleşmesi.
 */
interface LibraryRepository {

    fun observeFolders(parentId: Long?): Flow<List<Folder>>

    fun observeAllFolders(): Flow<List<Folder>>

    fun observeChapters(folderId: Long): Flow<List<Chapter>>

    suspend fun getFolder(folderId: Long): Folder?

    suspend fun createFolder(parentId: Long?, name: String): Folder

    /**
     * Klasörü diskte ve veritabanında yeniden adlandırır. İsim çakışırsa "(2)" gibi ek alır.
     */
    suspend fun renameFolder(folderId: Long, newName: String): Folder

    /**
     * Klasörleri fiziksel olarak taşır. Kendi altına taşıma [IllegalArgumentException] ile engellenir.
     */
    suspend fun moveFolders(folderIds: Set<Long>, targetParentId: Long?)

    /**
     * Klasörleri içerikleriyle birlikte diskten ve veritabanından siler.
     */
    suspend fun deleteFolders(folderIds: Set<Long>)
}
