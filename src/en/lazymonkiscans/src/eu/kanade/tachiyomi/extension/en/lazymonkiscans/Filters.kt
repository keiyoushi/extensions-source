package eu.kanade.tachiyomi.extension.en.lazymonkiscans

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList

class GenreFilter(private val genres: List<String>) : Filter.Select<String>("Genre", (listOf("All") + genres).toTypedArray()) {
    val selected: String? get() = genres.getOrNull(state - 1)
}

fun getFilters(genres: List<String>) = FilterList(listOfNotNull(genres.takeIf { it.isNotEmpty() }?.let(::GenreFilter)))
