package com.example.panelceviri.domain.library

import com.example.panelceviri.domain.model.Folder

/**
 * Klasör ağacı üzerinde saf hesaplamalar. UI ve veri katmanı aynı kuralları kullanır.
 */
object LibraryTree {

    fun children(folders: List<Folder>, parentId: Long?): List<Folder> =
        folders
            .filter { it.parentId == parentId }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })

    /**
     * Kökten [folderId] klasörüne kadar olan zinciri döndürür. Klasör yoksa boş liste döner.
     */
    fun breadcrumb(folders: List<Folder>, folderId: Long?): List<Folder> {
        if (folderId == null) return emptyList()
        val byId = folders.associateBy { it.id }
        val chain = mutableListOf<Folder>()
        val visited = mutableSetOf<Long>()
        var current = byId[folderId]
        while (current != null && visited.add(current.id)) {
            chain.add(current)
            current = current.parentId?.let(byId::get)
        }
        return chain.asReversed()
    }

    /**
     * [folderId] klasörünün altındaki tüm klasörlerin kimlikleri (kendisi hariç).
     */
    fun descendantIds(folders: List<Folder>, folderId: Long): Set<Long> {
        val childrenByParent = folders.groupBy { it.parentId }
        val result = mutableSetOf<Long>()
        val queue = ArrayDeque<Long>()
        queue.add(folderId)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            childrenByParent[current].orEmpty().forEach { child ->
                if (result.add(child.id)) queue.add(child.id)
            }
        }
        return result
    }

    /**
     * [folderId] klasörü [targetParentId] altına taşınabilir mi?
     * Kendisi veya kendi altındaki bir klasör hedef olamaz.
     */
    fun canMove(folders: List<Folder>, folderId: Long, targetParentId: Long?): Boolean {
        if (targetParentId == null) return true
        if (targetParentId == folderId) return false
        val byId = folders.associateBy { it.id }
        if (targetParentId !in byId) return false
        return targetParentId !in descendantIds(folders, folderId)
    }

    /**
     * Taşıma diyaloğunda ağacı kökten başlayarak sıralı biçimde düzleştirir.
     */
    fun flatten(folders: List<Folder>): List<Pair<Folder, Int>> {
        val childrenByParent = folders.groupBy { it.parentId }
        val result = mutableListOf<Pair<Folder, Int>>()
        val visited = mutableSetOf<Long>()

        fun visit(parentId: Long?, depth: Int) {
            childrenByParent[parentId].orEmpty()
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
                .forEach { folder ->
                    if (visited.add(folder.id)) {
                        result.add(folder to depth)
                        visit(folder.id, depth + 1)
                    }
                }
        }

        visit(null, 1)
        // Bozuk/erişilemeyen ebeveyn kayıtları da görünür kalsın.
        folders.filterNot { it.id in visited }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
            .forEach { result.add(it to 1) }
        return result
    }

    fun depth(folders: List<Folder>, folderId: Long): Int =
        breadcrumb(folders, folderId).size
}
