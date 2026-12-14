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
import javax.crypto.AEADBadTagException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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
class KeystoreRecoveryTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private lateinit var scope: CoroutineScope
    private lateinit var dataStore: DataStore<Preferences>

    private class CorruptCipher : SecretCipher {
        var corrupt: Boolean = true
        var resetCalled: Boolean = false

        override fun encrypt(plain: String): String = "enc:$plain"

        override fun decrypt(encoded: String): String =
            if (corrupt) throw AEADBadTagException("tag uyumsuz") else encoded.removePrefix("enc:")

        override fun resetKey() {
            resetCalled = true
            corrupt = false
        }
    }

    @Before
    fun setUp() {
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val file = File(temporaryFolder.root, "keystore-recovery.preferences_pb")
        dataStore = PreferenceDataStoreFactory.create(scope = scope) { file }
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun `AEADBadTagException bozuk blob ve alias temizlenerek kurtarilir`() = runBlocking {
        val cipher = CorruptCipher()
        dataStore.edit { preferences ->
            preferences[stringPreferencesKey("profiles_blob")] = "enc:bozuk"
        }
        val store = TranslationProfileStore(dataStore, cipher)

        val profiles = store.profiles.first()
        assertEquals(emptyList<Any>(), profiles)
        assertTrue("resetKey cagrilmali", cipher.resetCalled)
        assertNull(
            "bozuk blob silinmeli",
            dataStore.data.first()[stringPreferencesKey("profiles_blob")],
        )

        // Kurtarma sonrası depo kullanılabilir: yeni profil yazılabilir ve okunabilir.
        val saved = store.upsert(
            EngineProfileDraft(
                name = "OpenAI",
                type = TranslationEngineType.OPENAI,
                baseUrl = "https://api.openai.com/v1",
                model = "gpt-4o-mini",
                supportsVision = false,
                apiKeyUpdate = ApiKeyUpdate.Replace("yeni-anahtar"),
            ),
        )
        assertEquals("yeni-anahtar", store.getProfile(saved.id)?.apiKey)
    }
}
