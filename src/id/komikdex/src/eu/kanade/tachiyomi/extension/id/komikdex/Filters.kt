package eu.kanade.tachiyomi.extension.id.komikdex

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.HttpUrl

interface UrlFilter {
    fun addToUrl(url: HttpUrl.Builder)
}

private val SORTS = listOf(
    "Terbaru diupdate" to "updatedAt",
    "Rating" to "rating",
    "Judul" to "title",
)

class SortFilter :
    Filter.Sort("Urutkan", SORTS.map { it.first }.toTypedArray(), Selection(0, ascending = false)),
    UrlFilter {
    override fun addToUrl(url: HttpUrl.Builder) {
        val selection = state!!
        url.addQueryParameter("sortBy", SORTS[selection.index].second)
        url.addQueryParameter("sortOrder", if (selection.ascending) "asc" else "desc")
    }
}

class SelectFilter(name: String, private val parameter: String, private val options: List<Pair<String, String>>) :
    Filter.Select<String>(name, arrayOf("Semua") + options.map { it.first }),
    UrlFilter {
    override fun addToUrl(url: HttpUrl.Builder) {
        if (state > 0) url.addQueryParameter(parameter, options[state - 1].second)
    }
}

fun statusFilter() = SelectFilter(
    "Status",
    "status",
    listOf(
        "Ongoing" to "ONGOING",
        "Completed" to "COMPLETED",
        "Hiatus" to "HIATUS",
        "Cancelled" to "CANCELLED",
    ),
)

fun genreFilter(genres: List<String>) = SelectFilter("Genre", "genre", genres.map { it to it })
