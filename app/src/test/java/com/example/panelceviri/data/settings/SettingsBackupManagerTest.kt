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
    fun `eski yedekte yedek dedektor anahtari okunur mod anahtari null kalir`() {
        val json = """{"version":1,"detection":{"useFallbackDetector":true}}"""
        val decoded = decodeSettingsBackup(json)
        assertEquals(null, decoded.detection.pipelineMode)
        assertTrue(decoded.detection.useFallbackDetector)
        assertFalse(decoded.detection.includeTextFree)
    }

    @Test
    fun `yeni yedek algilama modu ve text_free tasir`() {
        val backup = SettingsBackup(
            detection = DetectionBackupDto(
                pipelineMode = "PADDLE_GROUPED",
                includeTextFree = true,
                useFallbackDetector = false,
            ),
        )
        val decoded = decodeSettingsBackup(encodeSettingsBackup(backup))
        assertEquals("PADDLE_GROUPED", decoded.detection.pipelineMode)
        assertTrue(decoded.detection.includeTextFree)
        assertFalse(decoded.detection.useFallbackDetector)
    }

    @Test
    fun `ice aktarma yeni profili anahtarsiz ekler`() = runBlocking {
        val dto = sampleProfile().toBackupDto()
        importProfilesInto(profileStore, listOf(dto))
        val loaded = profileStore.getProfile("profil-1")
        assertEquals("profil-1", loaded?.id)
        assertEquals(null, loaded?.apiKey)
    }
}
