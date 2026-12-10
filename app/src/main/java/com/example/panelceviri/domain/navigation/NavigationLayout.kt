package com.example.panelceviri.domain.navigation

/** Alt gezinmedeki altı ana sekme. */
enum class MainTab {
    LIBRARY,
    HISTORY,
    SOURCES,
    DOWNLOADS,
    CAPTURE,
    SETTINGS,
}

/** Varsayılan sekme sırası ve görünürlüğü (hepsi görünür). */
val DEFAULT_MAIN_TAB_ORDER: List<MainTab> = listOf(
    MainTab.LIBRARY,
    MainTab.HISTORY,
    MainTab.SOURCES,
    MainTab.DOWNLOADS,
    MainTab.CAPTURE,
    MainTab.SETTINGS,
)

/** Gezinme tercihleri: sekme sırası + görünürlük. SETTINGS sanitize ile zorlanır. */
data class NavigationPreferences(
    val order: List<MainTab> = DEFAULT_MAIN_TAB_ORDER,
    val visible: Set<MainTab> = MainTab.entries.toSet(),
) {
    fun sanitized(): NavigationPreferences = NavigationPreferences(
        order = sanitizeNavigationOrder(order),
        visible = sanitizeVisibleTabs(visible),
    )

    fun withVisible(tab: MainTab, isVisible: Boolean): NavigationPreferences {
        val cleanVisible = sanitizeVisibleTabs(visible)
        val nextVisible = if (isVisible) cleanVisible + tab else cleanVisible - tab
        return copy(visible = sanitizeVisibleTabs(nextVisible))
    }

    companion object {
        val DEFAULTS: NavigationPreferences = NavigationPreferences()
    }
}

/** Sırayı temizler: tekiller korunur, eksik sekmeler varsayılan sırayla sona eklenir. */
fun sanitizeNavigationOrder(input: List<MainTab>): List<MainTab> {
    val distinct = input.distinct()
    if (distinct.size == MainTab.entries.size) return distinct
    return distinct + DEFAULT_MAIN_TAB_ORDER.filter { it !in distinct }
}

/** Görünürlüğü temizler: SETTINGS her zaman görünür kalır. */
fun sanitizeVisibleTabs(input: Set<MainTab>): Set<MainTab> {
    val known = input.intersect(MainTab.entries.toSet())
    return known + MainTab.SETTINGS
}

/** Alt çubuk yuvası: doğrudan sekme veya "Daha fazla" taşması. */
sealed interface BottomBarSlot {
    data class Tab(val tab: MainTab) : BottomBarSlot
    data class More(val tabs: List<MainTab>) : BottomBarSlot
}

data class BottomBarLayout(
    val slots: List<BottomBarSlot>,
    val overflowTabs: List<MainTab> = emptyList(),
) {
    val hasMore: Boolean get() = overflowTabs.isNotEmpty()
    val directTabs: List<MainTab>
        get() = slots.filterIsInstance<BottomBarSlot.Tab>().map { it.tab }
}

/**
 * Alt çubuk yerleşimini çözer:
 * - Görünür sekme ≤ 5 ise hepsi doğrudan görünür ("Daha fazla" yok).
 * - Görünür sekme > 5 ise ilk 4 doğrudan, kalanlar "Daha fazla" içinde.
 */
fun resolveBottomBarLayout(preferences: NavigationPreferences): BottomBarLayout {
    val sanitized = preferences.sanitized()
    val visibleOrdered = sanitized.order.filter { it in sanitized.visible }
    if (visibleOrdered.size <= MAX_VISIBLE_SLOTS) {
        return BottomBarLayout(
            slots = visibleOrdered.map { BottomBarSlot.Tab(it) },
            overflowTabs = emptyList(),
        )
    }
    val direct = visibleOrdered.take(DIRECT_SLOTS_WITH_MORE)
    val overflow = visibleOrdered.drop(DIRECT_SLOTS_WITH_MORE)
    return BottomBarLayout(
        slots = direct.map { BottomBarSlot.Tab(it) } + BottomBarSlot.More(overflow),
        overflowTabs = overflow,
    )
}

/** Tek sekmenin veya "Daha fazla" toplamının rozet değeri. */
fun bottomBarBadgeFor(
    layout: BottomBarLayout,
    slot: BottomBarSlot,
    badges: Map<MainTab, Int>,
): Int = when (slot) {
    is BottomBarSlot.Tab -> badges[slot.tab] ?: 0
    is BottomBarSlot.More -> slot.tabs.sumOf { badges[it] ?: 0 }
}

/** Sekmeyi hedef indexe taşır (saf). */
fun moveMainTab(
    order: List<MainTab>,
    tab: MainTab,
    targetIndex: Int,
): List<MainTab> {
    val sanitized = sanitizeNavigationOrder(order)
    val fromIndex = sanitized.indexOf(tab)
    if (fromIndex < 0) return sanitized
    val target = targetIndex.coerceIn(0, sanitized.lastIndex)
    if (fromIndex == target) return sanitized
    val mutable = sanitized.toMutableList()
    val moved = mutable.removeAt(fromIndex)
    mutable.add(target, moved)
    return mutable.toList()
}

const val MAX_VISIBLE_SLOTS = 5
const val DIRECT_SLOTS_WITH_MORE = 4
