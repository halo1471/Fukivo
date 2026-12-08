package com.example.panelceviri.ui.sourcebrowse

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList

/**
 * Kaynak filtresinin Compose tarafindaki degismez (immutable) temsili.
 *
 * Orijinal [Filter] nesneleri kaynakla paylasildigi icin dogrudan UI'da
 * tutulmaz; "Uygula" denince [FilterUiMapper.applyTo] ile geri yazilir.
 */
sealed interface FilterUiItem {
    val title: String

    data class Header(override val title: String) : FilterUiItem

    data class Separator(override val title: String) : FilterUiItem

    data class Select(
        override val title: String,
        val values: List<String>,
        val selectedIndex: Int,
    ) : FilterUiItem

    data class CheckBox(
        override val title: String,
        val checked: Boolean,
    ) : FilterUiItem

    data class TriState(
        override val title: String,
        val state: Int,
    ) : FilterUiItem

    data class Text(
        override val title: String,
        val value: String,
    ) : FilterUiItem

    data class Sort(
        override val title: String,
        val values: List<String>,
        /** null: kaynak varsayilani "secili degil" demektir; korunur. */
        val selectedIndex: Int?,
        val ascending: Boolean,
    ) : FilterUiItem

    data class Group(
        override val title: String,
        val children: List<FilterUiItem>,
    ) : FilterUiItem
}

/** Listede gosterilecek tek satir; [path] grup icindeki konumu belirtir. */
data class FilterRow(
    val path: List<Int>,
    val depth: Int,
    val item: FilterUiItem,
) {
    val key: String get() = path.joinToString("/") + ":" + item::class.simpleName
}

/**
 * [FilterList] <-> [FilterUiItem] donusumu.
 *
 * Ayni agac yapisinda paralel yuruyerek orijinal filtrelerin `state`
 * alanlarina geri yazar. Bilinmeyen veya uyumsuz tipler cokmeden atlanir.
 */
object FilterUiMapper {

    fun toUi(filters: FilterList): List<FilterUiItem> = filters.list.map(::toUi)

    fun toUi(filter: Filter<*>): FilterUiItem = when (filter) {
        is Filter.Header -> FilterUiItem.Header(filter.name)
        is Filter.Separator -> FilterUiItem.Separator(filter.name)
        is Filter.Select<*> -> FilterUiItem.Select(
            title = filter.name,
            // Select.values String disi eleman da tasiyabilir; toString() ile gosterilir.
            values = filter.values.map { it?.toString() ?: "" },
            selectedIndex = filter.selectedIndex(),
        )

        is Filter.CheckBox -> FilterUiItem.CheckBox(filter.name, filter.state)
        is Filter.TriState -> FilterUiItem.TriState(filter.name, filter.state)
        is Filter.Text -> FilterUiItem.Text(filter.name, filter.state)
        is Filter.Sort -> FilterUiItem.Sort(
            title = filter.name,
            values = filter.values.toList(),
            selectedIndex = filter.state?.index?.takeIf { it in filter.values.indices },
            ascending = filter.state?.ascending ?: true,
        )

        is Filter.Group<*> -> FilterUiItem.Group(
            title = filter.name,
            children = filter.state
                .filterIsInstance<Filter<*>>()
                .map(::toUi),
        )

        // Uzanti bilinmeyen bir Filter alt sinifi uretirse cokme yerine ayrac goster.
        else -> FilterUiItem.Separator(filter.name)
    }

    /** [items] icindeki degerleri [filters] agacina yazar. */
    fun applyTo(items: List<FilterUiItem>, filters: FilterList) {
        items.zip(filters.list).forEach { (item, filter) -> applyOne(item, filter) }
    }

    /** Agacta [path] konumundaki ogeyi [transform] ile degistirir. */
    fun update(
        items: List<FilterUiItem>,
        path: List<Int>,
        transform: (FilterUiItem) -> FilterUiItem,
    ): List<FilterUiItem> {
        if (path.isEmpty()) return items
        val index = path.first()
        return items.mapIndexed { itemIndex, item ->
            if (itemIndex != index) {
                item
            } else if (path.size == 1) {
                transform(item)
            } else if (item is FilterUiItem.Group) {
                item.copy(children = update(item.children, path.drop(1), transform))
            } else {
                item
            }
        }
    }

    /** Gruplari da acarak gosterim icin duz satir listesi uretir. */
    fun flatten(
        items: List<FilterUiItem>,
        path: List<Int> = emptyList(),
        depth: Int = 0,
    ): List<FilterRow> = items.flatMapIndexed { index, item ->
        val itemPath = path + index
        val row = FilterRow(itemPath, depth, item)
        if (item is FilterUiItem.Group) {
            listOf(row) + flatten(item.children, itemPath, depth + 1)
        } else {
            listOf(row)
        }
    }

    private fun applyOne(item: FilterUiItem, filter: Filter<*>) {
        when (item) {
            is FilterUiItem.Header, is FilterUiItem.Separator -> Unit

            is FilterUiItem.Select -> {
                if (filter is Filter.Select<*>) {
                    filter.state = if (filter.values.isEmpty()) {
                        0
                    } else {
                        item.selectedIndex.coerceIn(0, filter.values.lastIndex)
                    }
                }
            }

            is FilterUiItem.CheckBox -> {
                if (filter is Filter.CheckBox) filter.state = item.checked
            }

            is FilterUiItem.TriState -> {
                if (filter is Filter.TriState) filter.state = item.state
            }

            is FilterUiItem.Text -> {
                if (filter is Filter.Text) filter.state = item.value
            }

            is FilterUiItem.Sort -> {
                if (filter is Filter.Sort) {
                    filter.state = item.selectedIndex
                        ?.takeIf { it in filter.values.indices }
                        ?.let { Filter.Sort.Selection(it, item.ascending) }
                }
            }

            is FilterUiItem.Group -> {
                if (filter is Filter.Group<*>) {
                    val children = filter.state.filterIsInstance<Filter<*>>()
                    item.children.zip(children).forEach { (childItem, childFilter) ->
                        applyOne(childItem, childFilter)
                    }
                }
            }
        }
    }

    private fun Filter.Select<*>.selectedIndex(): Int =
        if (values.isEmpty()) 0 else state.coerceIn(0, values.lastIndex)
}
