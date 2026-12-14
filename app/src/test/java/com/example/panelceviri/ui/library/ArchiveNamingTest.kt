package com.example.panelceviri.ui.library

import com.example.panelceviri.data.archive.ArchiveExportSelection
import com.example.panelceviri.data.archive.ArchiveFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArchiveNamingTest {

    @Test
    fun `ptz export name ends with ptz and never with zip`() {
        val pending = PendingArchiveExport(
            target = ArchiveExportTarget(
                selection = ArchiveExportSelection.Chapters(listOf(1L)),
                suggestedBaseName = "Bölüm 12",
            ),
            format = ArchiveFormat.PTZ,
        )
        assertEquals("Bölüm 12.ptz", pending.fileName)
        assertFalse(pending.fileName.endsWith(".zip"))
        assertFalse(pending.fileName.endsWith(".ptz.zip"))
    }

    @Test
    fun `cbz export name ends with cbz`() {
        val pending = PendingArchiveExport(
            target = ArchiveExportTarget(
                selection = ArchiveExportSelection.FolderTree(3L),
                suggestedBaseName = "Seri",
            ),
            format = ArchiveFormat.CBZ,
        )
        assertEquals("Seri.cbz", pending.fileName)
    }

    @Test
    fun `unsafe characters are removed from archive name`() {
        val pending = PendingArchiveExport(
            target = ArchiveExportTarget(
                selection = ArchiveExportSelection.Chapters(listOf(1L)),
                suggestedBaseName = "a/b:c*?\"",
            ),
            format = ArchiveFormat.CBZ,
        )
        assertFalse(pending.fileName.contains('/'))
        assertFalse(pending.fileName.contains(':'))
        assertTrue(pending.fileName.endsWith(".cbz"))
    }
}
