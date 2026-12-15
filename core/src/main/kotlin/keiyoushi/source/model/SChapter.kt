package keiyoushi.source.model

import kotlinx.serialization.json.JsonObject
import kotlin.time.Instant

/**
 * A chapter as sources build it. [KeiSource][keiyoushi.source.KeiSource] hands it to the app as the lib's
 * `SChapter`. See the lib's `SChapter` for what each member means.
 *
 * Apps without a tachiyomix 1.7 member don't get it.
 */
class SChapter(
    var url: String,
    var name: String,
    var chapterNumber: Float = -1.0f,
    var scanlators: List<String> = emptyList(),
    var dateUpload: Long = 0,
    var thumbnail: Thumbnail? = null,
    var contentAccess: ContentAccess = ContentAccess.Open,
    var hasMusic: Boolean = false,
    var memo: JsonObject = JsonObject(emptyMap()),
) {

    /** Stores [url] without its scheme and domain, so it survives a domain change. */
    @Deprecated("Store the id or slug in url (extra data in memo). For existing usage, use url = getUrlWithoutDomain(url)")
    fun setUrlWithoutDomain(url: String) {
        this.url = getUrlWithoutDomain(url)
    }

    /**
     * A chapter's thumbnail image.
     *
     * @property url absolute URL of the image.
     * @property aspectRatio width divided by height; the app clamps it between 0.5 and 2.
     */
    class Thumbnail(val url: String, val aspectRatio: Double = 1.0)

    /** Whether the chapter can be read now. */
    sealed interface ContentAccess {
        /** Readable without unlocking. */
        data object Open : ContentAccess

        /** Unlocked by the user. */
        data object Unlocked : ContentAccess

        /** Needs unlocking before it can be read. */
        data object Locked : ContentAccess

        /** Locked, and unlocks on its own at [unlockAt]. */
        data class Scheduled(val unlockAt: Instant) : ContentAccess
    }

    companion object {
        @Deprecated("Use SChapter(url, name, ...), which requires the url and name")
        fun create() = SChapter("", "")
    }
}
