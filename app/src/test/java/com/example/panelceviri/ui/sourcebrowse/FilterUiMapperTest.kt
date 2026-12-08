package com.example.panelceviri.ui.sourcebrowse

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FilterUiMapperTest {

    @Test
    fun `tum tipler ui modeline donusur`() {
        val filters = FilterList(
            Filter.Header("Başlık"),
            Filter.Separator(),
            object : Filter.Select<String>("Tür", arrayOf("Aksiyon", "Dram"), 1) {},
            object : Filter.CheckBox("Tamamlandı", true) {},
            object : Filter.TriState("Durum", Filter.TriState.STATE_INCLUDE) {},
            object : Filter.Text("Yıl", "2024") {},
            object : Filter.Sort(
                "Sırala",
                arrayOf("Ad", "Tarih"),
                Filter.Sort.Selection(1, false),
            ) {},
            object : Filter.Group<Filter<*>>(
                "Grup",
                listOf(object : Filter.Text("İç metin", "x") {}),
            ) {},
        )

        val ui = FilterUiMapper.toUi(filters)

        assertTrue(ui[0] is FilterUiItem.Header)
        assertTrue(ui[1] is FilterUiItem.Separator)

        val select = ui[2] as FilterUiItem.Select
        assertEquals(listOf("Aksiyon", "Dram"), select.values)
        assertEquals(1, select.selectedIndex)

        assertTrue((ui[3] as FilterUiItem.CheckBox).checked)
        assertEquals(Filter.TriState.STATE_INCLUDE, (ui[4] as FilterUiItem.TriState).state)
        assertEquals("2024", (ui[5] as FilterUiItem.Text).value)

        val sort = ui[6] as FilterUiItem.Sort
        assertEquals(1, sort.selectedIndex)
        assertFalse(sort.ascending)

        val group = ui[7] as FilterUiItem.Group
        assertEquals("x", (group.children.single() as FilterUiItem.Text).value)
    }

    @Test
    fun `ui degerleri orijinal filtrelere geri yazilir`() {
        val select = object : Filter.Select<String>("Tür", arrayOf("A", "B"), 0) {}
        val checkBox = object : Filter.CheckBox("Onay", false) {}
        val triState = object : Filter.TriState("Durum", Filter.TriState.STATE_IGNORE) {}
        val text = object : Filter.Text("Metin", "") {}
        val sort = object : Filter.Sort(
            "Sırala",
            arrayOf("Ad", "Tarih"),
            Filter.Sort.Selection(0, true),
        ) {}
        val inner = object : Filter.Text("İç", "a") {}
        val group = object : Filter.Group<Filter<*>>("Grup", listOf(inner)) {}
        val filters = FilterList(select, checkBox, triState, text, sort, group)

        var ui = FilterUiMapper.toUi(filters)
        ui = ui.map { item ->
            when (item) {
                is FilterUiItem.Select -> item.copy(selectedIndex = 1)
                is FilterUiItem.CheckBox -> item.copy(checked = true)
                is FilterUiItem.TriState -> item.copy(state = Filter.TriState.STATE_EXCLUDE)
                is FilterUiItem.Text -> item.copy(value = "yeni")
                is FilterUiItem.Sort -> item.copy(selectedIndex = 1, ascending = false)
                else -> item
            }
        }
        ui = FilterUiMapper.update(ui, listOf(5, 0)) { child ->
            (child as FilterUiItem.Text).copy(value = "iç yeni")
        }

        FilterUiMapper.applyTo(ui, filters)

        assertEquals(1, select.state)
        assertTrue(checkBox.state)
        assertEquals(Filter.TriState.STATE_EXCLUDE, triState.state)
        assertEquals("yeni", text.state)
        assertEquals(Filter.Sort.Selection(1, false), sort.state)
        assertEquals("iç yeni", inner.state)
    }

    @Test
    fun `string disi select degerleri toString ile gosterilir`() {
        val select = object : Filter.Select<Int>("Sayı", arrayOf(1, 2), 0) {}

        val ui = FilterUiMapper.toUi(FilterList(select)).single() as FilterUiItem.Select
        assertEquals(listOf("1", "2"), ui.values)

        FilterUiMapper.applyTo(listOf(ui.copy(selectedIndex = 1)), FilterList(select))
        assertEquals(1, select.state)
    }

    @Test
    fun `sort state null cokmeden korunur`() {
        val sort = object : Filter.Sort("Sırala", arrayOf("A", "B"), null) {}

        val ui = FilterUiMapper.toUi(FilterList(sort)).single() as FilterUiItem.Sort
        assertNull(ui.selectedIndex)
        assertTrue(ui.ascending)

        FilterUiMapper.applyTo(listOf(ui), FilterList(sort))
        assertNull(sort.state)

        FilterUiMapper.applyTo(
            listOf(ui.copy(selectedIndex = 1, ascending = false)),
            FilterList(sort),
        )
        assertEquals(Filter.Sort.Selection(1, false), sort.state)
    }

    @Test
    fun `ic ice grup duz listeye acilir ve guncellenir`() {
        val inner = object : Filter.Text("İç", "a") {}
        val nested = object : Filter.Group<Filter<*>>(
            "Alt grup",
            listOf(object : Filter.CheckBox("Kutu", false) {}),
        ) {}
        val group = object : Filter.Group<Filter<*>>("Grup", listOf(inner, nested)) {}
        val filters = FilterList(group)

        var ui = FilterUiMapper.toUi(filters)
        val rows = FilterUiMapper.flatten(ui)
        assertEquals(4, rows.size)
        assertEquals(listOf(0, 1, 1, 2), rows.map { it.depth })

        ui = FilterUiMapper.update(ui, listOf(0, 1, 0)) { child ->
            (child as FilterUiItem.CheckBox).copy(checked = true)
        }
        FilterUiMapper.applyTo(ui, filters)

        val nestedChild = nested.state.single() as Filter.CheckBox
        assertTrue(nestedChild.state)
    }

    @Test
    fun `uyumsuz yapi cokmeden atlanir`() {
        val text = object : Filter.Text("Metin", "a") {}
        val filters = FilterList(text)

        FilterUiMapper.applyTo(listOf(FilterUiItem.CheckBox("Farklı", true)), filters)

        assertEquals("a", text.state)
    }
}
