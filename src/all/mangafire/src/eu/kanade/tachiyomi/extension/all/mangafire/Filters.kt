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
    Filter.Select<String>(
        "Sort by",
        arrayOf(
            "Latest update",
            "Best match",
            "Recently added",
            "Title (A–Z)",
            "Title (Z–A)",
            "Year (newest)",
            "Year (oldest)",
            "Highest rated",
            "Most viewed · 7 days",
            "Most viewed · 30 days",
            "Most viewed · all time",
            "Most followed",
            "Trending",
            "Rank",
        ),
        1,
    ),
    UriFilter {
    override fun addToUri(builder: HttpUrl.Builder) {
        val sortKey = when (state) {
            0 -> "chapter_updated_at:desc"
            1 -> "relevance:desc"
            2 -> "created_at:desc"
            3 -> "title:asc"
            4 -> "title:desc"
            5 -> "year:desc"
            6 -> "year:asc"
            7 -> "score:desc"
            8 -> "views_7d:desc"
            9 -> "views_30d:desc"
            10 -> "views_total:desc"
            11 -> "follows_total:desc"
            12 -> "trending:desc"
            13 -> "rank:asc"
            else -> "chapter_updated_at:desc"
        }
        val parts = sortKey.split(":")
        builder.addQueryParameter("order[${parts[0]}]", parts[1])
    }
}
