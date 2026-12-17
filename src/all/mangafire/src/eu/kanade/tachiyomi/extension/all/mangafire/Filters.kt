package eu.kanade.tachiyomi.extension.all.mangafire

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.HttpUrl

interface UriFilter {
    fun addToUri(builder: HttpUrl.Builder)
}

class UriMultiSelectOption(name: String, val value: String) : Filter.CheckBox(name)

open class UriMultiSelectFilter(
    name: String,
    private val param: String,
    vals: Array<Pair<String, String>>,
) : Filter.Group<UriMultiSelectOption>(name, vals.map { UriMultiSelectOption(it.first, it.second) }),
    UriFilter {
    override fun addToUri(builder: HttpUrl.Builder) {
        state.filter { it.state }.forEach {
            builder.addQueryParameter(param, it.value)
        }
    }
}

class UriTriSelectOption(name: String, val value: String) : Filter.TriState(name)

open class UriTriSelectFilter(
    name: String,
    private val paramIn: String,
    private val paramEx: String,
    vals: Array<Pair<String, String>>,
) : Filter.Group<UriTriSelectOption>(name, vals.map { UriTriSelectOption(it.first, it.second) }),
    UriFilter {
    override fun addToUri(builder: HttpUrl.Builder) {
        state.forEach {
            when (it.state) {
                TriState.STATE_INCLUDE -> builder.addQueryParameter(paramIn, it.value)
                TriState.STATE_EXCLUDE -> builder.addQueryParameter(paramEx, it.value)
                else -> {}
            }
        }
    }
}

val CONTENT_RATINGS = listOf("safe", "suggestive", "erotica", "pornographic")

class ContentRatingFilter(
    defaultRatings: Set<String>,
    ratings: List<Pair<String, String>> = CONTENT_RATINGS.map {
        it.replaceFirstChar { c -> c.uppercase() } to it
    },
) : UriMultiSelectFilter(
    "Content Rating",
    "content_ratings[]",
    ratings.toTypedArray(),
) {
    init {
        state.forEach { option ->
            if (option.value in defaultRatings) {
                option.state = true
            }
        }
    }
}

class TypeFilter :
    UriMultiSelectFilter(
        "Type",
        "types[]",
        arrayOf(
            "Manga" to "manga",
            "Manhwa" to "manhwa",
            "Manhua" to "manhua",
            "Other" to "other",
        ),
    )

class GenreFilter(options: List<FilterOptionDto>) :
    UriTriSelectFilter(
        "Genres",
        "genres_in[]",
        "genres_ex[]",
        options.map { it.name to it.id.toString() }.toTypedArray(),
    )

class ThemeFilter(options: List<FilterOptionDto>) :
    UriMultiSelectFilter(
        "Themes",
        "theme_ids[]",
        options.map { it.name to it.id.toString() }.toTypedArray(),
    )

class DemographicFilter(options: List<FilterOptionDto>) :
    UriMultiSelectFilter(
        "Demographics",
        "demographics[]",
        options.map { it.name to it.id.toString() }.toTypedArray(),
    )

class GenreModeFilter :
    Filter.Select<String>("Genre and theme match mode", arrayOf("AND", "OR")),
    UriFilter {
    override fun addToUri(builder: HttpUrl.Builder) {
        val mode = if (state == 0) "and" else "or"
        builder.addQueryParameter("genres_mode", mode)
        builder.addQueryParameter("theme_mode", mode)
    }
}

class StatusFilter :
    UriMultiSelectFilter(
        "Status",
        "statuses[]",
        arrayOf(
            "Releasing" to "releasing",
            "Finished" to "finished",
            "On Hiatus" to "on_hiatus",
            "Discontinued" to "discontinued",
            "Not Yet Released" to "not_yet_released",
        ),
    )

class MinChapterFilter :
    Filter.Text("Minimum chapters"),
    UriFilter {
    override fun addToUri(builder: HttpUrl.Builder) {
        state.toIntOrNull()?.takeIf { it > 0 }?.let {
            builder.addQueryParameter("min_chap", it.toString())
        }
    }
}

class YearFromFilter :
    Filter.Text("Release year (From)"),
    UriFilter {
    override fun addToUri(builder: HttpUrl.Builder) {
        state.toIntOrNull()?.let {
            builder.addQueryParameter("year_from", it.toString())
        }
    }
}

class YearToFilter :
    Filter.Text("Release year (To)"),
    UriFilter {
    override fun addToUri(builder: HttpUrl.Builder) {
        state.toIntOrNull()?.let {
            builder.addQueryParameter("year_to", it.toString())
        }
    }
}

class AuthorFilter : Filter.Text("Author / Artist")

class SortFilter :
    Filter.Sort(
        "Sort by",
        SORTS.map { it.first }.toTypedArray(),
        Selection(1, false),
    ),
    UriFilter {
    override fun addToUri(builder: HttpUrl.Builder) {
        val field = SORTS[state?.index ?: 1].second
        // Rank 1 is the best, so the descending choice lists it first
        val ascending = (state?.ascending ?: false) != (field == "rank")
        builder.addQueryParameter("order[$field]", if (ascending) "asc" else "desc")
    }

    private companion object {
        val SORTS = listOf(
            "Latest update" to "chapter_updated_at",
            "Best match" to "relevance",
            "Recently added" to "created_at",
            "Title" to "title",
            "Year" to "year",
            "Rating" to "score",
            "Views 7 days" to "views_7d",
            "Views 30 days" to "views_30d",
            "Views all time" to "views_total",
            "Follows" to "follows_total",
            "Trending" to "trending",
            "Rank" to "rank",
        )
    }
}
