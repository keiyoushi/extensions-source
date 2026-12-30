package eu.kanade.tachiyomi.extension.all.tappytoon

import eu.kanade.tachiyomi.source.model.Filter
import keiyoushi.lib.i18n.Intl

abstract class SelectFilter(name: String, private val options: List<Pair<String, String?>>) : Filter.Select<String>(name, options.map { it.first }.toTypedArray()) {
    val value get() = options[state].second
}

class SortFilter(intl: Intl) :
    SelectFilter(
        intl["filter_sort"],
        listOf(
            intl["sort_popular"] to null,
            intl["sort_updated"] to "updated_date:desc",
            intl["sort_newest"] to "release_date:desc",
            intl["sort_most_viewed"] to "most_viewed:desc",
        ),
    )

class StatusFilter(intl: Intl) :
    SelectFilter(
        intl["filter_status"],
        listOf(
            intl["filter_all"] to null,
            intl["status_ongoing"] to "ongoing",
            intl["status_completed"] to "completed",
        ),
    )

class GenreFilter(intl: Intl) :
    SelectFilter(
        "Genre",
        listOf(
            intl["filter_all"] to null,
            "Action" to "action",
            intl["genre_romance"] to "romance",
            intl["genre_fantasy"] to "fantasy",
            "Drama" to "drama",
            "BL" to "bl",
            "GL" to "gl",
        ),
    )
