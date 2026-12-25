package com.example.panelceviri.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.example.panelceviri.data.translation.AesGcmSecretCipher
import com.example.panelceviri.data.translation.TranslationProfileStore
import com.example.panelceviri.domain.theme.AppPalette
import com.example.panelceviri.domain.theme.ThemeMode
import com.example.panelceviri.domain.translation.ApiKeyUpdate
import com.example.panelceviri.domain.translation.EngineProfile
import com.example.panelceviri.domain.translation.EngineProfileDraft
import com.example.panelceviri.domain.translation.TranslationEngineType
import java.io.File
import javax.crypto.KeyGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class SettingsBackupManagerTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private lateinit var scope: CoroutineScope
    private lateinit var profileStore: TranslationProfileStore

    @Before
    fun setUp() {
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val file = File(temporaryFolder.root, "profiles-backup.preferences_pb")
        val dataStore: DataStore<Preferences> = PreferenceDataStoreFactory.create(scope = scope) { file }
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        profileStore = TranslationProfileStore(dataStore, AesGcmSecretCipher(key))
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun sampleProfile() = EngineProfile(
        id = "profil-1",
        name = "OpenAI",
        type = TranslationEngineType.OPENAI,
        baseUrl = "https://api.openai.com/v1",
        model = "gpt-4o-mini",
        apiKey = "cok-gizli-anahtar-999",
        temperature = 0.42f,
        topP = 0.77f,
        maxTokens = 640,
        systemPrompt = "ozel istem",
        maxConcurrentRequests = 3,
    )

    @Test
    fun `yedek JSON icinde API anahtari kesinlikle bulunmaz`() {
        val backup = SettingsBackup(
            theme = ThemePreferencesDto(ThemeMode.DARK.name, AppPalette.EMERALD.name, amoledBlack = true),
            glossary = mapOf("series" to mapOf("Goku" to "Goku")),
            profiles = listOf(sampleProfile().toBackupDto()),
        )
        val json = encodeSettingsBackup(backup)
        assertFalse(json.contains("cok-gizli-anahtar-999"))
        assertFalse(json.contains("apiKey"))

        val decoded = decodeSettingsBackup(json)
        assertEquals(backup.theme, decoded.theme)
        assertEquals(backup.glossary, decoded.glossary)
        assertEquals(1, decoded.profiles.size)
        val dto = decoded.profiles.first()
        assertEquals("profil-1", dto.id)
        assertEquals(0.42f, dto.temperature)
        assertEquals(0.77f, dto.topP)
        assertEquals(640, dto.maxTokens)
        assertEquals("ozel istem", dto.systemPrompt)
        assertEquals(3, dto.maxConcurrentRequests)
    }

    @Test
    fun `bilinmeyen anahtarlar guvenli sekilde yoksayilir`() {
        val json = """{"version":1,"bilinmeyenAlan":123,""" +
            """"theme":{"mode":"DARK","palette":"ROSE","amoledBlack":true,"ekstra":false}}"""
        val decoded = decodeSettingsBackup(json)
        assertEquals(ThemeMode.DARK.name, decoded.theme.mode)
        assertEquals(AppPalette.ROSE.name, decoded.theme.palette)
        assertTrue(decoded.theme.amoledBlack)
    }

    @Test
    fun `ice aktarma mevcut sifreli API anahtarini korur`() = runBlocking {
        val saved = profileStore.upsert(
            EngineProfileDraft(
                name = "OpenAI",
                type = TranslationEngineType.OPENAI,
                baseUrl = "https://api.openai.com/v1",
                model = "gpt-4o-mini",
                supportsVision = false,
                apiKeyUpdate = ApiKeyUpdate.Replace("cihaz-anahtari-123"),
            ),
        )
        // Başka cihazdan gelen, aynı id'li ama anahtarsız yedek profili:
        val dto = saved.toBackupDto().copy(name = "Yeni Ad", topP = 0.5f, maxTokens = 777)
        importProfilesInto(profileStore, listOf(dto))

        val loaded = profileStore.getProfile(saved.id)
        assertEquals("cihaz-anahtari-123", loaded?.apiKey)
        assertEquals("Yeni Ad", loaded?.name)
        assertEquals(0.5f, loaded?.topP)
        assertEquals(777, loaded?.maxTokens)
    }

    @Test
    fun `ice aktarma yeni profili anahtarsiz ekler`() = runBlocking {
        val dto = sampleProfile().toBackupDto()
        importProfilesInto(profileStore, listOf(dto))
        val loaded = profileStore.getProfile("profil-1")
        assertEquals("profil-1", loaded?.id)
        assertEquals(null, loaded?.apiKey)
    }

    @Test
    fun `ice aktarim gizlilik bayraklarini kapatir ve olmayan fontu temizler`() {
        val raw = SettingsBackup(
            translation = TranslationSettingsBackupDto(
                mode = "IMAGE_AND_TEXT",
                imageSendingEnabled = true,
                imageSendingConsent = true,
                overlayFont = "CUSTOM",
                customFontPath = File(temporaryFolder.root, "yok-boyle-font.ttf").absolutePath,
                customFontName = "Kayip Font",
            ),
            extensions = ExtensionsBackupDto(networkLogEnabled = true),
        )
        val sanitized = sanitizeImportedBackup(raw)
        assertFalse(sanitized.translation.imageSendingEnabled)
        assertFalse(sanitized.translation.imageSendingConsent)
        assertFalse(sanitized.extensions.networkLogEnabled)
        assertEquals("TEXT_ONLY", sanitized.translation.mode)
        assertEquals(null, sanitized.translation.customFontPath)
        assertEquals(null, sanitized.translation.customFontName)
        assertEquals("PATRICK_HAND", sanitized.translation.overlayFont)
        assertTrue("girdi degismemeli", raw.translation.imageSendingEnabled)
        assertTrue(raw.extensions.networkLogEnabled)
    }

    @Test
    fun `ice aktarim mevcut font dosyasini korur ama gizlilik bayraklarini yine kapatir`() {
        val font = temporaryFolder.newFile("kullanici-font.ttf").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val raw = SettingsBackup(
            translation = TranslationSettingsBackupDto(
                imageSendingEnabled = true,
                imageSendingConsent = true,
                overlayFont = "CUSTOM",
                customFontPath = font.absolutePath,
                customFontName = "Kullanici Font",
            ),
            extensions = ExtensionsBackupDto(networkLogEnabled = true),
        )
        val sanitized = sanitizeImportedBackup(raw)
        assertEquals(font.absolutePath, sanitized.translation.customFontPath)
        assertEquals("Kullanici Font", sanitized.translation.customFontName)
        assertEquals("CUSTOM", sanitized.translation.overlayFont)
        assertFalse(sanitized.translation.imageSendingEnabled)
        assertFalse(sanitized.translation.imageSendingConsent)
        assertFalse(sanitized.extensions.networkLogEnabled)
    }

    @Test
    fun `baloncuk disi yazi anahtari yedekte geriye uyumludur`() {
        // Eski yedek: alan yok -> varsayilan kapali.
        val old = """{"translation":{"translateSfx":true}}"""
        assertFalse(decodeSettingsBackup(old).translation.translateFreeText)
        // Yeni yedek: alan korunur.
        val json = encodeSettingsBackup(
            SettingsBackup(
                translation = TranslationSettingsBackupDto(
                    translateSfx = true,
                    translateFreeText = true,
                ),
            ),
        )
        assertTrue(decodeSettingsBackup(json).translation.translateFreeText)
    }
}
