package com.example.panelceviri.extension

import eu.kanade.tachiyomi.source.Source

/**
 * Cok dilli eklentilerde kaynak dillerini secmek icin saf mantik.
 *
 * Android'e bagimli degildir; birim testleriyle dogrulanir.
 * Dil degerleri normalize edilir: trim + kucuk harf, bos deger `all` sayilir.
 */
object ExtensionLanguages {

    /** Dil bilgisi olmayan kaynaklarin varsayilan degeri. */
    const val ALL = "all"

    fun normalize(raw: String?): String =
        raw?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: ALL

    /** Kaynaklarda gorulen diller, ilk gorulme sirasina gore tekil. */
    fun languagesOf(sources: List<Source>): List<String> =
        sources.map { normalize(it.lang) }.distinct()

    /** Her dildeki kaynak sayisi. */
    fun sourceCounts(sources: List<Source>): Map<String, Int> =
        sources.groupingBy { normalize(it.lang) }.eachCount()

    /**
     * Varsayilan secim: `tr` ve `en` varsa ikisi; hicbiri yoksa `all`;
     * o da yoksa ilk dil. Liste bossa secim de bostur.
     */
    fun defaultSelection(languages: List<String>): Set<String> {
        if (languages.isEmpty()) return emptySet()

        val preferred = PREFERRED.filter { it in languages }
        if (preferred.isNotEmpty()) return preferred.toSet()

        return setOf(if (ALL in languages) ALL else languages.first())
    }

    /**
     * Kayitli secimi gecerli dillerle sinirlar. Eklenti guncellenip diller
     * degisse bile sonuc (liste bos degilse) en az bir dil icerir.
     */
    fun resolveSelection(saved: Set<String>?, languages: List<String>): Set<String> {
        if (languages.isEmpty()) return emptySet()

        val available = languages.toSet()
        val valid = saved.orEmpty()
            .map { normalize(it) }
            .filter { it in available }
            .toSet()

        return valid.ifEmpty { defaultSelection(languages) }
    }

    /**
     * Yalnizca secili dillerin kaynaklari; ozgun sira korunur.
     * Secim bos ise (beklenmez) filtre uygulanmaz.
     */
    fun filterSources(sources: List<Source>, selected: Set<String>): List<Source> {
        val effective = selected.map { normalize(it) }.toSet()
        if (effective.isEmpty()) return sources

        return sources.filter { normalize(it.lang) in effective }
    }

    /** Son secili dil kaldirilamaz. */
    fun toggle(selected: Set<String>, language: String): Set<String> {
        val normalized = normalize(language)

        return when {
            normalized !in selected -> selected + normalized
            selected.size <= 1 -> selected
            else -> selected - normalized
        }
    }

    private val PREFERRED = listOf("tr", "en")
}
