package com.example.panelceviri.ui.sources

import com.example.panelceviri.extension.ExtensionContentWarning
import com.example.panelceviri.extension.ExtensionLanguages
import com.example.panelceviri.extension.HostExtension
import eu.kanade.tachiyomi.source.Source

/** Kaynaklar listesindeki tek bir kaynak. */
data class SourceEntry(
    val key: String,
    val extensionName: String,
    val pkgName: String,
    val contentWarning: ExtensionContentWarning,
    val language: String,
    val source: Source,
)

data class SourceLanguageGroup(
    val language: String,
    val sources: List<SourceEntry>,
)

data class SourcesContent(
    val groups: List<SourceLanguageGroup> = emptyList(),
    val hiddenByNsfw: Int = 0,
    /** NSFW sonrası kullanılabilir diller (filtre çipleri için). */
    val availableLanguages: List<String> = emptyList(),
    /** Çözülmüş dil filtresi; null = Tümü. */
    val selectedLanguage: String? = null,
) {
    val isEmpty: Boolean get() = groups.isEmpty()
}

/** Kayıtlı dili kullanılabilir dillerle çözer; bilinmeyen dil Tümü'ne düşer. */
fun resolveLanguageFilter(stored: String?, availableLanguages: List<String>): String? {
    val clean = stored?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return clean.takeIf { it in availableLanguages }
}

/**
 * Kaynaklar ekraninin saf mantigi: uzanti listesinden kaynaklari uretir,
 * uzanti basina secilen dilleri uygular, NSFW/arama/favori filtrelerini uygular
 * ve dile gore gruplar. Compose ve Android'den bagimsizdir.
 */
object SourceCatalog {

    fun entries(
        extensions: List<HostExtension>,
        selectedLanguages: Map<String, Set<String>>,
    ): List<SourceEntry> = extensions
        .filter { it.isLoaded }
        .flatMap { extension ->
            val languages = ExtensionLanguages.languagesOf(extension.sources)
            val selection = ExtensionLanguages.resolveSelection(
                selectedLanguages[extension.pkgName],
                languages,
            )

            extension.sources
                .filter { ExtensionLanguages.normalize(it.lang) in selection }
                .map { source ->
                    SourceEntry(
                        key = "${extension.pkgName}#${source.id}",
                        extensionName = extension.name,
                        pkgName = extension.pkgName,
                        contentWarning = extension.contentWarning,
                        language = ExtensionLanguages.normalize(source.lang),
                        source = source,
                    )
                }
        }

    fun filter(
        extensions: List<HostExtension>,
        selectedLanguages: Map<String, Set<String>>,
        favorites: Set<String>,
        showNsfw: Boolean,
        query: String,
        favoritesOnly: Boolean,
        languageFilter: String? = null,
    ): SourcesContent {
        val all = entries(extensions, selectedLanguages)

        // Yalnizca NSFW gizlenir; MIXED varsayilan olarak gorunur.
        val hiddenByNsfw = if (showNsfw) {
            emptyList()
        } else {
            all.filter { it.contentWarning == ExtensionContentWarning.NSFW }
        }
        val hiddenKeys = hiddenByNsfw.mapTo(mutableSetOf()) { it.key }
        val afterNsfw = all.filterNot { it.key in hiddenKeys }
        val availableLanguages = afterNsfw.map { it.language }.distinct().sorted()
        val effectiveLanguage = resolveLanguageFilter(languageFilter, availableLanguages)
        val trimmed = query.trim()

        val visible = afterNsfw
            .filter { effectiveLanguage == null || it.language == effectiveLanguage }
            .filter { !favoritesOnly || it.key in favorites }
            .filter { entry ->
                trimmed.isEmpty() ||
                    entry.source.name.contains(trimmed, ignoreCase = true) ||
                    entry.extensionName.contains(trimmed, ignoreCase = true) ||
                    entry.language.contains(trimmed, ignoreCase = true)
            }

        return SourcesContent(
            groups = visible
                .groupBy { it.language }
                .toSortedMap()
                .map { (language, sources) -> SourceLanguageGroup(language, sources) },
            hiddenByNsfw = hiddenKeys.size,
            availableLanguages = availableLanguages,
            selectedLanguage = effectiveLanguage,
        )
    }
}
