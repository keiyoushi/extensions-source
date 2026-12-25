package eu.kanade.tachiyomi.extension.en.toondex

import eu.kanade.tachiyomi.source.model.Filter

open class RouteFilter(name: String, private val options: List<Pair<String, String>>) : Filter.Select<String>(name, (listOf("Any") + options.map { it.first }).toTypedArray()) {
    val route get() = options.getOrNull(state - 1)?.second
}

class ListFilter :
    RouteFilter(
        "List",
        listOf(
            "Most viewed" to "most-view",
            "Best rated" to "best-rated",
            "Latest updates" to "latest-updates",
            "Ongoing" to "ongoing",
            "Completed" to "completed",
        ),
    )

class TypeFilter : RouteFilter("Type", listOf("Manhwa", "Manga").map { it to "categories/${it.lowercase()}" })

class GenreFilter : RouteFilter("Genre", GENRES.map { it to "genres/${it.lowercase().replace(' ', '-')}" })

private val GENRES = listOf(
    "Action",
    "Adult",
    "Adventure",
    "Comedy",
    "Crime",
    "Drama",
    "Ecchi",
    "Fantasy",
    "Harem",
    "Hentai",
    "Historical",
    "Horror",
    "Isekai",
    "Josei",
    "Martial Arts",
    "Mature",
    "Mystery",
    "Psychological",
    "Revenge",
    "Romance",
    "School Life",
    "Sci-Fi",
    "Seinen",
    "Slice of Life",
    "Smut",
    "Sports",
    "Supernatural",
    "Thriller",
    "Tragedy",
    "Uncensored",
    "Yuri",
)
