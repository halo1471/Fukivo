package com.example.panelceviri.domain.reader

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderThemeModeTest {

    @Test
    fun `system mode follows system setting`() {
        assertTrue(ReaderThemeMode.SYSTEM.isDark(systemDark = true))
        assertFalse(ReaderThemeMode.SYSTEM.isDark(systemDark = false))
    }

    @Test
    fun `light mode is never dark`() {
        assertFalse(ReaderThemeMode.LIGHT.isDark(systemDark = true))
        assertFalse(ReaderThemeMode.LIGHT.isDark(systemDark = false))
    }

    @Test
    fun `dark mode is always dark`() {
        assertTrue(ReaderThemeMode.DARK.isDark(systemDark = true))
        assertTrue(ReaderThemeMode.DARK.isDark(systemDark = false))
    }
}
