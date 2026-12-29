package eu.kanade.tachiyomi.extension.all.mangaplustv

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.HttpUrl

interface UrlFilter {
    fun addTo(url: HttpUrl.Builder)
}

class SortFilter :
    Filter.Sort("Sort", arrayOf("Added", "Updated", "Views"), Selection(1, false)),
    UrlFilter {
    override fun addTo(url: HttpUrl.Builder) {
        val (index, ascending) = state!!
        url.addQueryParameter("sort", (index * 2 + if (ascending) 1 else 0).toString())
    }
}

open class SelectFilter(name: String, private val key: String, private val options: List<Pair<String, String>>) :
    Filter.Select<String>(name, options.map { it.first }.toTypedArray()),
    UrlFilter {
    override fun addTo(url: HttpUrl.Builder) {
        url.addQueryParameter(key, options[state].second)
    }
}

class CountryFilter : SelectFilter("Country", "country", listOf("Any" to "0", "China" to "1", "Japan" to "4", "Korea" to "3"))

class StatusFilter : SelectFilter("Status", "status", listOf("Any" to "0", "Ongoing" to "1", "Completed" to "2"))

class ChapterCountFilter :
    SelectFilter(
        "Chapters",
        "minchapter",
        listOf("Any" to "0") + listOf("50", "100", "200", "300", "400", "500").map { "$it or more" to it },
    )

class GenreFilter(name: String, val id: String) : Filter.TriState(name)

class GenresFilter(genres: Map<String, String>) :
    Filter.Group<GenreFilter>("Genres", genres.map { (name, id) -> GenreFilter(name, id) }),
    UrlFilter {
    override fun addTo(url: HttpUrl.Builder) {
        url.addQueryParameter("category", state.filter { it.isIncluded() }.joinToString(",") { it.id })
        url.addQueryParameter("notcategory", state.filter { it.isExcluded() }.joinToString(",") { it.id })
    }
}
