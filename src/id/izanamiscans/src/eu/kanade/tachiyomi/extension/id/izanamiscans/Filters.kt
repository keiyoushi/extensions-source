package eu.kanade.tachiyomi.extension.id.izanamiscans

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList

fun getFilters(genres: List<GenreDto>?) = FilterList(
    listOfNotNull(SortFilter(), StatusFilter(), FormatFilter(), TypeFilter(), genres?.let(::GenreFilter)),
)

open class OptionFilter(name: String, val parameter: String, private val options: List<Pair<String, String>>, state: Int = 0) : Filter.Select<String>(name, options.map { it.first }.toTypedArray(), state) {
    val selected get() = options[state].second
}

class SortFilter(state: Int = 0) :
    OptionFilter(
        "Urutkan",
        "browse_sort",
        listOf(
            "Latest Update" to "latest_update",
            "Populer" to "popular",
            "New Series" to "new_series",
            "Rating" to "rating",
            "A-Z" to "az",
        ),
        state,
    ) {
    companion object {
        val POPULAR = FilterList(SortFilter(1))
        val LATEST = FilterList(SortFilter(0))
    }
}

class StatusFilter :
    OptionFilter(
        "Status",
        "browse_status",
        listOf(
            "All Status" to "",
            "Ongoing" to "ongoing",
            "Completed" to "completed",
            "Hiatus" to "hiatus",
            "Cancelled" to "cancelled",
        ),
    )

class FormatFilter :
    OptionFilter(
        "Format",
        "browse_format",
        listOf(
            "All Format" to "",
            "Manga" to "manga",
            "Manhwa" to "manhwa",
            "Manhua" to "manhua",
            "Lainnya" to "other",
        ),
    )

class TypeFilter :
    OptionFilter(
        "Type",
        "browse_type",
        listOf(
            "All Type" to "all",
            "Mirror" to "mirror",
            "Project" to "project",
        ),
    )

class GenreFilter(genres: List<GenreDto>) : Filter.Group<GenreCheckBox>("Genres", genres.map { GenreCheckBox(it.name, it.slug) }) {
    val selected get() = state.filter { it.state }.map { it.slug }
}

class GenreCheckBox(name: String, val slug: String) : Filter.CheckBox(name)
