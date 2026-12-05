package com.example.panelceviri.domain.reader

/** Okuyucuya özel kullanıcı tercihleri. */
interface ReaderSettingsStore {

    suspend fun themeMode(): ReaderThemeMode

    suspend fun setThemeMode(mode: ReaderThemeMode)
}
