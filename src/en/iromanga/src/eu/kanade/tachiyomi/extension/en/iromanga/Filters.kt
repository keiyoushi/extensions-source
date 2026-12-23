package eu.kanade.tachiyomi.extension.en.iromanga

import eu.kanade.tachiyomi.source.model.Filter

abstract class SelectFilter(name: String, private val options: List<Pair<String, String?>>) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    val value get() = options[state].second
}

class SortFilter :
    SelectFilter(
        "Sort",
        listOf(
            "Score" to null,
            "Title" to "title",
            "Year" to "year",
        ),
    )

class TypeFilter :
    SelectFilter(
        "Type",
        listOf(
            "All" to null,
            "Manga" to "Manga",
            "Manhwa" to "Manhwa",
            "Manhua" to "Manhua",
        ),
    )

class StatusFilter :
    SelectFilter(
        "Status",
        listOf(
            "Any" to null,
            "Ongoing" to "Ongoing",
            "Completed" to "Completed",
            "Hiatus" to "Hiatus",
            "Cancelled" to "Cancelled",
            "Announced" to "Announced",
        ),
    )

class GenreFilter(genres: List<GenreDto>) : SelectFilter("Genre", listOf("Any" to null) + genres.map { it.name to it.slug })
