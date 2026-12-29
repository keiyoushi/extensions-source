package eu.kanade.tachiyomi.extension.fr.toonkr

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList

abstract class SelectFilter(
    name: String,
    private val options: List<Pair<String, String>>,
) : Filter.Select<String>(name, options.map { it.second }.toTypedArray()) {
    val selected get() = options[state].first
}

class SortFilter : SelectFilter("Tri", SORTS) {
    companion object {
        private val SORTS = listOf(
            "popular" to "Populaire",
            "recent" to "Récents",
            "rating" to "Mieux notés",
        )
    }
}

class GenreFilter(categories: List<CategoryDto>) : SelectFilter("Genre", listOf("" to "Tous") + categories.map { it.genre to it.name })

fun getFilters(categories: List<CategoryDto>) = FilterList(
    SortFilter(),
    GenreFilter(categories),
)
