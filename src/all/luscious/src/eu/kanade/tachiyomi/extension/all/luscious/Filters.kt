package eu.kanade.tachiyomi.extension.all.luscious

import eu.kanade.tachiyomi.source.model.Filter
import java.util.Calendar

// a filter of the site's album list, by the name its API has for it
interface FacetFilter {
    val facet: String
    val value: String?
}

open class SelectFilter(
    name: String,
    override val facet: String,
    private val options: List<Pair<String, String?>>,
) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()),
    FacetFilter {
    override val value get() = options[state].second
}

class Option(name: String, val id: String) : Filter.CheckBox(name)

class CheckBoxFilter(name: String, override val facet: String, options: List<FilterOption>) :
    Filter.Group<Option>(name, options.map { Option(it.title, it.id) }),
    FacetFilter {
    override val value get() = state.filter { it.state }.joinToString("") { "+${it.id}" }.ifEmpty { null }
}

class TriStateOption(name: String, val id: String) : Filter.TriState(name)

class GenreFilter(options: List<FilterOption>) :
    Filter.Group<TriStateOption>("Genres", options.map { TriStateOption(it.title, it.id) }),
    FacetFilter {
    override val facet = "genre_ids"
    override val value get() = state.filterNot { it.isIgnored() }
        .joinToString("") { (if (it.isIncluded()) "+" else "-") + it.id }
        .ifEmpty { null }
}

open class TextFilter(name: String, override val facet: String) :
    Filter.Text(name),
    FacetFilter {
    override val value get() = state.ifEmpty { null }
}

class TagFilter : TextFilter("Tags", "tagged") {
    override val value get() = state.lowercase().split(",")
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .joinToString("") { tag -> (if (tag.startsWith("-")) "-" else "+") + tag.removePrefix("-").trim().replace(" ", "_") }
        .ifEmpty { null }
}

class SortFilter : Filter.Select<String>("Sort By", SORTS.map { it.first }.toTypedArray()) {
    val value get() = SORTS[state].second
}

class AlbumTypeFilter : SelectFilter("Album Type", "album_type", listOf("All" to null, "Manga" to "manga", "Pictures" to "pictures"))

class ContentTypeFilter :
    SelectFilter(
        "Content Type",
        "content_id",
        listOf("All" to null, "Hentai" to "2", "Non-Erotic" to "5", "Real People" to "6"),
    )

class AlbumSizeFilter :
    SelectFilter(
        "Album Size",
        "picture_count_rank",
        listOf(
            "All" to null,
            "0-25" to "0",
            "25-50" to "1",
            "50-100" to "2",
            "100-200" to "3",
            "200-800" to "4",
            "800-3200" to "5",
            "3200-12800" to "6",
        ),
    )

class SelectionFilter :
    SelectFilter(
        "Selection",
        "selection",
        listOf(
            "All" to null,
            "No Votes" to "not_voted",
            "Downvoted" to "downvoted",
            "Animated" to "animated",
            "Banned" to "banned",
            "Made by People You Follow" to "made_by_following",
            "Faved by People You Follow" to "faved_by_following",
        ),
    )

class RestrictGenresFilter : SelectFilter("Restrict Genres", "restrict_genres", listOf("None" to null, "Loose" to "loose", "Strict" to "strict"))

private val SORTS = buildList {
    add("Rating - All Time" to SORT_POPULAR)
    add("Rating - Last 7 Days" to "rating_7_days")
    add("Rating - Last 14 Days" to "rating_14_days")
    add("Rating - Last 30 Days" to "rating_30_days")
    add("Rating - Last 90 Days" to "rating_90_days")
    add("Rating - Last Year" to "rating_1_year")
    add("Date - Newest First" to SORT_LATEST)
    add("Date - Oldest First" to SORT_OLDEST)
    add("Date - Upcoming" to "date_upcoming")
    add("Date - Trending" to "date_trending")
    add("Date - Featured" to "date_featured")
    add("Date - Last Viewed" to "date_last_interaction")
    add("Other - Search Score" to "search_score")
    (Calendar.getInstance().get(Calendar.YEAR) downTo 2005).forEach { add("Date - $it" to "date_$it") }
    add("First Letter - Any" to "alpha_any")
    ('A'..'Z').forEach { add("First Letter - $it" to "alpha_${it.lowercase()}") }
}

const val SORT_POPULAR = "rating_all_time"
const val SORT_LATEST = "date_newest"
const val SORT_OLDEST = "date_oldest"
