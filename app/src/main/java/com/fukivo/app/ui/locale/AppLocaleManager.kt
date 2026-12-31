package com.fukivo.app.ui.locale

import android.content.Context
import android.content.ContextWrapper
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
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

    /** Sistem dili desteklenen bir dile eşlenir; desteklenmeyenler İngilizceye düşer. */
    fun resolveLanguage(selected: AppLanguage, systemTag: String): AppLanguage {
        if (selected != AppLanguage.SYSTEM) return selected
        val normalized = systemTag.trim().lowercase(Locale.ROOT).replace('_', '-')
        return when {
            normalized == "tr" || normalized.startsWith("tr-") -> AppLanguage.TR
            normalized == "es" || normalized.startsWith("es-") -> AppLanguage.ES
            normalized == "de" || normalized.startsWith("de-") -> AppLanguage.DE
            normalized == "ru" || normalized.startsWith("ru-") -> AppLanguage.RU
            normalized == "fr" || normalized.startsWith("fr-") -> AppLanguage.FR
            normalized == "pl" || normalized.startsWith("pl-") -> AppLanguage.PL
            normalized == "pt" || normalized.startsWith("pt-") -> AppLanguage.PT
            normalized == "zh" || normalized.startsWith("zh-") -> AppLanguage.ZH_CN
            normalized == "ar" || normalized.startsWith("ar-") -> AppLanguage.AR
            else -> AppLanguage.EN
        }
    }

    fun localizedContext(base: Context, language: AppLanguage = currentLanguage): Context {
        val systemTag = base.resources.configuration.locales[0]?.toLanguageTag().orEmpty()
        val tag = resolveLanguage(language, systemTag).localeTag ?: return base
        val locale = Locale.forLanguageTag(tag)
        val configuration = Configuration(base.resources.configuration).apply {
            setLocale(locale)
            setLocales(LocaleList(locale))
        }
        val localized = base.createConfigurationContext(configuration)
        // createConfigurationContext bir ContextImpl dondurur; dogrudan LocalContext'e
        // verilirse Hilt hiltViewModel() Activity'ye ulasamaz. Base'i (Activity) koru,
        // yalnizca kaynak/dil okumalarini yerellesen baglama yonlendir.
        return LocalizedContextWrapper(base, localized)
    }

    fun localizedString(
        base: Context,
        language: AppLanguage = currentLanguage,
        block: (Context) -> String,
    ): String = block(localizedContext(base, language))

    private class LocalizedContextWrapper(
        base: Context,
        private val localized: Context,
    ) : ContextWrapper(base) {
        override fun getResources(): Resources = localized.resources
        override fun getAssets(): AssetManager = localized.assets
        override fun createConfigurationContext(overrideConfiguration: Configuration): Context {
            val child = localized.createConfigurationContext(overrideConfiguration)
            return LocalizedContextWrapper(baseContext, child)
        }
    }
}
