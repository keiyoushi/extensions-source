package eu.kanade.tachiyomi.source.model

import eu.kanade.tachiyomi.annotations.PreviewApi
import eu.kanade.tachiyomi.source.Source
import kotlinx.serialization.json.JsonObject

@Suppress("UNUSED", "PropertyName")
interface SManga {

    var url: String

    var title: String

    var thumbnail_url: String?

    var artist: String?

    var author: String?

    var status: Int

    var description: String?

    var genre: String?

    var update_strategy: UpdateStrategy

    /**
     * Extra metadata associated with the manga.
     *
     * The JSON object is not visible to users and intended for internal or source-specific
     * purposes. Apps may define their own namespaced keys (e.g., `"mihon.*"`) for sources to populate.
     *
     * This allows apps to attach and ask for custom information without affecting the visible
     * manga data.
     *
     * @since tachiyomix 1.6
     */
    var memo: JsonObject

    var initialized: Boolean

    /**
     * Alternative titles for the manga.
     *
     * This list can include official translations, romanizations,
     * or other titles the series is known by in different regions or languages.
     *
     * On an app without it, setting it does nothing and reading it gives an empty list.
     */
    @get:PreviewApi(since = "1.7.0-pr1")
    @set:PreviewApi(since = "1.7.0-pr1")
    var altTitles: List<String>

    /**
     * URL of the manga's banner image.
     *
     * Typically, a wide image shown in headers or detailed views.
     * May be `null` if the source does not provide one.
     *
     * On an app without it, setting it does nothing and reading it gives `null`.
     */
    @get:PreviewApi(since = "1.7.0-pr1")
    @set:PreviewApi(since = "1.7.0-pr1")
    var banner: String?

    /**
     * Primary language of the manga.
     *
     * Expected to be a valid IETF BCP 47 language tag, for example:
     * * `"en"` → English
     * * `"en-US"` → English (United States)
     * * `"zh-Hant"` → Traditional Chinese
     * * `"es-419"` → Spanish (Latin America)
     * * `"mul"` → Multiple languages
     * * `"und"` → Undetermined
     *
     * If [Source.language] is not `"mul"`, any non-null value must match it.
     * A `null` value should be treated as [Source.language].
     *
     * On an app without it, setting it does nothing and reading it gives `null`.
     *
     * @see Source.language
     * @see SChapter.language
     */
    @get:PreviewApi(since = "1.7.0-pr1")
    @set:PreviewApi(since = "1.7.0-pr1")
    var language: String?

    /**
     * Language the manga was first published in, as an IETF BCP 47 tag, or `null` if unknown.
     *
     * On an app without it, setting it does nothing and reading it gives `null`.
     */
    @get:PreviewApi(since = "tachiyomix 1.7")
    @set:PreviewApi(since = "tachiyomix 1.7")
    var originalLanguage: String?

    /**
     * Sexual content rating of the manga.
     *
     * Indicates how suitable the manga's content is for different audiences, from [SexualContent.Safe] for no
     * sexual content to [SexualContent.Pornographic] for explicit content. Mostly relevant for sources with an
     * `isNsfw` marker.
     *
     * Defaults to [SexualContent.Safe].
     *
     * On an app without it, setting it does nothing and reading it gives [SexualContent.Safe].
     */
    @get:PreviewApi(since = "1.7.0-pr1", absent = "Safe")
    @set:PreviewApi(since = "1.7.0-pr1")
    var sexualContent: SexualContent

    /**
     * Rating as a percentile, 0 to 100, or `null` if none.
     *
     * On an app without it, setting it does nothing and reading it gives `null`.
     */
    @Deprecated("Provide SManga.rating instead")
    @get:PreviewApi(since = "1.7.0-pr1")
    @set:PreviewApi(since = "1.7.0-pr1")
    var score: Int?

    /**
     * Manga genres, one per item.
     *
     * On an app without it, setting it does nothing and reading it gives an empty list.
     */
    @get:PreviewApi(since = "1.7.0-pr1")
    @set:PreviewApi(since = "1.7.0-pr1")
    var genres: List<String>

    /**
     * Preferred reading mode provided by the source, or the majority from the source.
     *
     * Leave it `null` if the source provides entries of various modes and doesn't provide explicit data.
     *
     * On an app without it, setting it does nothing and reading it gives `null`.
     */
    @get:PreviewApi(since = "1.7.0-pr1")
    @set:PreviewApi(since = "1.7.0-pr1")
    var readingMode: ReadingMode?

    /**
     * Rating of the manga on the source, or `null` if it has none.
     *
     * On an app without it, setting it does nothing and reading it gives `null`.
     */
    @get:PreviewApi(since = "tachiyomix 1.7")
    @set:PreviewApi(since = "tachiyomix 1.7")
    var rating: Rating?

    /**
     * Ids of the manga on trackers, each as that tracker's own URLs use it. Values are not empty.
     *
     * On an app without it, setting it does nothing and reading it gives an empty map.
     */
    @get:PreviewApi(since = "tachiyomix 1.7")
    @set:PreviewApi(since = "tachiyomix 1.7")
    var trackers: Map<Tracker, String>

    /**
     * Links to other pages about the manga, such as its official site or stores, in the source's order.
     *
     * On an app without it, setting it does nothing and reading it gives an empty list.
     */
    @get:PreviewApi(since = "tachiyomix 1.7")
    @set:PreviewApi(since = "tachiyomix 1.7")
    var externalLinks: List<ExternalLink>

    /**
     * Sexual content level of a manga.
     */
    @PreviewApi(since = "1.7.0-pr1")
    enum class SexualContent {
        /** No sexual themes, nudity or innuendo. */
        Safe,

        /** Innuendo, fanservice or swimwear, with intimacy only implied. */
        Suggestive,

        /** Partial nudity and obscured sex scenes. */
        Sensual,

        /** Full nudity and graphic sex scenes, short of showing penetration. */
        Erotic,

        /** Explicit sex acts made mainly for arousal. */
        Pornographic,
    }

    /**
     * Reading mode a source prefers for a manga.
     */
    @PreviewApi(since = "1.7.0-pr1")
    enum class ReadingMode {
        /** Pages read from right to left, as in most manga. */
        RightToLeft,

        /** Pages read from left to right, as in most comics. */
        LeftToRight,

        /** One continuous vertical strip, as in most webtoons. */
        LongStrip,
    }

    /**
     * A rating.
     *
     * @property score percentile, 0 to 100.
     * @property votes number of ratings behind [score], not negative, or `null` if unknown.
     */
    @PreviewApi(since = "tachiyomix 1.7")
    class Rating(val score: Int, val votes: Int? = null)

    /**
     * A link to another page about the manga.
     *
     * @property label the link's text, not empty.
     * @property url absolute URL.
     * @property language language of what the link points to, as an IETF BCP 47 tag, or `null` if unknown.
     */
    @PreviewApi(since = "tachiyomix 1.7")
    class ExternalLink(val label: String, val url: String, val language: String? = null)

    /**
     * A tracker whose ids are the same wherever they are used.
     */
    @PreviewApi(since = "tachiyomix 1.7")
    enum class Tracker {
        AniList,
        Bangumi,
        Comick,
        Hikka,
        Kitsu,
        MangaBaka,
        MangaUpdates,
        MyAnimeList,
        Shikimori,
        AnimePlanet,
        NovelUpdates,
    }

    companion object {
        const val UNKNOWN = 0
        const val ONGOING = 1
        const val COMPLETED = 2
        const val LICENSED = 3
        const val PUBLISHING_FINISHED = 4
        const val CANCELLED = 5
        const val ON_HIATUS = 6

        /**
         * Status of a series that was dropped.
         */
        @PreviewApi(since = "tachiyomix#38")
        const val DROPPED = 7

        /**
         * Status of a series that is announced but not yet published.
         */
        @PreviewApi(since = "tachiyomix#38")
        const val UPCOMING = 8

        fun create(): SManga = throw Exception("Stub!")
    }
}
