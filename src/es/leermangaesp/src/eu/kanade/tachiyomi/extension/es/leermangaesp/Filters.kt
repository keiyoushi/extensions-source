package eu.kanade.tachiyomi.extension.es.leermangaesp

import eu.kanade.tachiyomi.source.model.Filter

class GenreCheckBox(name: String) : Filter.CheckBox(name)

class GenreFilter(genres: List<String>) : Filter.Group<GenreCheckBox>("Géneros", genres.map(::GenreCheckBox)) {
    val selected get() = state.filter { it.state }.map { it.name }
}

open class UriPartFilter(name: String, private val options: List<Pair<String, String?>>) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    fun toUriPart() = options[state].second
}

class TypeFilter :
    UriPartFilter(
        "Tipo",
        listOf(
            "Todos" to null,
            "Manga" to "Manga",
            "Manhwa" to "Manhwa",
            "Manhua" to "Manhua",
        ),
    )

class ChaptersFilter :
    UriPartFilter(
        "Capítulos",
        listOf(
            "Todos" to null,
            "10+ caps" to "10",
            "30+ caps" to "30",
            "50+ caps" to "50",
            "100+ caps" to "100",
        ),
    )
