package com.example.panelceviri.data.translation

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.panelceviri.domain.translation.TranslationMode
import com.example.panelceviri.domain.translation.TranslationSettings
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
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
class TranslationSettingsStoreTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private lateinit var scope: CoroutineScope
    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var store: TranslationSettingsStore

    @Before
    fun setUp() {
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val file = File(temporaryFolder.root, "translation-settings.preferences_pb")
        dataStore = PreferenceDataStoreFactory.create(scope = scope) { file }
        store = TranslationSettingsStore(dataStore)
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun `varsayilanlar dogru`() = runBlocking {
        val settings = store.settings.first()
        assertEquals(TranslationSettings.DEFAULTS, settings)
        assertEquals(TranslationMode.TEXT_ONLY, settings.mode)
        assertEquals("auto", settings.sourceLanguage)
        assertEquals("tr", settings.targetLanguage)
        assertFalse(settings.translateSfx)
        assertFalse(settings.imageSendingEnabled)
        assertTrue(settings.autoRetryFailedPagesAtEnd)
    }

    @Test
    fun `ayarlar kalici ve normalize edilir`() = runBlocking {
        store.update {
            it.copy(
                targetLanguage = "en",
                translateSfx = true,
                replaceSfx = true,
                overlayMinFontSize = 1f,
                overlayMaxFontSize = 99f,
            )
        }
        val loaded = store.settings.first()
        assertEquals("en", loaded.targetLanguage)
        assertTrue(loaded.translateSfx)
        assertTrue(loaded.replaceSfx)
        assertEquals(4f, loaded.overlayMinFontSize)
        assertEquals(32f, loaded.overlayMaxFontSize)

        store.update { it.copy(overlayMinFontSize = 30f, overlayMaxFontSize = 10f) }
        val clamped = store.settings.first()
        assertEquals(30f, clamped.overlayMinFontSize)
        assertEquals(30f, clamped.overlayMaxFontSize)
    }

    @Test
    fun `gorsel modu izin olmadan metne duser`() = runBlocking {
        store.update {
            it.copy(
                mode = TranslationMode.IMAGE_AND_TEXT,
                imageSendingEnabled = false,
                imageSendingConsent = false,
            )
        }
        assertEquals(TranslationMode.TEXT_ONLY, store.settings.first().mode)
    }

    @Test
    fun `bozuk json varsayilanlara doner`() = runBlocking {
        dataStore.edit {
            it[stringPreferencesKey("translation_settings_json")] = "{bozuk"
        }
        assertEquals(TranslationSettings.DEFAULTS, store.settings.first())
    }

    @Test
    fun `sifirlama calisir`() = runBlocking {
        store.update { it.copy(targetLanguage = "de") }
        store.reset()
        assertEquals("tr", store.settings.first().targetLanguage)
    }
}
