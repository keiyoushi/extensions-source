@file:Suppress("SpellCheckingInspection")

package eu.kanade.tachiyomi.extension.pt.mangadash

import eu.kanade.tachiyomi.source.model.Filter

open class UriPartFilter(displayName: String, private val vals: List<Pair<String, String>>, state: Int = 0) : Filter.Select<String>(displayName, vals.map { it.first }.toTypedArray(), state) {
    fun toUriPart() = vals[state].second
}

class SortFilter(state: Int = 0) :
    UriPartFilter(
        "Ordenação",
        listOf(
            "Mais Recentes" to "recentes",
            "Mais Vistos" to "populares",
            "A-Z" to "alfabetica",
            "Melhor Avaliados" to "nota",
        ),
        state,
    )

class CategoryFilter(options: List<FilterOptionDto>) : UriPartFilter("Categoria", options.map { it.name to it.value })

class StatusFilter :
    UriPartFilter(
        "Status",
        listOf(
            "Todos" to "",
            "Em Lançamento" to "Em Lançamento",
            "Concluído" to "Concluído",
            "Em Hiato" to "Em hiato",
        ),
    )

class YearFilter(options: List<FilterOptionDto>) : UriPartFilter("Ano", options.map { it.name to it.value })

class Plus18Filter : Filter.CheckBox("+18 (Apenas Adulto)", false)
