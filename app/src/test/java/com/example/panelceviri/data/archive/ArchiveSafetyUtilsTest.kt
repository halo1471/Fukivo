package com.example.panelceviri.data.archive

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ArchiveSafetyUtilsTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun `natural sort numeric pages`() {
        val sorted = listOf("10.jpg", "2.jpg", "1.jpg").sortedWith(NaturalSortComparator)
        assertEquals(listOf("1.jpg", "2.jpg", "10.jpg"), sorted)
    }

    @Test
    fun `natural sort zero padded pages`() {
        val sorted = listOf("10.png", "2.png", "01.png").sortedWith(NaturalSortComparator)
        assertEquals(listOf("01.png", "2.png", "10.png"), sorted)
    }

    @Test
    fun `natural sort chapter numbers`() {
        assertTrue(NaturalSortComparator.compare("ch2", "ch10") < 0)
        assertTrue(NaturalSortComparator.compare("ch10", "ch2") > 0)
    }

    @Test
    fun `natural sort is stable for identical values`() {
        assertEquals(0, NaturalSortComparator.compare("sayfa-01.png", "sayfa-01.png"))
    }

    @Test
    fun `junk filter rejects archive helpers`() {
        assertTrue(ArchiveJunkFilter.isJunk("__MACOSX/._001.png"))
        assertTrue(ArchiveJunkFilter.isJunk("bolum/.DS_Store"))
        assertTrue(ArchiveJunkFilter.isJunk("bolum/Thumbs.db"))
        assertTrue(ArchiveJunkFilter.isJunk("bolum/desktop.ini"))
        assertTrue(ArchiveJunkFilter.isJunk("bolum/._001.png"))
        assertTrue(ArchiveJunkFilter.isJunk(".git/config"))
        assertTrue(ArchiveJunkFilter.isJunk(""))
    }

    @Test
    fun `junk filter keeps real pages`() {
        assertFalse(ArchiveJunkFilter.isJunk("bolum/001.png"))
        assertFalse(ArchiveJunkFilter.isJunk("001.png"))
        assertFalse(ArchiveJunkFilter.isJunk("Seri/Bölüm 1/010.jpg"))
    }

    @Test
    fun `zip slip parent traversal is rejected`() {
        val root = temporaryFolder.newFolder("safe-root")
        assertRejected(root, "../evil.txt")
        assertRejected(root, "a/../../evil.txt")
        assertRejected(root, "a/b/../../../evil.txt")
    }

    @Test
    fun `absolute and drive paths are rejected`() {
        val root = temporaryFolder.newFolder("safe-root2")
        assertRejected(root, "/etc/passwd")
        assertRejected(root, "C:/Windows/system32")
        assertRejected(root, "c:\\windows\\system32")
        assertRejected(root, "a\\b.png")
        assertRejected(root, "a/./b.png")
        assertRejected(root, "a//b.png")
    }

    @Test
    fun `valid relative entry resolves under root`() {
        val root = temporaryFolder.newFolder("safe-root3")
        val target = resolveSafeZipEntry(root, "Seri/Bölüm 01/001.png")
        assertTrue(target.path.startsWith(root.canonicalPath + File.separator))
        assertEquals("001.png", target.name)
    }

    @Test
    fun `entry size limit is enforced`() {
        val payload = ByteArray(64) { it.toByte() }
        val output = ByteArrayOutputStream()
        try {
            copyBoundedStream(
                input = ByteArrayInputStream(payload),
                output = output,
                maxEntryBytes = 16,
            )
            fail("Entry sınırı aşılmadı")
        } catch (expected: ArchiveLimitExceededException) {
            assertTrue(expected.message.orEmpty().contains("Entry"))
        }
    }

    @Test
    fun `total archive size limit is shared between entries`() {
        val counter = AtomicLong(0)
        val first = ByteArray(6) { 1 }
        val second = ByteArray(6) { 2 }
        copyBoundedStream(
            input = ByteArrayInputStream(first),
            output = ByteArrayOutputStream(),
            totalCounter = counter,
            maxTotalBytes = 10,
        )
        try {
            copyBoundedStream(
                input = ByteArrayInputStream(second),
                output = ByteArrayOutputStream(),
                totalCounter = counter,
                maxTotalBytes = 10,
            )
            fail("Toplam arşiv sınırı aşılmadı")
        } catch (expected: ArchiveLimitExceededException) {
            assertTrue(expected.message.orEmpty().contains("Toplam"))
        }
    }

    @Test
    fun `bounded copy keeps bytes and digest intact`() {
        val payload = ByteArray(2048) { (it * 7).toByte() }
        val output = ByteArrayOutputStream()
        val digest = MessageDigest.getInstance("SHA-256")
        val copied = copyBoundedStream(
            input = ByteArrayInputStream(payload),
            output = output,
            digest = digest,
        )
        assertEquals(payload.size.toLong(), copied)
        assertTrue(payload.contentEquals(output.toByteArray()))
        val file = temporaryFolder.newFile("digest.bin").apply { writeBytes(payload) }
        assertEquals(sha256Hex(file), digest.digest().joinToString("") { "%02x".format(it) })
    }

    @Test
    fun `zip magic bytes are detected from header only`() {
        val zipBytes = buildZip(mapOf("001.png" to pngBytes(1)))
        assertTrue(ArchiveMagic.isZip(zipBytes))
        assertTrue(ArchiveMagic.isZip(zipBytes.inputStream()))
        assertFalse(ArchiveMagic.isZip("PK\u0005\u0006rest".toByteArray(Charsets.ISO_8859_1)))
        assertFalse(ArchiveMagic.isZip("Rar!".toByteArray()))
        assertFalse(ArchiveMagic.isZip(ByteArray(2)))
    }

    @Test
    fun `archive format prefers metadata over extension`() {
        assertEquals(ArchiveFormat.CBZ, ArchiveFormat.fromFileName("bolum.cbz"))
        assertEquals(ArchiveFormat.PTZ, ArchiveFormat.fromFileName("bolum.PTZ"))
        assertEquals(null, ArchiveFormat.fromFileName("bolum.zip"))
        assertEquals(
            ArchiveFormat.PTZ,
            ArchiveFormat.fromEntryNames(listOf("Seri/Bölüm 1/meta.json", "001.png")),
        )
        assertEquals(
            ArchiveFormat.CBZ,
            ArchiveFormat.fromEntryNames(listOf("001.png", "002.png")),
        )
    }

    @Test
    fun `path allocator keeps names unique and folders shared`() {
        val allocator = ArchiveNameAllocator()
        assertEquals("Bölüm 1", allocator.allocate("Bölüm 1"))
        assertEquals("Bölüm 1 (2)", allocator.allocate("Bölüm 1"))
        assertEquals("Bölüm 2", allocator.allocate("Bölüm 2"))
    }

    private fun assertRejected(root: File, entry: String) {
        try {
            resolveSafeZipEntry(root, entry)
            fail("Güvensiz yol kabul edildi: $entry")
        } catch (expected: ArchiveSecurityException) {
            assertTrue(expected.message.orEmpty().isNotBlank())
        }
    }

    private fun buildZip(entries: Map<String, ByteArray>): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            entries.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return output.toByteArray()
    }

    private fun pngBytes(seed: Int): ByteArray =
        byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
        ) + ByteArray(16) { seed.toByte() }
}
