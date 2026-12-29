package com.fukivo.app.ui.locale

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import com.fukivo.app.domain.settings.AppLanguage
import java.util.Locale

/** Seçilen uygulama dilini Compose ve bildirim bağlamlarına uygular. */
object AppLocaleManager {

    @Volatile
    private var currentLanguage: AppLanguage = AppLanguage.SYSTEM

    fun current(): AppLanguage = currentLanguage

    fun update(language: AppLanguage) {
        currentLanguage = language
    }

    fun localizedContext(base: Context, language: AppLanguage = currentLanguage): Context {
        val tag = language.localeTag ?: return base
        val locale = Locale.forLanguageTag(tag)
        val configuration = Configuration(base.resources.configuration).apply {
            setLocale(locale)
            setLocales(LocaleList(locale))
        }
        return base.createConfigurationContext(configuration)
    }

    fun localizedString(
        base: Context,
        language: AppLanguage = currentLanguage,
        block: (Context) -> String,
    ): String = block(localizedContext(base, language))
}
