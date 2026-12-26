package eu.kanade.tachiyomi.extension.en.mangahot

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.HttpUrl

interface UrlFilter {
    fun addToUrl(url: HttpUrl.Builder)
}

private val SORTS = listOf(
    "Latest update" to "latest",
    "Recently added" to "added",
    "Most viewed" to "views",
    "Most followed" to "follows",
    "Highest rated" to "rating",
    "Title (A-Z)" to "title",
    "Title (Z-A)" to "title_desc",
)

class SortFilter :
    Filter.Select<String>("Sort by", SORTS.map { it.first }.toTypedArray()),
    UrlFilter {
    override fun addToUrl(url: HttpUrl.Builder) {
        url.addQueryParameter("sort", SORTS[state].second)
    }
}

class TextFilter(name: String, private val parameter: String) :
    Filter.Text(name),
    UrlFilter {
    override fun addToUrl(url: HttpUrl.Builder) {
        if (state.isNotBlank()) url.addQueryParameter(parameter, state.trim())
    }
}

class CheckBoxOption(name: String, val value: String) : Filter.CheckBox(name)

class CheckBoxFilter(name: String, private val parameter: String, options: List<Pair<String, String>>) :
    Filter.Group<CheckBoxOption>(name, options.map { CheckBoxOption(it.first, it.second) }),
    UrlFilter {
    override fun addToUrl(url: HttpUrl.Builder) {
        url.addValues(parameter, state.filter { it.state }.map { it.value })
    }
}

class TriStateOption(name: String, val value: String) : Filter.TriState(name)

class TriStateFilter(name: String, private val included: String, private val excluded: String, options: List<Pair<String, String>>) :
    Filter.Group<TriStateOption>(name, options.map { TriStateOption(it.first, it.second) }),
    UrlFilter {
    override fun addToUrl(url: HttpUrl.Builder) {
        url.addValues(included, state.filter { it.isIncluded() }.map { it.value })
        url.addValues(excluded, state.filter { it.isExcluded() }.map { it.value })
    }
}

private fun HttpUrl.Builder.addValues(parameter: String, values: List<String>) {
    if (values.isNotEmpty()) addQueryParameter(parameter, values.joinToString(","))
}

class GenreMatchFilter :
    Filter.Select<String>("Match", arrayOf("All selected genres", "Any selected genre")),
    UrlFilter {
    override fun addToUrl(url: HttpUrl.Builder) {
        if (state == 1) url.addQueryParameter("genre_mode", "or")
    }
}

fun genreFilter(genres: List<GenreDto>) = TriStateFilter("Genres", "genres_in", "genres_ex", genres.map { it.name to it.id })

fun contentRatingFilter() = CheckBoxFilter(
    "Content rating",
    "content",
    listOf(
        "Safe" to "safe",
        "Suggestive" to "suggestive",
        "Erotica" to "erotica",
        "Pornographic" to "pornographic",
    ),
)

fun typeFilter() = TriStateFilter(
    "Type",
    "type",
    "type_ex",
    listOf(
        "Manga" to "manga",
        "Manhwa" to "manhwa",
        "Manhua" to "manhua",
        "Other" to "other",
    ),
)

fun statusFilter() = TriStateFilter(
    "Status",
    "status",
    "status_ex",
    listOf(
        "Ongoing" to "ongoing",
        "Completed" to "completed",
        "Hiatus" to "hiatus",
        "Canceled" to "canceled",
        "Upcoming" to "upcoming",
    ),
)

fun demographicFilter() = TriStateFilter(
    "Demographic",
    "demos",
    "demos_ex",
    listOf(
        "Shounen" to "shounen",
        "Shoujo" to "shoujo",
        "Seinen" to "seinen",
        "Josei" to "josei",
    ),
)
