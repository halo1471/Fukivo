package com.example.panelceviri.data.files

import com.example.panelceviri.domain.library.LibraryNaming
import java.io.File
import java.io.IOException

/**
 * `filesDir/library` altındaki klasör ve bölüm dizinlerini yönetir.
 *
 * Yapı:
 * `library/<üst klasör>/<alt klasör>/.../<bölüm>/`
 */
class LibraryFileStore(
    val rootDirectory: File,
) {

    fun directoryFor(folderNames: List<String>): File =
        folderNames.fold(rootDirectory) { current, name -> File(current, name) }

    /**
     * Bölüm dosyalarının tutulacağı dizini döndürür (oluşturmaz).
     * Yol: `library/<klasör zinciri>/<bölüm başlığı>`.
     */
    fun chapterDirectory(folderNames: List<String>, chapterTitle: String): File {
        val safeTitle = LibraryNaming.sanitizeName(chapterTitle)
        require(safeTitle.isNotBlank()) { "Bölüm adı boş olamaz" }
        return File(directoryFor(folderNames), safeTitle)
    }

    fun createDirectory(
        parent: File,
        desiredName: String,
        reservedNames: Set<String> = emptySet(),
    ): File {
        ensureDirectory(parent)
        val name = uniqueChildName(parent, desiredName, reservedNames, exceptName = null)
        val directory = File(parent, name)
        ensureDirectory(directory)
        return directory
    }

    /**
     * [source] dizinini aynı üst dizin içinde yeniden adlandırır.
     * Çakışma varsa "(2)", "(3)" gibi bir ek kullanılır.
     */
    fun renameDirectory(
        source: File,
        desiredName: String,
        reservedNames: Set<String> = emptySet(),
    ): File {
        val parent = source.parentFile
            ?: throw IOException("Klasörün üst dizini bulunamadı: ${source.absolutePath}")
        ensureDirectory(parent)

        val name = uniqueChildName(parent, desiredName, reservedNames, exceptName = source.name)
        val target = File(parent, name)
        if (source.absolutePath == target.absolutePath) {
            ensureDirectory(source)
            return source
        }

        if (!source.exists()) {
            ensureDirectory(target)
            return target
        }
        if (!source.renameTo(target)) {
            throw IOException("Klasör yeniden adlandırılamadı: ${source.absolutePath}")
        }
        return target
    }

    /**
     * [source] dizinini [targetParent] altına taşır. Hedefte aynı ad varsa numaralandırır.
     */
    fun moveDirectory(
        source: File,
        targetParent: File,
        desiredName: String,
        reservedNames: Set<String> = emptySet(),
    ): File {
        ensureDirectory(targetParent)

        val sameParent = source.parentFile?.absolutePath == targetParent.absolutePath
        val name = uniqueChildName(
            parent = targetParent,
            desiredName = desiredName,
            reservedNames = reservedNames,
            exceptName = if (sameParent) source.name else null,
        )
        val target = File(targetParent, name)
        if (source.absolutePath == target.absolutePath) return source

        if (!source.exists()) {
            ensureDirectory(target)
            return target
        }
        if (!source.renameTo(target)) {
            throw IOException("Klasör taşınamadı: ${source.absolutePath} -> ${target.absolutePath}")
        }
        return target
    }

    fun deleteDirectory(directory: File) {
        if (!directory.exists()) return
        directory.deleteRecursively()
        if (directory.exists()) {
            throw IOException("Klasör silinemedi: ${directory.absolutePath}")
        }
    }

    private fun uniqueChildName(
        parent: File,
        desiredName: String,
        reservedNames: Set<String>,
        exceptName: String?,
    ): String = LibraryNaming.uniqueName(desiredName) { candidate ->
        candidate != exceptName &&
            (candidate in reservedNames || File(parent, candidate).exists())
    }

    private fun ensureDirectory(directory: File) {
        if (directory.isDirectory) return
        if (!directory.mkdirs() && !directory.isDirectory) {
            throw IOException("Klasör oluşturulamadı: ${directory.absolutePath}")
        }
    }
}
