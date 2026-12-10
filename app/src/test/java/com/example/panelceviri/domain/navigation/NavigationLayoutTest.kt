package com.example.panelceviri.domain.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationLayoutTest {

    @Test
    fun `varsayilan duzen dort artı Daha fazla uretir`() {
        val layout = resolveBottomBarLayout(NavigationPreferences.DEFAULTS)
        assertEquals(
            listOf(
                BottomBarSlot.Tab(MainTab.LIBRARY),
                BottomBarSlot.Tab(MainTab.HISTORY),
                BottomBarSlot.Tab(MainTab.SOURCES),
                BottomBarSlot.Tab(MainTab.DOWNLOADS),
                BottomBarSlot.More(listOf(MainTab.CAPTURE, MainTab.SETTINGS)),
            ),
            layout.slots,
        )
        assertEquals(listOf(MainTab.CAPTURE, MainTab.SETTINGS), layout.overflowTabs)
        assertTrue(layout.hasMore)
    }

    @Test
    fun `bes veya daha az gorunurde Daha fazla yok`() {
        val five = NavigationPreferences.DEFAULTS.withVisible(MainTab.CAPTURE, false)
        val layout5 = resolveBottomBarLayout(five)
        assertEquals(5, layout5.slots.size)
        assertFalse(layout5.hasMore)
        assertEquals(
            listOf(MainTab.LIBRARY, MainTab.HISTORY, MainTab.SOURCES, MainTab.DOWNLOADS, MainTab.SETTINGS),
            layout5.directTabs,
        )

        val two = NavigationPreferences(
            visible = setOf(MainTab.LIBRARY, MainTab.SETTINGS),
        )
        val layout2 = resolveBottomBarLayout(two)
        assertEquals(listOf(MainTab.LIBRARY, MainTab.SETTINGS), layout2.directTabs)
        assertFalse(layout2.hasMore)
    }

    @Test
    fun `Ayarlar gizlenemez her kosulda gorunur kalir`() {
        val prefs = NavigationPreferences(
            visible = setOf(MainTab.LIBRARY, MainTab.SOURCES),
        )
        assertTrue(MainTab.SETTINGS in prefs.sanitized().visible)
        val layout = resolveBottomBarLayout(prefs)
        assertTrue(MainTab.SETTINGS in layout.directTabs)
        // Kapatma istegi de engellenir.
        assertTrue(MainTab.SETTINGS in prefs.withVisible(MainTab.SETTINGS, false).visible)
    }

    @Test
    fun `sira degisimi yerlesime yansir`() {
        val reversed = NavigationPreferences(
            order = DEFAULT_MAIN_TAB_ORDER.reversed(),
            visible = MainTab.entries.toSet(),
        )
        val layout = resolveBottomBarLayout(reversed)
        assertEquals(
            listOf(MainTab.SETTINGS, MainTab.CAPTURE, MainTab.DOWNLOADS, MainTab.SOURCES),
            layout.directTabs,
        )
        assertEquals(listOf(MainTab.HISTORY, MainTab.LIBRARY), layout.overflowTabs)
    }

    @Test
    fun `sanitize eksik ve tekrarli sirayi tamamlar`() {
        val sanitized = sanitizeNavigationOrder(
            listOf(MainTab.SETTINGS, MainTab.LIBRARY, MainTab.SETTINGS),
        )
        assertEquals(6, sanitized.size)
        assertEquals(MainTab.SETTINGS, sanitized[0])
        assertEquals(MainTab.LIBRARY, sanitized[1])
        assertEquals(
            listOf(MainTab.HISTORY, MainTab.SOURCES, MainTab.DOWNLOADS, MainTab.CAPTURE),
            sanitized.drop(2),
        )
        assertEquals(DEFAULT_MAIN_TAB_ORDER, sanitizeNavigationOrder(emptyList()))
    }

    @Test
    fun `rozet toplama Daha fazla toplamini ve satir degerini verir`() {
        val layout = resolveBottomBarLayout(NavigationPreferences.DEFAULTS)
        val badges = mapOf(
            MainTab.DOWNLOADS to 2,
            MainTab.CAPTURE to 0,
            MainTab.SETTINGS to 3,
        )
        val moreSlot = layout.slots.last()
        assertEquals(3, bottomBarBadgeFor(layout, moreSlot, badges))
        val downloadsSlot = layout.slots.filterIsInstance<BottomBarSlot.Tab>()
            .first { it.tab == MainTab.DOWNLOADS }
        assertEquals(2, bottomBarBadgeFor(layout, downloadsSlot, badges))
        assertEquals(0, bottomBarBadgeFor(layout, moreSlot, emptyMap()))
    }

    @Test
    fun `sekme tasima basa sona ve komsu indexe calisir`() {
        val order = DEFAULT_MAIN_TAB_ORDER
        assertEquals(
            listOf(MainTab.CAPTURE, MainTab.LIBRARY, MainTab.HISTORY, MainTab.SOURCES, MainTab.DOWNLOADS, MainTab.SETTINGS),
            moveMainTab(order, MainTab.CAPTURE, 0),
        )
        assertEquals(
            listOf(MainTab.LIBRARY, MainTab.HISTORY, MainTab.SOURCES, MainTab.DOWNLOADS, MainTab.SETTINGS, MainTab.CAPTURE),
            moveMainTab(order, MainTab.CAPTURE, 99),
        )
        assertEquals(order, moveMainTab(order, MainTab.HISTORY, 1))
        assertEquals(order, moveMainTab(order, MainTab.LIBRARY, -3))
    }
}
