package eu.kanade.tachiyomi.extension.en.magusmanga

import eu.kanade.tachiyomi.source.model.Filter

open class SelectFilter(name: String, private val options: List<Pair<String, String?>>) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    val value get() = options[state].second
}

private val SORT_OPTIONS = listOf(
    "Latest" to "latest",
    "Popular" to "popular",
    "Newest" to "newest",
    "Alphabetical" to "alphabetical",
)

class SortFilter(default: String) :
    Filter.Sort(
        "Sort by",
        SORT_OPTIONS.map { it.first }.toTypedArray(),
        Selection(SORT_OPTIONS.indexOfFirst { it.second == default }, false),
    ) {
    val value get() = SORT_OPTIONS[state!!.index].second
    val order get() = if (state!!.ascending) "asc" else "desc"
}

class StatusFilter :
    SelectFilter(
        "Status",
        listOf(
            "All" to null,
            "Ongoing" to "ONGOING",
            "Completed" to "COMPLETED",
            "Hiatus" to "HIATUS",
            "Cancelled" to "CANCELLED",
            "Dropped" to "DROPPED",
            "Mass released" to "MASS_RELEASED",
            "Coming soon" to "COMING_SOON",
        ),
    )

class TypeFilter :
    SelectFilter(
        "Type",
        listOf(
            "All" to null,
            "Manga" to "MANGA",
            "Manhua" to "MANHUA",
            "Manhwa" to "MANHWA",
        ),
    )

class GenreFilter(genres: List<Pair<String, String?>>) : SelectFilter("Genre", listOf("All" to null) + genres)
