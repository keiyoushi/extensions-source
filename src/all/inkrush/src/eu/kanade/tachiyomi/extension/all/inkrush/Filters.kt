package eu.kanade.tachiyomi.extension.all.inkrush

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.HttpUrl

interface UrlFilter {
    fun addToUrl(url: HttpUrl.Builder)
}

open class SelectFilter(
    name: String,
    private val parameter: String,
    private val options: List<Pair<String, String?>>,
) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()),
    UrlFilter {
    override fun addToUrl(url: HttpUrl.Builder) {
        options[state].second?.let { url.addQueryParameter(parameter, it) }
    }
}

class TypeFilter :
    Filter.Select<String>("Type", TYPES.map { it.first }.toTypedArray()),
    UrlFilter {
    override fun addToUrl(url: HttpUrl.Builder) {
        val (kind, format) = TYPES[state].second
        url.addQueryParameter("kind", kind)
        format?.let { url.addQueryParameter("format", it) }
    }

    companion object {
        private val TYPES = listOf(
            "All types" to ("all" to null),
            "Manga" to ("manga" to null),
            "All webtoons" to ("webtoon" to null),
            "Manhwa" to ("webtoon" to "manhwa"),
            "Manhua" to ("webtoon" to "manhua"),
        )
    }
}

class GenreCheckBox(name: String) : Filter.CheckBox(name)

class GenreFilter :
    Filter.Group<GenreCheckBox>("Genres", GENRES.map(::GenreCheckBox)),
    UrlFilter {
    override fun addToUrl(url: HttpUrl.Builder) {
        state.filter { it.state }.forEach { url.addQueryParameter("genre", it.name) }
    }

    companion object {
        private val GENRES = listOf(
            "Action", "Adult", "Adventure", "Comedy", "Drama", "Ecchi", "Fantasy", "Gender Bender", "Harem", "Historical",
            "Horror", "Isekai", "Josei", "Martial Arts", "Mature", "Mecha", "Mystery", "Psychological", "Romance",
            "School Life", "Sci-Fi", "Seinen", "Shoujo", "Shoujo Ai", "Shounen", "Shounen Ai", "Slice of Life", "Smut",
            "Sports", "Superhero", "Supernatural", "Thriller", "Tragedy", "Yaoi", "Yuri",
        )
    }
}

class StatusFilter :
    SelectFilter(
        "Status",
        "status",
        listOf(
            "Any status" to null,
            "Ongoing" to "ONGOING",
            "Completed" to "COMPLETED",
            "On hiatus" to "ON_HIATUS",
            "Cancelled" to "CANCELLED",
        ),
    )

class SortFilter :
    SelectFilter(
        "Sort",
        "sort",
        listOf(
            "Default" to null,
            "Latest updated" to "latest",
            "Recently added" to "added",
            "Title A–Z" to "title",
        ),
    )

class MinChaptersFilter :
    Filter.Text("Minimum chapters"),
    UrlFilter {
    override fun addToUrl(url: HttpUrl.Builder) {
        state.toIntOrNull()?.let { url.addQueryParameter("min", it.toString()) }
    }
}

class AuthorFilter : Filter.Text("Author")
