package eu.kanade.tachiyomi.source.model

import kotlinx.serialization.json.JsonObject
import kotlin.time.Instant

@Suppress("UNUSED", "PropertyName")
interface SChapter {

    var url: String

    var name: String

    /**
     * Thumbnail image of the chapter.
     *
     * `null` if the source has none for it.
     *
     * @see Thumbnail
     * @since tachiyomix 1.7
     */
    var thumbnail: Thumbnail?

    /**
     * Volume the chapter belongs to, in string format.
     *
     * Follows the same format as [number].
     *
     * @see number
     * @since tachiyomix 1.7
     */
    var volume: String?

    var chapter_number: Float

    /**
     * Chapter number in string format.
     *
     * Typically validated using the pattern:
     * ```
     * ^(?:-?\d+(?:\.\d+)?[a-z]?|nan)$
     * ```
     *
     * This format supports:
     * * Whole numbers → `"1"`
     * * Decimal numbers → `"1.5"`
     * * Optional trailing lowercase letters → `"1a"`, `"1.5b"`
     * * Negative values → `"-1"`
     * * `null` for unnumbered chapters
     * * Literal `"nan"` for unknown or ambiguous values
     *
     * When encountering `"nan"`, the app may attempt to infer a chapter number manually.
     *
     * @see volume
     * @since tachiyomix 1.7
     */
    var number: String?

    @Deprecated("Provide SChapter.scanlators instead")
    var scanlator: String?

    /**
     * Scanlators of the chapter.
     *
     * @since tachiyomix 1.7
     */
    var scanlators: List<String>

    var date_upload: Long

    /**
     * Language of the chapter content.
     *
     * Expected to be a valid IETF BCP 47 language tag, for example:
     * * `"en"` → English
     * * `"en-US"` → English (United States)
     * * `"zh-Hant"` → Traditional Chinese
     * * `"es-419"` → Spanish (Latin America)
     * * `"mul"` → Multiple languages
     * * `"und"` → Undetermined
     *
     * If [SManga.language] is not inferred as `"mul"`, any non-null value must match it.
     * A `null` value should be treated as [SManga.language].
     *
     * @see SManga.language
     * @since tachiyomix 1.7
     */
    var language: String?

    /**
     * Access state of the chapter.
     *
     * Indicates whether the chapter is currently accessible: open, unlocked by the user, locked, or scheduled to unlock
     * on its own. A locked chapter may need payment, waiting, authentication, or another action before it can be read.
     *
     * Defaults to [ContentAccess.Open].
     *
     * @see note
     * @since tachiyomix 1.7
     */
    var contentAccess: ContentAccess

    /**
     * Optional note associated with the chapter.
     *
     * This can include date of availability, locked status, or other context shown to the user
     * alongside the chapter. Content is free-form and source-defined.
     *
     * @since tachiyomix 1.7
     */
    var note: String?

    /**
     * Counts for the chapter. Defaults to [Stats] with all counts unknown.
     *
     * @since tachiyomix 1.7
     */
    var stats: Stats

    /**
     * Whether the chapter has background music.
     *
     * @see Page.musicKey
     * @since tachiyomix 1.7
     */
    var hasMusic: Boolean

    /**
     * Extra metadata associated with the chapter.
     *
     * The JSON object is not visible to users and intended for internal or source-specific
     * purposes. Apps may define their own namespaced keys (e.g., `"mihon.*"`) for sources to populate.
     *
     * This allows apps to attach and ask for custom information without affecting the visible
     * chapter data.
     *
     * @since tachiyomix 1.6
     */
    var memo: JsonObject

    /**
     * Thumbnail image of a chapter.
     *
     * @property url Absolute URL of the image.
     * @property aspectRatio Width divided by height of the image. The app clamps it between `0.5` and `2.0`.
     * @since tachiyomix 1.7
     */
    class Thumbnail(
        val url: String,
        val aspectRatio: Double = 1.0,
    )

    /**
     * Counts for a chapter on the source. A count is `null` if the source does not provide it.
     *
     * @property views Number of times the chapter was viewed or read.
     * @property likes Number of likes the chapter received.
     * @since tachiyomix 1.7
     */
    data class Stats(
        val views: Long? = null,
        val likes: Long? = null,
    )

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
        fun create(): SChapter = throw Exception("Stub!")
    }
}
