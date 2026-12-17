package keiyoushi.source.model

import kotlinx.serialization.json.JsonObject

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
    var contentRating: ContentRating? = null,
    var description: String? = null,
    var genres: List<String> = emptyList(),
    var trackers: Trackers = Trackers(),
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
        CANCELLED,
        ON_HIATUS,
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
