package eu.kanade.tachiyomi.extension.all.palscans

import eu.kanade.tachiyomi.source.model.Filter

abstract class SelectFilter(
    name: String,
    val parameter: String,
    private val options: List<Pair<String, String?>>,
    default: String? = null,
) : Filter.Select<String>(name, options.map { it.first }.toTypedArray(), options.indexOfFirst { it.second == default }) {
    val value get() = options[state].second
}

class TypeFilter :
    SelectFilter(
        "Type",
        "type",
        listOf(
            "Any" to null,
            "Manhwa" to "manhwa",
            "Manga" to "manga",
            "Manhua" to "manhua",
            "Comic" to "comic",
        ),
    )

class StatusFilter :
    SelectFilter(
        "Status",
        "status",
        listOf(
            "Any" to null,
            "Ongoing" to "ongoing",
            "Completed" to "completed",
            "Hiatus" to "hiatus",
            "Cancelled" to "cancelled",
            "Dropped" to "dropped",
        ),
    )

class ChaptersFilter :
    SelectFilter(
        "Min. chapters",
        "minChapters",
        listOf(
            "Any" to null,
            "10+" to "10",
            "25+" to "25",
            "50+" to "50",
            "100+" to "100",
            "200+" to "200",
        ),
    )

class RatingFilter :
    SelectFilter(
        "Min. rating",
        "minRating",
        listOf(
            "Any" to null,
            "6.0+" to "6",
            "7.0+" to "7",
            "8.0+" to "8",
            "9.0+" to "9",
        ),
    )

class SortFilter(default: String = "popular") :
    SelectFilter(
        "Sort",
        "sort",
        listOf(
            "Most popular" to "popular",
            "Latest update" to "latest",
            "Top rated" to "rating",
            "Newest" to "newest",
            "A–Z" to "title",
        ),
        default,
    )
