package eu.kanade.tachiyomi.extension.en.mangamikan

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
        "Sort by",
        "sort",
        listOf(
            "Recently updated" to "updated",
            "Recently added" to "added",
            "Most viewed" to "popular",
            "Most chapters" to "chapters",
            "Title A-Z" to "title",
            "Title Z-A" to "title_desc",
        ),
        state,
    ) {
    companion object {
        const val POPULAR = 2
    }
}

class StatusFilter :
    SelectFilter(
        "Status",
        "status",
        listOf(
            "Any status" to "",
            "Ongoing" to "ongoing",
            "Completed" to "completed",
            "Hiatus" to "hiatus",
        ),
    )

class GenreFilter(genres: Map<String, String>) : SelectFilter("Genre", "genre", genres.toList())
