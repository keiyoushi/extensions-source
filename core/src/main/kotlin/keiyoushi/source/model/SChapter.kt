package keiyoushi.source.model

import kotlinx.serialization.json.JsonObject

/**
 * A chapter as sources build it. [KeiSource][keiyoushi.source.KeiSource] hands it to the app as the lib's
 * `SChapter`. See the lib's `SChapter` for what each member means.
 */
class SChapter(
    var url: String,
    var name: String,
    var chapterNumber: Float = -1.0f,
    var scanlator: String? = null,
    var dateUpload: Long = 0,
    var memo: JsonObject = JsonObject(emptyMap()),
) {

    /** Stores [url] without its scheme and domain, so it survives a domain change. */
    fun setUrlWithoutDomain(url: String) {
        this.url = urlWithoutDomain(url)
    }

    companion object {
        @Deprecated("Use SChapter(url, name, ...), which requires the url and name")
        fun create() = SChapter("", "")
    }
}
