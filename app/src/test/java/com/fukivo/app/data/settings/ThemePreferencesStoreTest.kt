package com.fukivo.app.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.fukivo.app.domain.settings.AppLanguage
import com.fukivo.app.domain.theme.AppPalette
import com.fukivo.app.domain.theme.DragonAccentMode
import com.fukivo.app.domain.theme.ThemeMode
import com.fukivo.app.domain.theme.ThemePreferences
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
    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var store: ThemePreferencesStore

    @Before
    fun setUp() {
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val file = File(temporaryFolder.root, "theme-preferences.preferences_pb")
        dataStore = PreferenceDataStoreFactory.create(scope = scope) { file }
        store = ThemePreferencesStore(dataStore)
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun `bos kayit varsayilanlari doner`() = runBlocking {
        assertEquals(ThemePreferences.DEFAULTS, store.preferences.first())
        val defaults = store.preferences.first()
        assertEquals(true, defaults.dragonBackgroundEnabled)
        assertEquals(DragonAccentMode.THEME, defaults.dragonAccentMode)
    }

    @Test
    fun `ejderha arka plan ve vurgu rengi roundtrip calisir`() = runBlocking {
        for (enabled in listOf(false, true)) {
            for (mode in DragonAccentMode.entries) {
                val value = ThemePreferences(
                    mode = ThemeMode.DARK,
                    palette = AppPalette.INK_PAPER,
                    dragonBackgroundEnabled = enabled,
                    dragonAccentMode = mode,
                )
                store.save(value)
                assertEquals(value, store.preferences.first())
            }
        }
    }

    @Test
    fun `ejderha alanlari olmayan eski json varsayilanlarla okunur`() = runBlocking {
        dataStore.edit { preferences ->
            preferences[stringPreferencesKey("theme_preferences_json")] =
                """{"mode":"LIGHT","palette":"ROSE","amoledBlack":true}"""
        }
        val loaded = store.preferences.first()
        assertEquals(true, loaded.dragonBackgroundEnabled)
        assertEquals(DragonAccentMode.THEME, loaded.dragonAccentMode)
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
    fun `uygulama dili roundtrip ve varsayilan sistem`() = runBlocking {
        assertEquals(AppLanguage.SYSTEM, store.appLanguage.first())
        for (language in AppLanguage.OPTIONS) {
            store.saveAppLanguage(language)
            assertEquals(language, store.appLanguage.first())
        }
        assertEquals(AppLanguage.EN, AppLanguage.fromStorage("en"))
        assertEquals(AppLanguage.TR, AppLanguage.fromStorage("tr"))
        assertEquals(AppLanguage.SYSTEM, AppLanguage.fromStorage("unknown"))
    }

    @Test
    fun `sifirlama varsayilanlara doner`() = runBlocking {
        store.save(ThemePreferences(ThemeMode.DARK, AppPalette.ROSE, amoledBlack = true))
        store.reset()
        assertEquals(ThemePreferences.DEFAULTS, store.preferences.first())
    }

    @Test
    fun `ozel tema rengi roundtrip ve eski json uyumlulugu calisir`() = runBlocking {
        val customColor = 0xFF123456.toInt()
        store.save(
            ThemePreferences(
                mode = ThemeMode.DARK,
                palette = AppPalette.CUSTOM,
                amoledBlack = false,
                customThemeColor = customColor,
            ),
        )
        val saved = store.preferences.first()
        assertEquals(AppPalette.CUSTOM, saved.palette)
        assertEquals(customColor, saved.customThemeColor)
        assertEquals(
            customColor,
            dataStore.data.first()[intPreferencesKey("custom_theme_color")],
        )

        dataStore.edit { preferences ->
            preferences.remove(intPreferencesKey("custom_theme_color"))
            preferences[stringPreferencesKey("theme_preferences_json")] =
                """{"mode":"LIGHT","palette":"ROSE","amoledBlack":true}"""
        }
        assertEquals(
            ThemePreferences(
                mode = ThemeMode.LIGHT,
                palette = AppPalette.ROSE,
                amoledBlack = true,
                customThemeColor = 0xFFDF0090.toInt(),
            ),
            store.preferences.first(),
        )
    }
}
