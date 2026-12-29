package eu.kanade.tachiyomi.extension.en.manhwaz

import eu.kanade.tachiyomi.source.model.Filter

open class SelectFilter(name: String, private val options: List<Pair<String, String?>>) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    val value get() = options[state].second
}

class SortFilter :
    SelectFilter(
        "Sort by",
        listOf(
            "Default" to null,
            "Latest" to "latest",
            "Popular" to "popular",
            "Most viewed" to "views",
            "Rating" to "rating",
            "New" to "new",
        ),
    )

class StatusFilter :
    SelectFilter(
        "Status",
        listOf(
            "All" to null,
            "Ongoing" to "ongoing",
            "Completed" to "completed",
            "Hiatus" to "hiatus",
            "Cancelled" to "cancelled",
            "Upcoming" to "upcoming",
        ),
    )

class GenreFilter(genres: List<Pair<String, String>>) : SelectFilter("Genre", listOf("All" to null) + genres)
