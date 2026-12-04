package com.example.panelceviri.domain.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryNamingTest {

    @Test
    fun `sanitizeName removes forbidden characters`() {
        assertEquals("abcd", LibraryNaming.sanitizeName("a/b:c*?\"<>|d"))
        assertEquals("ac", LibraryNaming.sanitizeName("a\\c"))
    }

    @Test
    fun `sanitizeName trims whitespace and trailing dots`() {
        assertEquals("Seri", LibraryNaming.sanitizeName("  Seri ...  "))
        assertTrue(LibraryNaming.sanitizeName("??? \t ").isEmpty())
    }

    @Test
    fun `uniqueName uses next free suffix`() {
        val taken = setOf("Seri", "Seri (2)")
        assertEquals("Seri (3)", LibraryNaming.uniqueName("Seri") { it in taken })
        assertEquals("Diğer", LibraryNaming.uniqueName("Diğer") { it in taken })
    }

    @Test
    fun `tree prevents moving folder under its descendant`() {
        val folders = listOf(
            folder(1, null, "Ana"),
            folder(2, 1, "Seri"),
            folder(3, 2, "Alt"),
        )
        assertTrue(LibraryTree.canMove(folders, 2, null))
        assertTrue(!LibraryTree.canMove(folders, 1, 2))
        assertTrue(!LibraryTree.canMove(folders, 1, 3))
        assertTrue(!LibraryTree.canMove(folders, 2, 2))
    }

    private fun folder(id: Long, parentId: Long?, name: String) =
        com.example.panelceviri.domain.model.Folder(
            id = id,
            parentId = parentId,
            name = name,
            createdAt = 0,
        )
}
