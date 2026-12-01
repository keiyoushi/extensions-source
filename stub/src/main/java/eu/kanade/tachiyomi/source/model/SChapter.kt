package eu.kanade.tachiyomi.source.model

import eu.kanade.tachiyomi.annotations.PreviewApi
import eu.kanade.tachiyomi.source.Source
import kotlinx.serialization.json.JsonObject
import kotlin.time.Instant

@Suppress("UNUSED", "PropertyName")
interface SChapter {

    var url: String

    var name: String

    var chapter_number: Float

    var scanlator: String?

    var date_upload: Long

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
     * If parsing still fails, it is recommended to treat the value as `null`.
     *
     * On an app without it, setting it does nothing and reading it gives `null`.
     *
     * @see volume
     */
    @get:PreviewApi(since = "1.7.0-pr1")
    @set:PreviewApi(since = "1.7.0-pr1")
    var number: String?

    /**
     * Volume number in string format.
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
     * * `null` for unnumbered volumes
     * * Literal `"nan"` for unknown or ambiguous values
     *
     * When encountering `"nan"`, the app may attempt to infer a volume number manually.
     * If parsing still fails, it is recommended to treat the value as `null`.
     *
     * On an app without it, setting it does nothing and reading it gives `null`.
     *
     * @see number
     */
    @get:PreviewApi(since = "1.7.0-pr1")
    @set:PreviewApi(since = "1.7.0-pr1")
    var volume: String?

    /**
     * Chapter scanlators, one per item.
     *
     * On an app without it, setting it does nothing and reading it gives an empty list.
     */
    @get:PreviewApi(since = "1.7.0-pr1")
    @set:PreviewApi(since = "1.7.0-pr1")
    var scanlators: List<String>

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
     * On an app without it, setting it does nothing and reading it gives `null`.
     *
     * @see Source.language
     * @see SManga.language
     */
    @get:PreviewApi(since = "1.7.0-pr1")
    @set:PreviewApi(since = "1.7.0-pr1")
    var language: String?

    /**
     * Access state of the chapter.
     *
     * Indicates whether the chapter is currently accessible: open, unlocked by the user, locked, or scheduled to unlock
     * on its own. A locked chapter may need payment, waiting, authentication, or another action before it can be read.
     *
     * Defaults to [ContentAccess.Open].
     *
     * On an app without it, setting it does nothing and reading it gives [ContentAccess.Open].
     *
     * @see note
     */
    @get:PreviewApi(since = "1.7.0-pr1", absent = "Open")
    @set:PreviewApi(since = "1.7.0-pr1")
    var contentAccess: ContentAccess

    /**
     * Optional note associated with the chapter.
     *
     * This can include date of availability, locked status, or other context shown to the user
     * alongside the chapter. Content is free-form and source-defined.
     *
     * On an app without it, setting it does nothing and reading it gives `null`.
     */
    @get:PreviewApi(since = "1.7.0-pr1")
    @set:PreviewApi(since = "1.7.0-pr1")
    var note: String?

    /**
     * Thumbnail for the chapter, or `null` if it has none.
     *
     * On an app without it, setting it does nothing and reading it gives `null`.
     */
    @get:PreviewApi(since = "tachiyomix 1.7")
    @set:PreviewApi(since = "tachiyomix 1.7")
    var thumbnail: Thumbnail?

    /**
     * Access state of a chapter.
     */
    @PreviewApi(since = "1.7.0-pr1")
    sealed interface ContentAccess {
        /** Readable without unlocking. */
        @PreviewApi(since = "1.7.0-pr1")
        data object Open : ContentAccess

        /** Unlocked by the user. */
        @PreviewApi(since = "1.7.0-pr1")
        data object Unlocked : ContentAccess

        /** Needs unlocking before it can be read. */
        @PreviewApi(since = "1.7.0-pr1")
        data object Locked : ContentAccess

        /** Locked, and unlocks on its own at [unlockAt]. */
        @PreviewApi(since = "1.7.0-pr1")
        data class Scheduled(val unlockAt: Instant) : ContentAccess
    }

    /**
     * A chapter thumbnail.
     *
     * @property url absolute URL of the image.
     * @property aspectRatio width divided by height.
     */
    @PreviewApi(since = "tachiyomix 1.7")
    class Thumbnail(val url: String, val aspectRatio: Double = 1.0)

    companion object {
        fun create(): SChapter = throw Exception("Stub!")
    }
}
