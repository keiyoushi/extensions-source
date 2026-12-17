package keiyoushi.source.model

import keiyoushi.utils.joinValues
import kotlinx.serialization.json.JsonObject
import kotlin.math.roundToInt

/**
 * A manga as sources build it. [KeiSource][keiyoushi.source.KeiSource] hands it to the app as the lib's `SManga`.
 * See the lib's `SManga` for what each member means.
 */
class SManga(
    var url: String,
    var title: String,
    var altTitles: List<String> = emptyList(),
    var thumbnailUrl: String? = null,
    var banner: String? = null,
    var artist: String? = null,
    var author: String? = null,
    var status: Status = Status.UNKNOWN,
    var language: String? = null,
    var originalLanguage: String? = null,
    var contentRating: ContentRating? = null,
    var rating: Rating? = null,
    var description: String? = null,
    var genres: List<String> = emptyList(),
    var externalLinks: List<ExternalLink> = emptyList(),
    var extraInfo: List<ExtraInfo> = emptyList(),
    var trackers: Trackers = Trackers(),
    var stats: Stats = Stats(),
    var readingMode: ReadingMode? = null,
    var updateStrategy: UpdateStrategy = UpdateStrategy.ALWAYS_UPDATE,
    var memo: JsonObject = JsonObject(emptyMap()),
    var initialized: Boolean = false,
) {

    /** Stores [url] without its scheme and domain, so it survives a domain change. */
    @Deprecated("Store the id or slug in url (extra data in memo). For existing usage, use url = getUrlWithoutDomain(url)")
    fun setUrlWithoutDomain(url: String) {
        this.url = getUrlWithoutDomain(url)
    }

    enum class Status {
        UNKNOWN,
        ONGOING,
        COMPLETED,
        LICENSED,
        PUBLISHING_FINISHED,

        /** The manga's publication stopped before its planned end. */
        CANCELLED,
        ON_HIATUS,

        /** The source (a scanlator, a translation site) stopped releasing the manga, while its publication goes on. */
        DROPPED,

        /** Announced, but not started publishing. */
        UPCOMING,
    }

    /** The source's rating of the manga: [score] from 0 to 100, and the number of [votes] behind it if known. */
    class Rating(
        val score: Int,
        val votes: Int? = null,
    ) {
        companion object {
            /** [value] on a scale of 0 to [max] as a [Rating], or `null` when [value] is `null` or not a number. */
            fun of(value: Number?, max: Number, votes: Number? = null): Rating? {
                val score = value?.toDouble()?.takeIf { it.isFinite() }?.let { it * 100 / max.toDouble() } ?: return null
                return Rating(score.roundToInt().coerceIn(0, 100), votes?.toInt())
            }
        }
    }

    /**
     * A link to another site about the manga, such as its official site or a store: what it is ([label], shown as
     * given), its absolute [url], left out when `null` or blank, and the [language] tag of the site if it has one.
     */
    class ExternalLink(
        val label: String,
        val url: String?,
        val language: String? = null,
    )

    /**
     * A labelled fact about the manga that has no member of its own, such as its publisher. [label] and [value] are
     * shown as given; an entry with a `null` or blank [value] is left out.
     */
    class ExtraInfo(
        val label: String,
        val value: String?,
    ) {
        /** An entry listing [values], separated by commas. */
        constructor(label: String, values: Collection<String>) : this(label, values.joinValues())
    }

    /** The manga's id on each tracker, as the tracker's API uses it; `null` where the source doesn't know it. */
    class Trackers(
        val aniList: String? = null,
        val bangumi: String? = null,
        val comick: String? = null,
        val hikka: String? = null,
        val kitsu: String? = null,
        val mangaBaka: String? = null,
        val mangaUpdates: String? = null,
        val myAnimeList: String? = null,
        val shikimori: String? = null,
        val animePlanet: String? = null,
        val novelUpdates: String? = null,
    )

    /** Counts for the manga on the source; `null` where the source doesn't give one. */
    data class Stats(
        /** Times the manga was viewed or read. */
        val views: Long? = null,
        val likes: Long? = null,
        /** Users following the manga: subscribers, bookmarks. */
        val followers: Long? = null,
    )

    enum class ContentRating {
        Everyone,
        Teen,
        Mature,
        Adults,
    }

    enum class ReadingMode {
        RightToLeft,
        LeftToRight,
        LongStrip,
    }

    companion object {
        @Deprecated("Use SManga(url, title, ...), which requires the url and title")
        fun create() = SManga("", "")
    }
}
