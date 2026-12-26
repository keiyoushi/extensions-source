package eu.kanade.tachiyomi.extension.en.spiderscans

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.HttpUrl

open class SelectFilter(
    name: String,
    private val parameter: String,
    private val options: List<Pair<String, String>>,
    state: Int = 0,
) : Filter.Select<String>(name, options.map { it.first }.toTypedArray(), state) {
    fun addTo(url: HttpUrl.Builder) {
        val value = options[state].second
        if (value.isNotEmpty()) url.addQueryParameter(parameter, value)
    }
}

class SortFilter(state: Int = 0) :
    SelectFilter(
        "Sort",
        "sort",
        listOf(
            "Latest Update" to "latest",
            "Most Popular" to "popular",
            "Highest Rated" to "rating",
            "Newly Added" to "new",
            "A-Z" to "az",
        ),
        state,
    ) {
    companion object {
        const val POPULAR = 1
    }
}

class StatusFilter :
    SelectFilter(
        "Status",
        "status",
        listOf(
            "All" to "",
            "Ongoing" to "ongoing",
            "Completed" to "completed",
            "Hiatus" to "hiatus",
        ),
    )

class TypeFilter :
    SelectFilter(
        "Type",
        "type",
        listOf(
            "All Types" to "",
            "Manga" to "manga",
            "Manhua" to "manhua",
            "Manhwa" to "manhwa",
        ),
    )

class GenreFilter(genres: Map<String, String>) : SelectFilter("Genre", "genre", listOf("All" to "") + genres.toList())
