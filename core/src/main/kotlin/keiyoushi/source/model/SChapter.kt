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
    var volume: Int? = null,
    var number: Double? = Double.NaN,
    var scanlators: List<String> = emptyList(),
    var dateUpload: Long = 0,
    var language: String? = null,
    var thumbnail: Thumbnail? = null,
    var contentAccess: ContentAccess = ContentAccess.Open,
    var note: String? = null,
    var stats: Stats = Stats(),
    var hasMusic: Boolean = false,
    var memo: JsonObject = JsonObject(emptyMap()),
) {

    @Deprecated("Use chapterNumber = ... as number = ...; -1 is number = NaN (read off the name), -2 is null")
    constructor(
        url: String,
        name: String,
        chapterNumber: Float,
        scanlators: List<String> = emptyList(),
        dateUpload: Long = 0,
        thumbnail: Thumbnail? = null,
        contentAccess: ContentAccess = ContentAccess.Open,
        hasMusic: Boolean = false,
        memo: JsonObject = JsonObject(emptyMap()),
    ) : this(
        url = url,
        name = name,
        number = chapterNumber.toCoreNumber(),
        scanlators = scanlators,
        dateUpload = dateUpload,
        thumbnail = thumbnail,
        contentAccess = contentAccess,
        hasMusic = hasMusic,
        memo = memo,
    )

    /** [number] as the lib's pre-1.7 `chapter_number`, where `-1` is a number only the name has and `-2` is none. */
    @Deprecated("Use number: NaN (the default) has the app read it off the name, null is an unnumbered chapter")
    var chapterNumber: Float
        get() = number.let {
            when {
                it == null -> -2.0f
                it.isFinite() -> it.toFloat()
                else -> -1.0f
            }
        }
        set(value) {
            number = value.toCoreNumber()
        }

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

    /** Counts for the chapter on the source; `null` where the source doesn't give one. */
    data class Stats(
        /** Times the chapter was viewed or read. */
        val views: Long? = null,
        val likes: Long? = null,
    )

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

// The lib's pre-1.7 chapter_number: -2 is a chapter the app leaves unnumbered, another negative has it read the
// number off the name, as NaN does. Through the string, so that a float's shortest decimal is what the number
// becomes: 1.1f widens to 1.100000023841858.
internal fun Float.toCoreNumber(): Double? = when {
    this == -2f -> null
    !isFinite() || this < 0f -> Double.NaN
    else -> toString().toDouble()
}
