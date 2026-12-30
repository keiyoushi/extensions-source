package eu.kanade.tachiyomi.extension.en.templescan

import keiyoushi.source.model.SManga
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

private val RATING = Regex("""\s*\+18\s*""")

/** What `catalog.js` gets: the statuses to list in turn, the site's order options, and a query for the site search. */
@Serializable
class CatalogArgs(
    private val statuses: List<String>,
    private val order: String?,
    private val direction: String?,
    private val query: String?,
)

/** What `run.js` reports instead of a script's result. */
@Serializable
class PageStatus(
    val check: Boolean = false,
    val status: Int?,
    val error: String?,
)

@Serializable
class TurnstileToken(private val token: String)

/** What `catalog.js` read: the comics page's cards per status, and the site search's results for a query. */
@Serializable
class CatalogPage(val cards: List<String>, val results: String?)

@Serializable
class HtmlPage(val html: String)

@Serializable
class ReaderPage(val pages: List<String>)

fun String.withoutRating() = replace(RATING, " ").trim().ifEmpty { null }

fun parseStatus(status: String?) = when (status?.lowercase()) {
    "ongoing" -> SManga.Status.ONGOING
    "hiatus" -> SManga.Status.ON_HIATUS
    "completed" -> SManga.Status.COMPLETED
    "canceled" -> SManga.Status.CANCELLED
    "dropped" -> SManga.Status.DROPPED
    else -> SManga.Status.UNKNOWN
}

/** schema.org `ComicSeries` JSON-LD block embedded in the detail page. */
@Serializable
class ComicSeriesLd(
    @SerialName("@type") private val type: String?,
    val image: String?,
    val author: Author?,
    val alternateName: String?,
    val genre: List<String>?,
) {
    @Serializable
    class Author(val name: String?)

    val isSeries: Boolean get() = type == "ComicSeries"
}
