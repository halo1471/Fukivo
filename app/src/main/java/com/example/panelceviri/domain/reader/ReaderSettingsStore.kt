package com.example.panelceviri.domain.reader

import kotlinx.coroutines.flow.Flow

/** Okuyucu ayarları ve tema tercihi için saklama sözleşmesi. */
interface ReaderSettingsStore {

    suspend fun themeMode(): ReaderThemeMode

    suspend fun setThemeMode(mode: ReaderThemeMode)

    /** Genel (seri bağımsız) okuyucu ayarları. */
    fun observeGlobal(): Flow<ReaderSettings>

    /** Belirli bir seri için geçersiz kılma; kayıt yoksa null. */
    fun observeSeriesOverride(key: ReaderSeriesKey): Flow<ReaderSettingsOverride?>

    suspend fun saveGlobal(settings: ReaderSettings)

    /** [override] null veya tamamen boş ise seri kaydı silinir. */
    suspend fun saveSeriesOverride(key: ReaderSeriesKey, override: ReaderSettingsOverride?)

    suspend fun resetSeries(key: ReaderSeriesKey)

    suspend fun resetGlobal()
}
