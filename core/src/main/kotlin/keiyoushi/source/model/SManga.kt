package keiyoushi.source.model

import kotlinx.serialization.json.JsonObject

/**
 * A manga as sources build it. [KeiSource][keiyoushi.source.KeiSource] hands it to the app as the lib's `SManga`.
 * See the lib's `SManga` for what each member means.
 */
class SManga(
    var url: String,
    var title: String,
    var thumbnailUrl: String? = null,
    var artist: String? = null,
    var author: String? = null,
    var status: Status = Status.UNKNOWN,
    var description: String? = null,
    var genre: String? = null,
    var updateStrategy: UpdateStrategy = UpdateStrategy.ALWAYS_UPDATE,
    var memo: JsonObject = JsonObject(emptyMap()),
    var initialized: Boolean = false,
) {
    // CAPTURE PROBE: not for merging
    @Deprecated("capture probe", level = DeprecationLevel.ERROR)
    val genres: Nothing get() = error("capture probe")

    @Deprecated("capture probe", level = DeprecationLevel.ERROR)
    val altTitles: Nothing get() = error("capture probe")

    @Deprecated("capture probe", level = DeprecationLevel.ERROR)
    val banner: Nothing get() = error("capture probe")

    @Deprecated("capture probe", level = DeprecationLevel.ERROR)
    val language: Nothing get() = error("capture probe")

    @Deprecated("capture probe", level = DeprecationLevel.ERROR)
    val originalLanguage: Nothing get() = error("capture probe")

    @Deprecated("capture probe", level = DeprecationLevel.ERROR)
    val contentRating: Nothing get() = error("capture probe")

    @Deprecated("capture probe", level = DeprecationLevel.ERROR)
    val rating: Nothing get() = error("capture probe")

    @Deprecated("capture probe", level = DeprecationLevel.ERROR)
    val externalLinks: Nothing get() = error("capture probe")

    @Deprecated("capture probe", level = DeprecationLevel.ERROR)
    val trackers: Nothing get() = error("capture probe")

    @Deprecated("capture probe", level = DeprecationLevel.ERROR)
    val stats: Nothing get() = error("capture probe")

    @Deprecated("capture probe", level = DeprecationLevel.ERROR)
    val readingMode: Nothing get() = error("capture probe")

    /** Stores [url] without its scheme and domain, so it survives a domain change. */
    fun setUrlWithoutDomain(url: String) {
        this.url = urlWithoutDomain(url)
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

    companion object {
        @Deprecated("Use SManga(url, title, ...), which requires the url and title")
        fun create() = SManga("", "")
    }
}
