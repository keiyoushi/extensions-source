package eu.kanade.tachiyomi.extension.all.toonsutra

import eu.kanade.tachiyomi.source.model.Filter

class GenreFilter(
    name: String,
    allLabel: String,
    private val genres: List<Pair<String, String>>,
) : Filter.Select<String>(name, arrayOf(allLabel) + genres.map { it.first }) {
    val selected get() = genres.getOrNull(state - 1)?.second
}
