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
    var banner: String? = null,
    var artist: String? = null,
    var author: String? = null,
    var status: Status = Status.UNKNOWN,
    var description: String? = null,
    var genres: List<String> = emptyList(),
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
