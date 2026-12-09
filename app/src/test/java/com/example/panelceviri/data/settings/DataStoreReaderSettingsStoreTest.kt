package com.example.panelceviri.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.panelceviri.domain.reader.ReaderReadingMode
import com.example.panelceviri.domain.reader.ReaderSeriesKey
import com.example.panelceviri.domain.reader.ReaderSettings
import com.example.panelceviri.domain.reader.ReaderSettingsOverride
import com.example.panelceviri.domain.reader.ReaderThemeMode
import java.io.File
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
class DataStoreReaderSettingsStoreTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private lateinit var scope: CoroutineScope
    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var store: DataStoreReaderSettingsStore

    @Before
    fun setUp() {
        scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val file = File(temporaryFolder.root, "reader-settings.preferences_pb")
        dataStore = PreferenceDataStoreFactory.create(scope = scope) { file }
        store = DataStoreReaderSettingsStore(dataStore)
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun `bos datastore varsayilanlari doner`() = runBlocking {
        assertEquals(ReaderSettings.DEFAULTS, store.observeGlobal().first())
        assertNull(store.observeSeriesOverride(ReaderSeriesKey.LocalFolder(1L)).first())
    }

    @Test
    fun `global ayar yazma okuma ve sifirlama calisir tema korunur`() = runBlocking {
        store.setThemeMode(ReaderThemeMode.DARK)
        val custom = ReaderSettings.DEFAULTS.copy(
            readingMode = ReaderReadingMode.PAGED_VERTICAL,
            minWidthPercent = 70,
            brightness = 0.25f,
        )
        store.saveGlobal(custom)
        assertEquals(custom.normalized(), store.observeGlobal().first())
        assertEquals(ReaderThemeMode.DARK, store.themeMode())

        store.resetGlobal()
        assertEquals(ReaderSettings.DEFAULTS, store.observeGlobal().first())
        assertEquals(ReaderThemeMode.DARK, store.themeMode())
    }

    @Test
    fun `seri override anahtar bazli saklanir ve yalniz o seri sifirlanir`() = runBlocking {
        val sourceKey = ReaderSeriesKey.Source("pkg.test", "https://x.test/manga")
        val folderKey = ReaderSeriesKey.LocalFolder(7L)
        val sourceOverride = ReaderSettingsOverride(readingMode = ReaderReadingMode.PAGED_RTL, brightness = 0.4f)
        val folderOverride = ReaderSettingsOverride(minWidthPercent = 60)
        store.saveSeriesOverride(sourceKey, sourceOverride)
        store.saveSeriesOverride(folderKey, folderOverride)

        assertEquals(sourceOverride, store.observeSeriesOverride(sourceKey).first())
        assertEquals(folderOverride, store.observeSeriesOverride(folderKey).first())

        store.resetSeries(sourceKey)
        assertNull(store.observeSeriesOverride(sourceKey).first())
        assertEquals(folderOverride, store.observeSeriesOverride(folderKey).first())

        // Bos override yazmak da kaydi siler.
        store.saveSeriesOverride(folderKey, ReaderSettingsOverride())
        assertNull(store.observeSeriesOverride(folderKey).first())
    }

    @Test
    fun `bozuk JSON varsayilanlara ve bos haritaya duser`() = runBlocking {
        val globalKey = stringPreferencesKey("reader_global_json")
        val seriesKey = stringPreferencesKey("reader_series_overrides_json")
        dataStore.edit { preferences ->
            preferences[globalKey] = "{bozuk"
            preferences[seriesKey] = "[bozuk"
        }
        assertEquals(ReaderSettings.DEFAULTS, store.observeGlobal().first())
        assertNull(store.observeSeriesOverride(ReaderSeriesKey.LocalFolder(3L)).first())
        assertTrue(store.observeSeriesOverride(ReaderSeriesKey.LocalFolder(3L)).first() == null)
    }
}
