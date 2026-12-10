package com.example.panelceviri.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.panelceviri.domain.navigation.MainTab
import com.example.panelceviri.domain.navigation.NavigationPreferences
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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
class NavigationSettingsStoreTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private lateinit var scope: CoroutineScope
    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var store: NavigationSettingsStore

    @Before
    fun setUp() {
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val file = File(temporaryFolder.root, "navigation-settings.preferences_pb")
        dataStore = PreferenceDataStoreFactory.create(scope = scope) { file }
        store = NavigationSettingsStore(dataStore)
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun `bos kayit varsayilanlari doner`() = runBlocking {
        assertEquals(NavigationPreferences.DEFAULTS, store.preferences.first())
    }

    @Test
    fun `sira ve gorunurluk yazma okuma ve sifirlama calisir`() = runBlocking {
        val custom = NavigationPreferences(
            order = listOf(
                MainTab.SETTINGS,
                MainTab.LIBRARY,
                MainTab.HISTORY,
                MainTab.SOURCES,
                MainTab.DOWNLOADS,
                MainTab.CAPTURE,
            ),
            visible = setOf(MainTab.LIBRARY, MainTab.DOWNLOADS, MainTab.SETTINGS),
        )
        store.save(custom)
        assertEquals(custom.sanitized(), store.preferences.first())

        store.reset()
        assertEquals(NavigationPreferences.DEFAULTS, store.preferences.first())
    }

    @Test
    fun `Ayarlar gizli kaydedilse bile okumada gorunur kalir`() = runBlocking {
        store.save(
            NavigationPreferences(
                visible = setOf(MainTab.LIBRARY, MainTab.SOURCES),
            ),
        )
        assertTrue(MainTab.SETTINGS in store.preferences.first().visible)
    }

    @Test
    fun `bozuk JSON guvenli varsayilana duser`() = runBlocking {
        dataStore.edit { preferences ->
            preferences[stringPreferencesKey("tab_order_json")] = "{bozuk"
            preferences[stringPreferencesKey("tab_visible_json")] = "[bozuk"
        }
        assertEquals(NavigationPreferences.DEFAULTS, store.preferences.first())
    }
}
