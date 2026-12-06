package eu.kanade.tachiyomi.extension.en.fropi

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.utils.firstInstanceOrNull

internal object FropiFilters {
    private val genreList = listOf(
        "Action", "Adult", "Adventure", "Comedy", "Drama", "Fantasy",
        "Gender Bender", "Harem", "Historical", "Horror", "Josei",
        "Martial Arts", "Mature", "Mystery", "Psychological", "Romance",
        "School Life", "Seinen", "Shoujo", "Shoujo Ai", "Shounen",
        "Shounen Ai", "Slice of Life", "Smut", "Supernatural", "Tragedy",
        "Yuri",
    )

    private class Genre(name: String) : Filter.CheckBox(name)

    private class GenreFilter : Filter.Group<Genre>("Genre", genreList.map(::Genre))

    private class StatusFilter :
        Filter.Select<String>(
            "Status",
            arrayOf("Any", "Ongoing", "Completed", "Hiatus", "Cancelled"),
        )

    private class TypeFilter :
        Filter.Select<String>(
            "Type",
            arrayOf("Any", "Manga", "Manhwa", "Manhua"),
        )

    private class SortFilter :
        Filter.Select<String>(
            "Sort by",
            arrayOf(
                "Popularity",
                "Views",
                "Latest",
                "Rating",
                "Chapters",
                "Updated",
                "Votes",
                "Likes",
                "Bookmarks",
            ),
        )

    fun getFilterList(): FilterList = FilterList(
        Filter.Header("Filters are applied together with the search text"),
        GenreFilter(),
        StatusFilter(),
        TypeFilter(),
        SortFilter(),
    )

    fun buildQuery(filters: FilterList): List<Pair<String, String>> = buildList {
        filters.firstInstanceOrNull<GenreFilter>()?.state
            ?.filter { it.state }
            ?.takeIf { it.isNotEmpty() }
            ?.let { add("genre" to it.joinToString { genre -> genre.name }) }

        filters.firstInstanceOrNull<StatusFilter>()?.state
            ?.takeIf { it > 0 }
            ?.let { add("status" to STATUS_VALUES[it]) }

        filters.firstInstanceOrNull<TypeFilter>()?.state
            ?.takeIf { it > 0 }
            ?.let { add("type" to TYPE_VALUES[it]) }

        filters.firstInstanceOrNull<SortFilter>()?.state
            ?.let { add("sort" to SORT_VALUES[it]) }
    }

    private val STATUS_VALUES = arrayOf("Any", "ongoing", "completed", "hiatus", "cancelled")
    private val TYPE_VALUES = arrayOf("Any", "manga", "manhwa", "manhua")
    private val SORT_VALUES = arrayOf(
        "popularity", "views", "latest", "rating", "chapters",
        "updated", "votes", "likes", "bookmarks",
    )
}
