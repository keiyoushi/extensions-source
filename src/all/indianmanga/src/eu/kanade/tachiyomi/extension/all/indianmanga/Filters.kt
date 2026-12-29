package eu.kanade.tachiyomi.extension.all.indianmanga

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.HttpUrl

open class QuerySelectFilter(
    displayName: String,
    private val param: String,
    private val options: Array<Pair<String, String>>,
) : Filter.Select<String>(displayName, options.map { it.first }.toTypedArray()) {
    fun addToUrl(builder: HttpUrl.Builder) {
        val value = options.getOrNull(state)?.second ?: return
        if (value.isNotEmpty()) {
            builder.addQueryParameter(param, value)
        }
    }
}

class SortFilter :
    QuerySelectFilter(
        "Sort",
        "sort",
        arrayOf(
            "Popular" to "popular",
            "Newest" to "newest",
        ),
    )

class StatusFilter :
    QuerySelectFilter(
        "Status",
        "status",
        arrayOf(
            "All" to "",
            "Ongoing" to "ongoing",
            "Completed" to "completed",
        ),
    )

class LanguageFilter :
    QuerySelectFilter(
        "Language",
        "language",
        arrayOf(
            "All" to "",
            "English" to "en",
            "Hindi" to "hi",
            "Hinglish" to "hinglish",
        ),
    )

class GenreFilter :
    QuerySelectFilter(
        "Genre",
        "genre",
        arrayOf(
            "All" to "",
            "Action" to "Action",
            "Adventure" to "Adventure",
            "Comedy" to "Comedy",
            "Drama" to "Drama",
            "Fantasy" to "Fantasy",
            "Historical" to "Historical",
            "Horror" to "Horror",
            "Martial Arts" to "Martial Arts",
            "Mystery" to "Mystery",
            "Mythology" to "Mythology",
            "Philosophy" to "Philosophy",
            "Psychological" to "Psychological",
            "Romance" to "Romance",
            "School Life" to "School Life",
            "Sci-Fi" to "Sci-Fi",
            "Slice of Life" to "Slice of Life",
            "Supernatural" to "Supernatural",
            "Thriller" to "Thriller",
        ),
    )
