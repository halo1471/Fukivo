package com.fukivo.app.ui.locale

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import com.fukivo.app.domain.settings.AppLanguage
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppLocaleManagerTest {

    private fun activity(): Activity =
        Robolectric.buildActivity(Activity::class.java).setup().get()

    private fun findActivity(context: Context): Activity? {
        var current: Context? = context
        while (current != null) {
            if (current is Activity) return current
            current = (current as? ContextWrapper)?.baseContext
        }
        return null
    }

    @Test
    fun `localizedContext Activity zincirini korur ve secilen dili uygular`() {
        val activity = activity()
        val cases = listOf(
            AppLanguage.TR to "tr",
            AppLanguage.EN to "en",
            AppLanguage.ZH_CN to "zh-CN",
            AppLanguage.AR to "ar",
        )
        for ((language, expectedTag) in cases) {
            val localized = AppLocaleManager.localizedContext(activity, language)
            assertEquals(
                "ContextWrapper zinciri gercek Activity'ye ulasmali ($language)",
                activity,
                findActivity(localized),
            )
            assertEquals(
                "Secilen dil resources.configuration.locales[0] degerine yansimali ($language)",
                expectedTag,
                localized.resources.configuration.locales[0]?.toLanguageTag(),
            )
            assertEquals(
                "getString secilen dili kullanmali ($language)",
                localized.resources.getString(com.fukivo.app.R.string.settings_language_title),
                localized.getString(com.fukivo.app.R.string.settings_language_title),
            )
        }
    }

    @Test
    fun `AppLanguage secenekleri tam ad ve kod etiketi tasir`() {
        val labels = AppLanguage.OPTIONS.map { it.optionLabel() }
        assertEquals(11, labels.size)
        assertEquals("System (AUTO)", AppLanguage.SYSTEM.optionLabel())
        assertEquals("English (EN)", AppLanguage.EN.optionLabel())
        assertEquals("Türkçe (TR)", AppLanguage.TR.optionLabel())
        assertEquals("Español (ES)", AppLanguage.ES.optionLabel())
        assertEquals("Deutsch (DE)", AppLanguage.DE.optionLabel())
        assertEquals("Русский (RU)", AppLanguage.RU.optionLabel())
        assertEquals("Français (FR)", AppLanguage.FR.optionLabel())
        assertEquals("Polski (PL)", AppLanguage.PL.optionLabel())
        assertEquals("Português (PT)", AppLanguage.PT.optionLabel())
        assertEquals("简体中文 (ZH-CN)", AppLanguage.ZH_CN.optionLabel())
        assertEquals("العربية (AR)", AppLanguage.AR.optionLabel())
        assertEquals(labels.toSet().size, labels.size)
        AppLanguage.OPTIONS.forEach {
            org.junit.Assert.assertTrue(it.nativeName.isNotBlank())
            org.junit.Assert.assertTrue(it.codeLabel.isNotBlank())
            org.junit.Assert.assertTrue(it.optionLabel().contains("("))
            org.junit.Assert.assertTrue(it.optionLabel().contains(")"))
        }
    }

    @Test
    fun `desteklenmeyen sistem dili ingilizceye duser`() {
        val activity = activity()
        val japanese = Locale.forLanguageTag("ja-JP")
        val base = activity.createConfigurationContext(
            android.content.res.Configuration(activity.resources.configuration).apply {
                setLocale(japanese)
                setLocales(android.os.LocaleList(japanese))
            },
        )
        val localized = AppLocaleManager.localizedContext(base, AppLanguage.SYSTEM)
        assertEquals("en", localized.resources.configuration.locales[0]?.toLanguageTag())
        assertEquals(AppLanguage.EN, AppLocaleManager.resolveLanguage(AppLanguage.SYSTEM, "ja-JP"))
    }
}
