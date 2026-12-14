package com.example.panelceviri.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.example.panelceviri.domain.theme.AppPalette
import com.example.panelceviri.domain.theme.ThemeMode
import com.example.panelceviri.domain.theme.ThemePreferences
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ThemePreferencesStoreTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private lateinit var scope: CoroutineScope
    private lateinit var store: ThemePreferencesStore

    @Before
    fun setUp() {
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val file = File(temporaryFolder.root, "theme-preferences.preferences_pb")
        val dataStore: DataStore<Preferences> = PreferenceDataStoreFactory.create(scope = scope) { file }
        store = ThemePreferencesStore(dataStore)
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun `bos kayit varsayilanlari doner`() = runBlocking {
        assertEquals(ThemePreferences.DEFAULTS, store.preferences.first())
    }

    @Test
    fun `mod palet ve AMOLED roundtrip calisir`() = runBlocking {
        for (mode in ThemeMode.entries) {
            for (palette in AppPalette.entries) {
                for (amoled in listOf(false, true)) {
                    val value = ThemePreferences(mode, palette, amoled)
                    store.save(value)
                    assertEquals(value, store.preferences.first())
                }
            }
        }
    }

    @Test
    fun `sifirlama varsayilanlara doner`() = runBlocking {
        store.save(ThemePreferences(ThemeMode.DARK, AppPalette.ROSE, amoledBlack = true))
        store.reset()
        assertEquals(ThemePreferences.DEFAULTS, store.preferences.first())
    }
}
