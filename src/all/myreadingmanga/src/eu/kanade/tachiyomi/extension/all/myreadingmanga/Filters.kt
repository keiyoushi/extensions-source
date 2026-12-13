package eu.kanade.tachiyomi.extension.all.myreadingmanga

import eu.kanade.tachiyomi.source.model.Filter
import okhttp3.HttpUrl

internal class EnforceLanguageFilter(private val siteLang: String) :
    Filter.CheckBox("Enforce language", true),
    UrlFilter {
    override fun addToUrl(url: HttpUrl.Builder) {
        if (state) url.addQueryParameter("ep_filter_lang", siteLang)
    }
}

internal class SortFilter :
    UrlSelectFilter(
        "Sort by",
        "ep_sort",
        arrayOf("Newest" to "date", "Oldest" to "date_asc", "Random" to "rand", "More relevant" to ""),
        firstIsUnspecified = false,
    )

internal class StatusFilter :
    UrlSelectFilter(
        "Status",
        "ep_filter_status",
        arrayOf(
            "Any" to "",
            "Completed" to "completed",
            "Ongoing" to "ongoing",
            "Hiatus" to "hiatus",
            "Licensed" to "licensed",
            "Dropped" to "dropped",
            "Discontinued" to "discontinued",
        ),
    )

internal class GenreFilter(genres: List<Pair<String, String>>) : UrlSelectFilter("Genre", "ep_filter_genre", arrayOf("Any" to "", *genres.toTypedArray()))
internal class TagFilter(tags: List<Pair<String, String>>) : UrlSelectFilter("Popular Tags", "ep_filter_post_tag", arrayOf("Any" to "", *tags.toTypedArray()))
internal class CatFilter(categories: List<Pair<String, String>>) : UrlSelectFilter("Categories", "ep_filter_category", arrayOf("Any" to "", *categories.toTypedArray()))
internal class PairingFilter(pairings: List<Pair<String, String>>) : UrlSelectFilter("Pairing", "ep_filter_pairing", arrayOf("Any" to "", *pairings.toTypedArray()))
internal class ScanGroupFilter(groups: List<Pair<String, String>>) : UrlSelectFilter("Scanlation Group", "ep_filter_group", arrayOf("Any" to "", *groups.toTypedArray()))

/**
 * Select filter whose entries are (display name, query value) pairs.
 * The selected value is appended as [param]; with [firstIsUnspecified], the first entry appends nothing.
 */
internal open class UrlSelectFilter(
    displayName: String,
    private val param: String,
    private val options: Array<Pair<String, String>>,
    private val firstIsUnspecified: Boolean = true,
) : Filter.Select<String>(displayName, options.map { it.first }.toTypedArray()),
    UrlFilter {
    override fun addToUrl(url: HttpUrl.Builder) {
        if (state != 0 || !firstIsUnspecified) {
            url.addQueryParameter(param, options[state].second)
        }
    }
}

internal interface UrlFilter {
    fun addToUrl(url: HttpUrl.Builder)
}
