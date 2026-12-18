package eu.kanade.tachiyomi.extension.es.mangacrab

import eu.kanade.tachiyomi.source.model.Filter

open class OptionFilter(name: String, private val options: List<OptionDto>) : Filter.Select<String>(name, options.map { it.label }.toTypedArray()) {
    val selected: String get() = options[state].value
}

class FeedFilter(options: List<OptionDto>) : OptionFilter("Orden", options)

class RankingFilter(options: List<OptionDto>) : OptionFilter("Ranking", listOf(OptionDto("", "Sin ranking")) + options)

class StatusFilter(options: List<OptionDto>) : OptionFilter("Estado", listOf(OptionDto("", "Cualquier estado")) + options)

class OriginFilter(options: List<OptionDto>) : OptionFilter("Origen", listOf(OptionDto("", "Cualquier origen")) + options)

class GenreOption(name: String, val slug: String) : Filter.TriState(name)

class GenreFilter(genres: List<GenreOptionDto>) : Filter.Group<GenreOption>("Géneros", genres.map { GenreOption(it.name, it.slug) }) {
    val included: String get() = state.filter { it.isIncluded() }.joinToString(",") { it.slug }
    val excluded: String get() = state.filter { it.isExcluded() }.joinToString(",") { it.slug }
}
