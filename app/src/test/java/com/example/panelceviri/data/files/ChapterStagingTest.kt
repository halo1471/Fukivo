package com.example.panelceviri.data.files

import java.io.File
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ChapterStagingTest {

    private lateinit var tempRoot: File
    private lateinit var targetParent: File
    private lateinit var staging: ChapterStaging

    @Before
    fun setUp() {
        val base = File("build/tmp/staging-tests/${UUID.randomUUID()}")
        tempRoot = File(base, "tmp").apply { mkdirs() }
        targetParent = File(base, "library/Seri").apply { mkdirs() }
        staging = ChapterStaging(tempRoot)
    }

    @After
    fun tearDown() {
        tempRoot.parentFile?.deleteRecursively()
    }

    @Test
    fun `moves renumbered pages into new chapter folder and cleans temp`() {
        val temp = staging.createTempDirectory()
        val first = staged(temp, 1, "001-orig.jpg")
        val third = staged(temp, 3, "003-orig.jpg")

        val result = staging.finalize(
            tempDirectory = temp,
            successes = listOf(first, third),
            targetParent = targetParent,
            desiredChapterName = "Bölüm 1",
            total = 3,
        )

        val chapterDir = File(targetParent, "Bölüm 1")
        assertEquals(chapterDir, result.directory)
        assertTrue(File(chapterDir, "001.jpg").isFile)
        assertTrue(File(chapterDir, "002.jpg").isFile)
        assertEquals(listOf(1, 3), result.pages.map { it.index })
        assertEquals(listOf(2), result.missingIndices)
        assertFalse(temp.exists())
    }

    @Test
    fun `save without failures renumbers sequentially`() {
        val temp = staging.createTempDirectory()
        val pages = listOf(staged(temp, 1, "a"), staged(temp, 2, "b"), staged(temp, 4, "d"))

        val result = staging.finalize(
            tempDirectory = temp,
            successes = pages,
            targetParent = targetParent,
            desiredChapterName = "Eksikli",
            total = 4,
        )

        val names = result.directory.listFiles()!!.map { it.name }.sorted()
        assertEquals(listOf("001.jpg", "002.jpg", "003.jpg"), names)
        assertEquals(listOf(3), result.missingIndices)
    }

    @Test
    fun `applies conflict suffix when chapter folder exists`() {
        File(targetParent, "Bölüm").mkdirs()
        val temp = staging.createTempDirectory()
        val page = staged(temp, 1, "x")

        val result = staging.finalize(
            tempDirectory = temp,
            successes = listOf(page),
            targetParent = targetParent,
            desiredChapterName = "Bölüm",
            total = 1,
        )

        assertEquals("Bölüm (2)", result.directory.name)
        assertTrue(File(targetParent, "Bölüm (2)/001.jpg").isFile)
    }

    @Test
    fun `cancel cleanup deletes temporary directory and leaves no partial chapter`() {
        val temp = staging.createTempDirectory()
        File(temp, "raw-0001.jpg").writeBytes(byteArrayOf(1, 2, 3))

        staging.delete(temp)

        assertFalse(temp.exists())
        assertTrue(targetParent.listFiles()!!.isEmpty())
    }

    @Test
    fun `no pages means no chapter folder`() {
        val temp = staging.createTempDirectory()
        val error = runCatching {
            staging.finalize(
                tempDirectory = temp,
                successes = emptyList(),
                targetParent = targetParent,
                desiredChapterName = "Boş",
                total = 1,
            )
        }.exceptionOrNull()

        assertTrue(error is java.io.IOException)
        assertFalse(temp.exists())
        assertTrue(targetParent.listFiles()!!.isEmpty())
    }

    private fun staged(temp: File, index: Int, name: String): StagedPage {
        val file = File(temp, name).apply { writeBytes(byteArrayOf(9, 9, 9)) }
        return StagedPage(
            index = index,
            file = file,
            format = ImageFormat.JPEG,
            width = 100,
            height = 200,
            hash = "hash$index",
        )
    }
}
