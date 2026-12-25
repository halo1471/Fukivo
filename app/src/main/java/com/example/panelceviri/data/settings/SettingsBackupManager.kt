package com.example.panelceviri.data.settings

import android.content.Context
import android.net.Uri
import com.example.panelceviri.data.analysis.DetectionSettingsStore
import com.example.panelceviri.data.translation.TranslationGlossaryStore
import com.example.panelceviri.data.translation.TranslationProfileStore
import com.example.panelceviri.data.translation.TranslationSettingsStore
import com.example.panelceviri.data.updates.LibraryUpdateInterval
import com.example.panelceviri.data.updates.LibraryUpdateScheduler
import com.example.panelceviri.domain.navigation.MainTab
import com.example.panelceviri.domain.navigation.NavigationPreferences
import com.example.panelceviri.domain.reader.ReaderSettingsStore
import com.example.panelceviri.domain.translation.ApiKeyUpdate
import com.example.panelceviri.domain.translation.EngineProfile
import com.example.panelceviri.domain.translation.EngineProfileDraft
import com.example.panelceviri.domain.translation.LocalApiMode
import com.example.panelceviri.domain.translation.TranslationEngineType
import com.example.panelceviri.domain.translation.TranslationFont
import com.example.panelceviri.domain.translation.TranslationMode
import com.example.panelceviri.domain.translation.TranslationSettings
import com.example.panelceviri.extension.ExtensionSettingsStore
import com.example.panelceviri.extension.store.ExtensionUpdateInterval
import com.example.panelceviri.extension.store.ExtensionUpdateScheduler
import dagger.hilt.android.qualifiers.ApplicationContext
import eu.kanade.tachiyomi.network.NetworkLogStore
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

internal val settingsBackupJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

@Serializable
internal data class SettingsBackup(
    val version: Int = 1,
    val theme: ThemePreferencesDto = ThemePreferencesDto(),
    val navigation: NavigationBackupDto = NavigationBackupDto(),
    val reader: ReaderSettingsDto = ReaderSettingsDto(),
    val translation: TranslationSettingsBackupDto = TranslationSettingsBackupDto(),
    val detection: DetectionBackupDto = DetectionBackupDto(),
    val downloads: DownloadBackupDto = DownloadBackupDto(),
    val libraryUpdates: LibraryUpdatesBackupDto = LibraryUpdatesBackupDto(),
    val extensions: ExtensionsBackupDto = ExtensionsBackupDto(),
    val glossary: Map<String, Map<String, String>> = emptyMap(),
    val profiles: List<EngineProfileBackupDto> = emptyList(),
)

@Serializable
internal data class NavigationBackupDto(
    val order: List<String> = emptyList(),
    val visible: List<String> = emptyList(),
)

@Serializable
internal data class TranslationSettingsBackupDto(
    val activeProfileId: String? = null,
    val mode: String = "TEXT_ONLY",
    val sourceLanguage: String = "auto",
    val targetLanguage: String = "tr",
    val translateSfx: Boolean = false,
    val replaceSfx: Boolean = false,
    val translateFreeText: Boolean = false,
    val autoRetryFailedPagesAtEnd: Boolean = true,
    val liveAutoTranslate: Boolean = false,
    val imageSendingEnabled: Boolean = false,
    val imageSendingConsent: Boolean = false,
    val overlayFont: String = "PATRICK_HAND",
    val overlayMinFontSize: Float = 11f,
    val overlayMaxFontSize: Float = 25f,
    val customFontPath: String? = null,
    val customFontName: String? = null,
)

@Serializable
internal data class DetectionBackupDto(
    val useFallbackDetector: Boolean = false,
)

@Serializable
internal data class DownloadBackupDto(
    val wifiOnly: Boolean = false,
    val maxConcurrentChapters: Int = DownloadSettingsStore.DEFAULT_MAX_CONCURRENT_CHAPTERS,
)

@Serializable
internal data class LibraryUpdatesBackupDto(
    val updateInterval: String = "12",
    val updateWifiOnly: Boolean = false,
    val autoDownload: Boolean = false,
)

@Serializable
internal data class ExtensionsBackupDto(
    val networkLogEnabled: Boolean = false,
    val showNsfwSources: Boolean = false,
    val favoriteSources: List<String> = emptyList(),
    val sourcesLanguageFilter: String? = null,
    val selectedLanguages: Map<String, List<String>> = emptyMap(),
    val updateInterval: String = "off",
    val updateWifiOnly: Boolean = false,
)

/**
 * Motor profili yedek kaydı. API anahtarı alanı **yoktur**: anahtarlar
 * yedeğe hiçbir biçimde yazılmaz; içe aktarımda cihazdaki şifreli
 * anahtarlar korunur.
 */
@Serializable
internal data class EngineProfileBackupDto(
    val id: String,
    val name: String,
    val type: String = TranslationEngineType.OPENAI.name,
    val baseUrl: String = "",
    val model: String = "",
    val supportsVision: Boolean = false,
    val enabled: Boolean = true,
    val localApi: String = LocalApiMode.OPENAI_COMPATIBLE.name,
    val deepLxUrl: String = "",
    val temperature: Float = 0.3f,
    val topP: Float = 0.85f,
    val maxTokens: Int? = null,
    val systemPrompt: String = "",
    val maxConcurrentRequests: Int = 2,
    val createdAt: Long = 0L,
)

internal fun EngineProfile.toBackupDto(): EngineProfileBackupDto = EngineProfileBackupDto(
    id = id,
    name = name,
    type = type.name,
    baseUrl = baseUrl,
    model = model,
    supportsVision = supportsVision,
    enabled = enabled,
    localApi = localApi.name,
    deepLxUrl = deepLxUrl,
    temperature = temperature,
    topP = topP,
    maxTokens = maxTokens,
    systemPrompt = systemPrompt,
    maxConcurrentRequests = maxConcurrentRequests,
    createdAt = createdAt,
)

internal fun EngineProfileBackupDto.toDraft(): EngineProfileDraft = EngineProfileDraft(
    id = id,
    name = name,
    type = runCatching { TranslationEngineType.valueOf(type) }
        .getOrDefault(TranslationEngineType.OPENAI),
    baseUrl = baseUrl,
    model = model,
    supportsVision = supportsVision,
    enabled = enabled,
    localApi = runCatching { LocalApiMode.valueOf(localApi) }
        .getOrDefault(LocalApiMode.OPENAI_COMPATIBLE),
    deepLxUrl = deepLxUrl,
    temperature = temperature,
    topP = topP,
    maxTokens = maxTokens,
    systemPrompt = systemPrompt,
    maxConcurrentRequests = maxConcurrentRequests,
    // Keep: mevcut profil varsa cihazdaki şifreli anahtar korunur.
    apiKeyUpdate = ApiKeyUpdate.Keep,
)

internal fun encodeSettingsBackup(backup: SettingsBackup): String =
    settingsBackupJson.encodeToString(backup)

internal fun decodeSettingsBackup(json: String): SettingsBackup =
    settingsBackupJson.decodeFromString(json)

/**
 * İçe aktarılacak yedeği uygulamadan önce doğrular ve güvenli hale getirir:
 * gizlilik bayrakları daima kapalıdır, cihaza ait olmayan özel font yolu
 * temizlenir, enum ve aralık değerleri geçerli değerlere indirgenir.
 */
internal fun sanitizeImportedBackup(backup: SettingsBackup): SettingsBackup {
    val translation = backup.translation
    val fontPath = translation.customFontPath
        ?.trim()
        ?.takeIf { it.isNotEmpty() && File(it).isFile }
    val overlayFont = runCatching { TranslationFont.valueOf(translation.overlayFont) }
        .getOrDefault(TranslationFont.PATRICK_HAND)
        .let { font -> if (fontPath == null && font == TranslationFont.CUSTOM) TranslationFont.PATRICK_HAND else font }
    val order = backup.navigation.order
        .mapNotNull { value -> runCatching { MainTab.valueOf(value) }.getOrNull() }
        .distinct()
    val visible = backup.navigation.visible
        .mapNotNull { value -> runCatching { MainTab.valueOf(value) }.getOrNull() }
        .toSet()
    return backup.copy(
        navigation = NavigationBackupDto(
            order = order.map { it.name },
            visible = visible.map { it.name },
        ),
        translation = translation.copy(
            activeProfileId = translation.activeProfileId?.trim()?.takeIf { it.isNotEmpty() },
            mode = TranslationMode.TEXT_ONLY.name,
            imageSendingEnabled = false,
            imageSendingConsent = false,
            overlayFont = overlayFont.name,
            customFontPath = fontPath,
            customFontName = if (fontPath == null) {
                null
            } else {
                translation.customFontName?.trim()?.takeIf { it.isNotEmpty() }
            },
        ),
        libraryUpdates = backup.libraryUpdates.copy(
            updateInterval = LibraryUpdateInterval.fromValue(backup.libraryUpdates.updateInterval).value,
        ),
        extensions = backup.extensions.copy(
            networkLogEnabled = false,
            favoriteSources = backup.extensions.favoriteSources.filter { it.isNotBlank() }.distinct(),
            selectedLanguages = backup.extensions.selectedLanguages
                .filterKeys { it.isNotBlank() }
                .mapValues { (_, languages) -> languages.filter { it.isNotBlank() }.distinct() },
            updateInterval = ExtensionUpdateInterval.fromValue(backup.extensions.updateInterval).value,
        ),
        profiles = backup.profiles.filter { it.id.isNotBlank() },
    )
}

/**
 * Yedek profillerini depoya işler: aynı id'li mevcut profillerin API
 * anahtarları korunur, yeni profiller anahtarsız eklenir. Depoda olup
 * yedekte olmayan profillere dokunulmaz.
 */
internal suspend fun importProfilesInto(
    profileStore: TranslationProfileStore,
    profiles: List<EngineProfileBackupDto>,
) {
    profiles.forEach { dto ->
        if (dto.id.isBlank()) return@forEach
        profileStore.upsert(dto.toDraft())
    }
}

/**
 * Tüm ayarların JSON yedeğini üretir/içe aktarır.
 *
 * API anahtarları yedeğe **asla** yazılmaz; içe aktarımda mevcut şifreli
 * anahtarlar [importProfilesInto] ile korunur.
 */
@Singleton
class SettingsBackupManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val themePreferencesStore: ThemePreferencesStore,
    private val navigationSettingsStore: NavigationSettingsStore,
    private val readerSettingsStore: ReaderSettingsStore,
    private val translationSettingsStore: TranslationSettingsStore,
    private val detectionSettingsStore: DetectionSettingsStore,
    private val downloadSettingsStore: DownloadSettingsStore,
    private val librarySettingsStore: LibrarySettingsStore,
    private val extensionSettingsStore: ExtensionSettingsStore,
    private val translationGlossaryStore: TranslationGlossaryStore,
    private val translationProfileStore: TranslationProfileStore,
    private val libraryUpdateScheduler: LibraryUpdateScheduler,
    private val extensionUpdateScheduler: ExtensionUpdateScheduler,
) {

    internal suspend fun buildBackup(): SettingsBackup = SettingsBackup(
        theme = themePreferencesStore.preferences.first().toDto(),
        navigation = navigationSettingsStore.preferences.first().let { prefs ->
            NavigationBackupDto(
                order = prefs.order.map { it.name },
                visible = prefs.visible.map { it.name },
            )
        },
        reader = readerSettingsStore.observeGlobal().first().toDto(),
        translation = translationSettingsStore.current().let { settings ->
            TranslationSettingsBackupDto(
                activeProfileId = settings.activeProfileId,
                mode = settings.mode.name,
                sourceLanguage = settings.sourceLanguage,
                targetLanguage = settings.targetLanguage,
                translateSfx = settings.translateSfx,
                replaceSfx = settings.replaceSfx,
                translateFreeText = settings.translateFreeText,
                autoRetryFailedPagesAtEnd = settings.autoRetryFailedPagesAtEnd,
                liveAutoTranslate = settings.liveAutoTranslate,
                imageSendingEnabled = settings.imageSendingEnabled,
                imageSendingConsent = settings.imageSendingConsent,
                overlayFont = settings.overlayFont.name,
                overlayMinFontSize = settings.overlayMinFontSize,
                overlayMaxFontSize = settings.overlayMaxFontSize,
                customFontPath = settings.customFontPath,
                customFontName = settings.customFontName,
            )
        },
        detection = DetectionBackupDto(
            useFallbackDetector = detectionSettingsStore.useFallbackDetector.first(),
        ),
        downloads = DownloadBackupDto(
            wifiOnly = downloadSettingsStore.wifiOnly.first(),
            maxConcurrentChapters = downloadSettingsStore.maxConcurrentChapters.first(),
        ),
        libraryUpdates = LibraryUpdatesBackupDto(
            updateInterval = librarySettingsStore.updateInterval.first(),
            updateWifiOnly = librarySettingsStore.updateWifiOnly.first(),
            autoDownload = librarySettingsStore.autoDownload.first(),
        ),
        extensions = ExtensionsBackupDto(
            networkLogEnabled = extensionSettingsStore.networkLogEnabled.first(),
            showNsfwSources = extensionSettingsStore.showNsfwSources.first(),
            favoriteSources = extensionSettingsStore.favoriteSources.first().toList(),
            sourcesLanguageFilter = extensionSettingsStore.sourcesLanguageFilter.first(),
            selectedLanguages = extensionSettingsStore.selectedLanguagesByExtension.first()
                .mapValues { (_, languages) -> languages.toList() },
            updateInterval = extensionSettingsStore.extensionUpdateInterval.first(),
            updateWifiOnly = extensionSettingsStore.extensionUpdateWifiOnly.first(),
        ),
        glossary = translationGlossaryStore.all(),
        profiles = translationProfileStore.profiles.first().map { it.toBackupDto() },
    )

    suspend fun exportJson(): String = encodeSettingsBackup(buildBackup())

    suspend fun importJson(json: String) {
        val backup = sanitizeImportedBackup(decodeSettingsBackup(json))
        val snapshot = buildBackup()
        try {
            applyBackup(backup, restoreProfiles = false)
        } catch (error: Throwable) {
            withContext(NonCancellable) {
                runCatching { applyBackup(snapshot, restoreProfiles = true) }
                    .onFailure { rollbackError -> error.addSuppressed(rollbackError) }
            }
            throw error
        }
    }

    private suspend fun applyBackup(backup: SettingsBackup, restoreProfiles: Boolean) {
        if (restoreProfiles) {
            val keepIds = backup.profiles.map { it.id }.toSet()
            translationProfileStore.profiles.first()
                .map { it.id }
                .filter { it !in keepIds }
                .forEach { id -> translationProfileStore.delete(id) }
        }
        importProfilesInto(translationProfileStore, backup.profiles)

        themePreferencesStore.save(backup.theme.toDomain())

        val order = backup.navigation.order.mapNotNull { runCatching { MainTab.valueOf(it) }.getOrNull() }
        val visible = backup.navigation.visible.mapNotNull { runCatching { MainTab.valueOf(it) }.getOrNull() }
        navigationSettingsStore.save(
            NavigationPreferences(order = order, visible = visible.toSet()).sanitized(),
        )

        readerSettingsStore.saveGlobal(backup.reader.toDomain())

        val profileIds = translationProfileStore.profiles.first().map { it.id }.toSet()
        val activeProfileId = backup.translation.activeProfileId
            ?.takeIf { it in profileIds }
        val translation = backup.translation
        translationSettingsStore.update {
            TranslationSettings(
                activeProfileId = activeProfileId,
                mode = runCatching { TranslationMode.valueOf(translation.mode) }
                    .getOrDefault(TranslationMode.TEXT_ONLY),
                sourceLanguage = translation.sourceLanguage,
                targetLanguage = translation.targetLanguage,
                translateSfx = translation.translateSfx,
                replaceSfx = translation.replaceSfx,
                translateFreeText = translation.translateFreeText,
                autoRetryFailedPagesAtEnd = translation.autoRetryFailedPagesAtEnd,
                liveAutoTranslate = translation.liveAutoTranslate,
                imageSendingEnabled = translation.imageSendingEnabled,
                imageSendingConsent = translation.imageSendingConsent,
                overlayFont = runCatching { TranslationFont.valueOf(translation.overlayFont) }
                    .getOrDefault(TranslationFont.PATRICK_HAND),
                overlayMinFontSize = translation.overlayMinFontSize,
                overlayMaxFontSize = translation.overlayMaxFontSize,
                customFontPath = translation.customFontPath,
                customFontName = translation.customFontName,
            )
        }

        detectionSettingsStore.setUseFallbackDetector(backup.detection.useFallbackDetector)

        downloadSettingsStore.setWifiOnly(backup.downloads.wifiOnly)
        downloadSettingsStore.setMaxConcurrentChapters(backup.downloads.maxConcurrentChapters)

        libraryUpdateScheduler.setInterval(LibraryUpdateInterval.fromValue(backup.libraryUpdates.updateInterval))
        libraryUpdateScheduler.setWifiOnly(backup.libraryUpdates.updateWifiOnly)
        librarySettingsStore.setAutoDownload(backup.libraryUpdates.autoDownload)

        extensionSettingsStore.setNetworkLogEnabled(backup.extensions.networkLogEnabled)
        NetworkLogStore.setEnabled(backup.extensions.networkLogEnabled)
        extensionSettingsStore.setShowNsfwSources(backup.extensions.showNsfwSources)
        extensionSettingsStore.setFavoriteSources(backup.extensions.favoriteSources.toSet())
        extensionSettingsStore.setSourcesLanguageFilter(backup.extensions.sourcesLanguageFilter)
        extensionSettingsStore.setSelectedLanguagesByExtension(
            backup.extensions.selectedLanguages.mapValues { (_, languages) -> languages.toSet() },
        )
        extensionUpdateScheduler.setInterval(ExtensionUpdateInterval.fromValue(backup.extensions.updateInterval))
        extensionUpdateScheduler.setWifiOnly(backup.extensions.updateWifiOnly)

        translationGlossaryStore.replaceAll(backup.glossary)
    }

    /** Yedeği SAF ile alınan belgeye yazar (IO dispatcher'da). */
    suspend fun exportTo(uri: Uri) {
        val json = exportJson()
        withContext(Dispatchers.IO) {
            context.contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(json.toByteArray(Charsets.UTF_8))
            } ?: throw IOException("Yedek dosyası açılamadı.")
        }
    }

    /** Yedeği yerel dosyaya yazar (Drive'a gönderme akışı; SAF davranışı değişmez). */
    suspend fun exportTo(file: java.io.File) {
        val json = exportJson()
        withContext(Dispatchers.IO) {
            file.parentFile?.mkdirs()
            file.writeText(json, Charsets.UTF_8)
        }
    }

    /** SAF ile seçilen yedek belgesinin metnini okur (IO dispatcher'da). */
    suspend fun readText(uri: Uri): String = withContext(Dispatchers.IO) {
        val stream = context.contentResolver.openInputStream(uri)
            ?: throw IOException("Yedek dosyası açılamadı.")
        stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }
}
