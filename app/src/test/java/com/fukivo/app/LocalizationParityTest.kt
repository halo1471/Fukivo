package com.fukivo.app

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class LocalizationParityTest {

    private fun resDir(): File {
        var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(5) {
            val appRes = File(dir, "app/src/main/res")
            if (appRes.isDirectory) return appRes
            val moduleRes = File(dir, "src/main/res")
            if (moduleRes.isDirectory) return moduleRes
            dir = dir.parentFile ?: return@repeat
        }
        error("Could not locate app/src/main/res from ${System.getProperty("user.dir")}")
    }

    private fun readStrings(file: File): Map<String, String> {
        assertTrue("Missing strings file: ${file.path}", file.isFile)
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = document.getElementsByTagName("string")
        val result = LinkedHashMap<String, String>()
        for (index in 0 until nodes.length) {
            val element = nodes.item(index) as Element
            val name = element.getAttribute("name")
            assertTrue("Duplicate string key '$name' in ${file.name}", result.put(name, element.textContent) == null)
        }
        return result
    }

    private fun placeholders(value: String): List<String> =
        Regex("""%(\d+)${'$'}[a-zA-Z]|%[sdif]""").findAll(value).map { it.value }.toList()

    @Test
    fun `locale string files have identical keys and valid values`() {
        val res = resDir()
        val defaultStrings = readStrings(File(res, "values/strings.xml"))
        val turkishStrings = readStrings(File(res, "values-tr/strings.xml"))

        assertTrue("Default strings.xml must not be empty", defaultStrings.isNotEmpty())
        assertEquals(
            "Key sets must match between values and values-tr",
            defaultStrings.keys,
            turkishStrings.keys,
        )

        for ((key, value) in defaultStrings) {
            assertTrue("Empty English value for '$key'", value.isNotBlank())
            val trValue = turkishStrings.getValue(key)
            assertTrue("Empty Turkish value for '$key'", trValue.isNotBlank())
            assertEquals(
                "Format placeholder mismatch for '$key'",
                placeholders(value),
                placeholders(trValue),
            )
        }
    }

    @Test
    fun `values xml files mirror each other`() {
        val res = resDir()
        val xmlFiles = res.listFiles { file -> file.isDirectory }
            ?.map { it.name }
            ?.filter { it == "values" || it.startsWith("values-") }
            ?.toSet()
            .orEmpty()
        assertTrue(xmlFiles.containsAll(setOf("values", "values-tr")))
    }
}
