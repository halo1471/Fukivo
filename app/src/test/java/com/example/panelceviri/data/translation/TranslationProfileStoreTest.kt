package com.example.panelceviri.data.translation

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.panelceviri.domain.translation.ApiKeyUpdate
import com.example.panelceviri.domain.translation.EngineProfileDraft
import com.example.panelceviri.domain.translation.TranslationEngineType
import java.io.File
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
class TranslationProfileStoreTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private lateinit var scope: CoroutineScope
    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var store: TranslationProfileStore
    private lateinit var secretKey: SecretKey

    @Before
    fun setUp() {
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val file = File(temporaryFolder.root, "translation-profiles.preferences_pb")
        dataStore = PreferenceDataStoreFactory.create(scope = scope) { file }
        secretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        store = TranslationProfileStore(dataStore, AesGcmSecretCipher(secretKey))
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun draft(key: ApiKeyUpdate = ApiKeyUpdate.Replace("gizli-anahtar-123")) =
        EngineProfileDraft(
            name = "OpenAI",
            type = TranslationEngineType.OPENAI,
            baseUrl = "https://api.openai.com/v1",
            model = "gpt-4o-mini",
            supportsVision = false,
            apiKeyUpdate = key,
        )

    @Test
    fun `profil sifreli saklanir ve anahtar duz metin gorunmez`() = runBlocking {
        val saved = store.upsert(draft())
        val loaded = store.getProfile(saved.id)
        assertEquals("gizli-anahtar-123", loaded?.apiKey)

        val raw = dataStore.data.first()[stringPreferencesKey("profiles_blob")].orEmpty()
        assertFalse(raw.contains("gizli-anahtar-123"))
        assertTrue(raw.contains(":"))
    }

    @Test
    fun `anahtar korunur ve temizlenebilir`() = runBlocking {
        val saved = store.upsert(draft())
        val kept = store.upsert(
            EngineProfileDraft(
                id = saved.id,
                name = "OpenAI 2",
                type = TranslationEngineType.OPENAI,
                baseUrl = "https://api.openai.com/v1",
                model = "gpt-4o-mini",
                supportsVision = false,
                apiKeyUpdate = ApiKeyUpdate.Keep,
            ),
        )
        assertEquals("gizli-anahtar-123", kept.apiKey)

        val cleared = store.upsert(
            EngineProfileDraft(
                id = saved.id,
                name = "OpenAI 3",
                type = TranslationEngineType.OPENAI,
                baseUrl = "https://api.openai.com/v1",
                model = "gpt-4o-mini",
                supportsVision = false,
                apiKeyUpdate = ApiKeyUpdate.Clear,
            ),
        )
        assertNull(cleared.apiKey)
    }

    @Test
    fun `profil silinir`() = runBlocking {
        val saved = store.upsert(draft())
        store.delete(saved.id)
        assertTrue(store.profiles.first().isEmpty())
    }

    @Test
    fun `bozuk blob cokme yerine bos liste doner`() = runBlocking {
        dataStore.edit { it[stringPreferencesKey("profiles_blob")] = "bozuk-veri" }
        assertTrue(store.profiles.first().isEmpty())
    }
}
