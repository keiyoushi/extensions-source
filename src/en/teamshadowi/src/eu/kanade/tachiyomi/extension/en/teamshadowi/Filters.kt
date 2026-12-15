package eu.kanade.tachiyomi.extension.en.teamshadowi

import eu.kanade.tachiyomi.source.model.Filter

open class UriPartFilter(displayName: String, private val vals: Array<Pair<String, String>>) : Filter.Select<String>(displayName, vals.map { it.first }.toTypedArray()) {
    fun toUriPart() = vals[state].second
}

class SortFilter :
    UriPartFilter(
        "Sort By",
        arrayOf(
            "Rating" to "rating",
            "Latest" to "created",
            "Views" to "views",
            "Title" to "title",
        ),
    )

class GenreFilter :
    UriPartFilter(
        "Genre",
        arrayOf(
            "All" to "all",
            "Action" to "action",
            "Adventure" to "adventure",
            "Comedy" to "comedy",
            "Drama" to "drama",
            "Ecchi" to "ecchi",
            "Fantasy" to "fantasy",
            "Isekai" to "isekai",
            "Romance" to "romance",
        ),
    )
