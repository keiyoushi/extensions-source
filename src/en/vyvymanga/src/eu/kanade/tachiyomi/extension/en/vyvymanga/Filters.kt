package eu.kanade.tachiyomi.extension.en.vyvymanga

import eu.kanade.tachiyomi.source.model.Filter
import kotlinx.serialization.Serializable

private val positionOptions = arrayOf(
    "Contain" to "0",
    "Begin" to "1",
    "End" to "2",
)

abstract class SelectFilter(displayName: String, private val options: Array<Pair<String, String>>) :
    Filter.Select<String>(
        displayName,
        options.map { it.first }.toTypedArray(),
    ) {
    val selected get() = options[state].second
}

class SearchType :
    SelectFilter(
        "Title should contain/begin/end with typed text",
        positionOptions,
    )

class SearchDescription : Filter.CheckBox("Search In Description")

class HasChapterFilter : Filter.CheckBox("Has chapters", true)

class AuthorSearchType :
    SelectFilter(
        "Author should contain/begin/end with typed text",
        positionOptions,
    )

class AuthorFilter : Filter.Text("Author")

class StatusFilter :
    SelectFilter(
        "Status",
        arrayOf(
            "All" to "2",
            "Ongoing" to "0",
            "Completed" to "1",
        ),
    )

class SortFilter :
    SelectFilter(
        "Sort by",
        arrayOf(
            "Viewed" to "viewed",
            "Scored" to "scored",
            "Newest" to "created_at",
            "Latest Update" to "updated_at",
        ),
    )

class SortType :
    SelectFilter(
        "Sort order",
        arrayOf(
            "Descending" to "desc",
            "Ascending" to "asc",
        ),
    )

@Serializable
class GenreData(
    val name: String,
    val id: String,
) {
    fun toGenre() = Genre(name, id)
}

class Genre(name: String, val id: String) : Filter.TriState(name)

class GenreFilter(genres: List<Genre>) : Filter.Group<Genre>("Genre", genres)
