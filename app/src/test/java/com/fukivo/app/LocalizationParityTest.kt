package com.fukivo.app

import com.fukivo.app.domain.settings.AppLanguage
import com.fukivo.app.ui.locale.AppLocaleManager
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class LocalizationParityTest {

    private val locales = listOf(
        "values",
        "values-tr",
        "values-es",
        "values-de",
        "values-ru",
        "values-fr",
        "values-pl",
        "values-pt",
        "values-zh-rCN",
        "values-ar",
    )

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
        assertTrue("Default strings.xml must not be empty", defaultStrings.isNotEmpty())

        for (locale in locales.drop(1)) {
            val localized = readStrings(File(res, "$locale/strings.xml"))
            assertEquals(
                "Key sets must match between values and $locale",
                defaultStrings.keys,
                localized.keys,
            )
            for ((key, value) in defaultStrings) {
                assertTrue("Empty English value for '$key'", value.isNotBlank())
                val localizedValue = localized.getValue(key)
                assertTrue("Empty value for '$key' in $locale", localizedValue.isNotBlank())
                assertEquals(
                    "Format placeholder mismatch for '$key' in $locale",
                    placeholders(value),
                    placeholders(localizedValue),
                )
            }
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
        assertTrue(xmlFiles.containsAll(locales.toSet()))
    }

    @Test
    fun `resolveLanguage maps supported locales and falls back to english`() {
        assertEquals(AppLanguage.TR, AppLocaleManager.resolveLanguage(AppLanguage.SYSTEM, "tr"))
        assertEquals(AppLanguage.TR, AppLocaleManager.resolveLanguage(AppLanguage.SYSTEM, "tr-TR"))
        assertEquals(AppLanguage.ES, AppLocaleManager.resolveLanguage(AppLanguage.SYSTEM, "es"))
        assertEquals(AppLanguage.ES, AppLocaleManager.resolveLanguage(AppLanguage.SYSTEM, "es-419"))
        assertEquals(AppLanguage.DE, AppLocaleManager.resolveLanguage(AppLanguage.SYSTEM, "de-AT"))
        assertEquals(AppLanguage.RU, AppLocaleManager.resolveLanguage(AppLanguage.SYSTEM, "ru-RU"))
        assertEquals(AppLanguage.FR, AppLocaleManager.resolveLanguage(AppLanguage.SYSTEM, "fr-FR"))
        assertEquals(AppLanguage.PL, AppLocaleManager.resolveLanguage(AppLanguage.SYSTEM, "pl-PL"))
        assertEquals(AppLanguage.PT, AppLocaleManager.resolveLanguage(AppLanguage.SYSTEM, "pt-BR"))
        assertEquals(AppLanguage.PT, AppLocaleManager.resolveLanguage(AppLanguage.SYSTEM, "pt-PT"))
        assertEquals(AppLanguage.ZH_CN, AppLocaleManager.resolveLanguage(AppLanguage.SYSTEM, "zh-CN"))
        assertEquals(AppLanguage.ZH_CN, AppLocaleManager.resolveLanguage(AppLanguage.SYSTEM, "zh-Hans"))
        assertEquals(AppLanguage.ZH_CN, AppLocaleManager.resolveLanguage(AppLanguage.SYSTEM, "zh-TW"))
        assertEquals(AppLanguage.AR, AppLocaleManager.resolveLanguage(AppLanguage.SYSTEM, "ar-SA"))
        assertEquals(AppLanguage.AR, AppLocaleManager.resolveLanguage(AppLanguage.SYSTEM, "ar"))
        assertEquals(AppLanguage.EN, AppLocaleManager.resolveLanguage(AppLanguage.SYSTEM, "en-US"))
        assertEquals(AppLanguage.EN, AppLocaleManager.resolveLanguage(AppLanguage.SYSTEM, "ja-JP"))
        assertEquals(AppLanguage.EN, AppLocaleManager.resolveLanguage(AppLanguage.SYSTEM, "ko-KR"))
        assertEquals(AppLanguage.EN, AppLocaleManager.resolveLanguage(AppLanguage.SYSTEM, "it"))
        assertEquals(AppLanguage.EN, AppLocaleManager.resolveLanguage(AppLanguage.SYSTEM, "agh"))
        assertEquals(AppLanguage.DE, AppLocaleManager.resolveLanguage(AppLanguage.DE, "ja-JP"))
        assertEquals(AppLanguage.RU, AppLocaleManager.resolveLanguage(AppLanguage.RU, "tr-TR"))
    }
}
