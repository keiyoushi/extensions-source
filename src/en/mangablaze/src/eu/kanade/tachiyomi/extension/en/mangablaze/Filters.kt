package eu.kanade.tachiyomi.extension.en.mangablaze

import eu.kanade.tachiyomi.multisrc.madara.GenreRoute
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList

open class OptionFilter(name: String, val parameter: String, private val options: List<Pair<String, String>>) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    val selected get() = options[state].second
}

class SortFilter :
    OptionFilter(
        "Sort",
        "orderby",
        listOf(
            "Latest" to "",
            "Popular" to "popular",
            "Top rated" to "rating",
            "Newest" to "new",
            "A-Z" to "alphabet",
        ),
    )

class StatusFilter :
    OptionFilter(
        "Status",
        "status",
        listOf(
            "All" to "",
            "Ongoing" to "ongoing",
            "Completed" to "completed",
        ),
    )

class GenreFilter(genres: List<GenreRoute>) : OptionFilter("Genre", "genre", listOf("All" to "") + genres.map { it.name to it.slug })

fun getFilters(genres: List<GenreRoute>?) = FilterList(
    listOfNotNull(
        SortFilter(),
        StatusFilter(),
        genres?.let(::GenreFilter),
    ),
)
