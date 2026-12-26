package eu.kanade.tachiyomi.extension.en.underdogsscans

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import okhttp3.HttpUrl

fun getFilters(genres: List<GenreDto>?) = FilterList(
    listOfNotNull(
        SortFilter(),
        genres?.let(::GenreFilter),
        TypeFilter(),
        StatusFilter(),
    ),
)

abstract class SelectFilter(
    name: String,
    private val parameter: String,
    private val options: List<Pair<String, String?>>,
) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    fun addTo(url: HttpUrl.Builder) {
        options[state].second?.let { url.addQueryParameter(parameter, it) }
    }
}

class SortFilter :
    SelectFilter(
        "Sort",
        "sort",
        listOf(
            "Latest" to null,
            "Top rated" to "rating_desc",
            "Title A-Z" to "title_asc",
            "Title Z-A" to "title_desc",
            "Newest" to "created_desc",
            "Oldest" to "created_asc",
        ),
    )

class GenreFilter(genres: List<GenreDto>) : SelectFilter("Genre", "genre", listOf("All genres" to null) + genres.map { it.name to it.slug })

class TypeFilter :
    SelectFilter(
        "Type",
        "type",
        listOf(
            "Any type" to null,
            "Manga" to "manga",
            "Manhwa" to "manhwa",
            "Manhua" to "manhua",
            "Webtoon" to "webtoon",
        ),
    )

class StatusFilter :
    SelectFilter(
        "Status",
        "status",
        listOf(
            "Any status" to null,
            "Ongoing" to "ongoing",
            "Completed" to "completed",
            "Hiatus" to "hiatus",
            "Dropped" to "dropped",
        ),
    )
