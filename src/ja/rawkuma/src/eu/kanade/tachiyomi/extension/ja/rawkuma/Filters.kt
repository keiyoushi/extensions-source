package eu.kanade.tachiyomi.extension.ja.rawkuma

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.HttpUrl

interface UriFilter {
    fun addToUri(builder: HttpUrl.Builder)
}

open class UriPartFilter(
    name: String,
    private val param: String,
    private val options: List<Pair<String, String>>,
) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()),
    UriFilter {
    override fun addToUri(builder: HttpUrl.Builder) {
        val value = options[state].second
        if (value.isNotEmpty()) {
            builder.addQueryParameter(param, value)
        }
    }
}

class SortFilter :
    Filter.Select<String>("Sort", OPTIONS.map { it.first }.toTypedArray()),
    UriFilter {
    override fun addToUri(builder: HttpUrl.Builder) {
        val (_, sort, order) = OPTIONS[state]
        builder.addQueryParameter("sort", sort)
        builder.addQueryParameter("order", order)
    }

    companion object {
        private val OPTIONS = listOf(
            Triple("Popular", "views", "desc"),
            Triple("Updated", "updated", "desc"),
            Triple("Added", "created", "desc"),
            Triple("Oldest", "created", "asc"),
            Triple("Rating", "rating", "desc"),
            Triple("Title", "title", "asc"),
        )
    }
}

class TypeFilter :
    UriPartFilter(
        "Type",
        "type",
        listOf(
            "All" to "",
            "Manga" to "manga",
            "Manhwa" to "manhwa",
            "Manhua" to "manhua",
        ),
    )

class StatusFilter :
    UriPartFilter(
        "Status",
        "status",
        listOf(
            "All" to "",
            "Ongoing" to "ongoing",
            "Completed" to "completed",
            "Hiatus" to "hiatus",
        ),
    )

class GenreFilter(genres: List<GenreDto>) :
    UriPartFilter(
        "Genre",
        "genre",
        listOf("All" to "") + genres.map { it.name to it.slug },
    )
