package eu.kanade.tachiyomi.extension.all.capibaratraductor

import eu.kanade.tachiyomi.source.model.Filter

class QueryFilter(title: String, val parameter: String, options: List<Pair<String, String?>>) : SelectFilter(title, options)

class ScanlatorFilter(title: String, options: List<Pair<String, String?>>) : SelectFilter(title, options)

class QueryCheckBox(title: String, val parameter: String, val value: String) : Filter.CheckBox(title)

class GenreOption(title: String, val value: String) : Filter.TriState(title)

class GenreFilter(title: String, genres: List<GenreOption>) : Filter.Group<GenreOption>(title, genres) {
    val included get() = state.filter { it.isIncluded() }.map { it.value }
    val excluded get() = state.filter { it.isExcluded() }.map { it.value }
}

class SortFilter(title: String, private val options: List<Pair<String, String>>) : Filter.Sort(title, options.map { it.first }.toTypedArray(), Selection(0, false)) {
    val order get() = options[state!!.index].second
    val direction get() = if (state!!.ascending) "asc" else "desc"
}

abstract class SelectFilter(title: String, private val options: List<Pair<String, String?>>) : Filter.Select<String>(title, options.map { it.first }.toTypedArray()) {
    val selected get() = options[state].second
}
