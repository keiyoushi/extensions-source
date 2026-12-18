package eu.kanade.tachiyomi.extension.en.allporncomic

import eu.kanade.tachiyomi.source.model.Filter
import kotlinx.serialization.Serializable

@Serializable
class Genre(val id: Int, val name: String, val path: String)

class SortFilter(name: String, private val options: List<Pair<String, String>>) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    val value get() = options[state].second
}

class GenreFilter(name: String, allLabel: String, private val genres: List<Genre>) : Filter.Select<String>(name, arrayOf(allLabel) + genres.map(Genre::name)) {
    val value get() = genres.getOrNull(state - 1)
}
