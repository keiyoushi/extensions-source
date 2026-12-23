package eu.kanade.tachiyomi.extension.all.comicklive

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.getStringOrNull
import keiyoushi.utils.toMangaLanguage
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonTransformingSerializer
import org.jsoup.Jsoup
import kotlin.time.Instant

@Serializable
class Data<T>(
    val data: T,
)

@Serializable
class SearchResponse(
    val data: List<BrowseComic>,
    @SerialName("next_cursor")
    val cursor: String? = null,
)

@Serializable
class BrowseComic(
    @SerialName("default_thumbnail")
    private val thumbnail: String,
    private val slug: String,
    private val title: String,
) {
    fun toSManga() = SManga.create().apply {
        url = slug
        title = this@BrowseComic.title
        thumbnailUrl = thumbnail
    }
}

@Serializable
class Metadata(
    val genres: List<Name>,
    val tags: List<Name>,
) {
    @Serializable
    class Name(
        val name: String,
        val slug: String,
    )
}

@Serializable
class ComicData(
    private val title: String,
    private val slug: String,
    @SerialName("default_thumbnail")
    private val thumbnail: String?,
    private val status: Int,
    @SerialName("translation_completed")
    private val translationCompleted: Boolean,
    private val artists: List<Name>,
    private val authors: List<Name>,
    @SerialName("parsed")
    private val descriptionHtml: String?,
    @SerialName("content_rating")
    private val contentRating: String?,
    private val country: String?,
    @SerialName("demographic_name")
    private val demographic: String?,
    private val year: Int?,
    @SerialName("bayesian_rating")
    private val rating: String?,
    @SerialName("rating_count")
    private val ratingCount: Int,
    @SerialName("user_follow_count")
    private val followers: Long,
    // Both are an empty array when the site has nothing for them
    private val anime: JsonElement?,
    private val links: JsonElement?,
    @SerialName("mu_comics")
    private val mangaUpdates: MangaUpdatesData?,
    @SerialName("langList")
    private val languages: List<Language>,
    @SerialName("md_comic_md_genres")
    private val genres: List<Genres>,
    @SerialName("md_titles")
    @Serializable(with = TitleTransform::class)
    private val titles: List<Title>,
) {
    fun toSManga(baseUrl: String) = SManga(
        url = slug,
        title = title,
        altTitles = titles.map { it.title },
        thumbnailUrl = thumbnail,
        author = authors.joinToString { it.name }.ifEmpty { null },
        artist = artists.joinToString { it.name }.ifEmpty { null },
        status = when (status) {
            1 -> SManga.Status.ONGOING
            2 -> if (translationCompleted) SManga.Status.COMPLETED else SManga.Status.PUBLISHING_FINISHED
            3 -> SManga.Status.CANCELLED
            4 -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        },
        // The list starts with two menu entries
        language = languages.map { it.value }.filter { it != "settings" && it != "all" }.toMangaLanguage(),
        originalLanguage = origin?.language,
        contentRating = when (contentRating) {
            "safe" -> SManga.ContentRating.Everyone
            "suggestive" -> SManga.ContentRating.Teen
            "erotica" -> SManga.ContentRating.Mature
            else -> null
        },
        rating = if (ratingCount > 0) SManga.Rating.of(rating?.toDouble(), 10, ratingCount) else null,
        description = MarkdownDescription.Builder()
            .description(descriptionHtml?.let { Jsoup.parseBodyFragment(it, baseUrl).body() })
            .build(),
        genres = buildList {
            origin?.let { add(it.type) }
            when (contentRating) {
                "suggestive" -> add("Content Rating: Suggestive")
                "erotica" -> add("Content Rating: Erotica")
            }
            if (!demographic.isNullOrEmpty()) add(demographic.replaceFirstChar(Char::uppercase))
            genres.mapTo(this) { it.genres.name }
        },
        externalLinks = listOf(
            SManga.ExternalLink("Official English", link("engtl")),
            SManga.ExternalLink("Raw", link("raw")),
            SManga.ExternalLink("AniList", link("al")?.let { "https://anilist.co/manga/$it" }),
            SManga.ExternalLink("MyAnimeList", link("mal")?.let { "https://myanimelist.net/manga/$it" }),
            SManga.ExternalLink("MangaUpdates", mangaUpdatesId()?.let { "https://www.mangaupdates.com/series/$it" }),
            SManga.ExternalLink("Kitsu", link("kt")?.let { "https://kitsu.app/manga/$it" }),
            SManga.ExternalLink("Anime-Planet", link("ap")?.let { "https://www.anime-planet.com/manga/$it" }),
            SManga.ExternalLink("NovelUpdates", link("nu")?.let { "https://www.novelupdates.com/series/$it" }),
            SManga.ExternalLink("BookWalker", link("bw")?.let { "https://bookwalker.jp/$it" }),
            SManga.ExternalLink("Amazon", link("amz")),
            SManga.ExternalLink("CDJapan", link("cdj")),
            SManga.ExternalLink("eBookJapan", link("ebj")),
        ),
        extraInfo = listOf(
            SManga.ExtraInfo("Published", year?.takeIf { it > 0 }?.toString()),
            SManga.ExtraInfo("Publishers", mangaUpdates?.publishers.orEmpty().map { it.publisher.title }),
            SManga.ExtraInfo("Anime start", anime.value("start")),
            SManga.ExtraInfo("Anime end", anime.value("end")),
        ),
        trackers = SManga.Trackers(
            aniList = link("al"),
            // Some are slugs
            kitsu = link("kt")?.takeIf { it.toIntOrNull() != null },
            mangaUpdates = mangaUpdatesId()?.toLongOrNull(36)?.toString(),
            myAnimeList = link("mal"),
            animePlanet = link("ap"),
            novelUpdates = link("nu"),
        ),
        stats = SManga.Stats(followers = followers),
        initialized = true,
    )

    private val origin get() = when (country?.lowercase()) {
        "jp" -> Origin("Manga", "ja")
        "cn" -> Origin("Manhua", "zh")
        "kr" -> Origin("Manhwa", "ko")
        else -> null
    }

    private class Origin(val type: String, val language: String)

    private fun link(site: String) = links.value(site)

    private fun JsonElement?.value(key: String) = (this as? JsonObject)?.getStringOrNull(key)

    // Current ids are 7 characters in base 36, the shorter ones are dead
    private fun mangaUpdatesId() = link("mu")?.takeIf { it.length == 7 }

    @Serializable
    class Name(
        val name: String,
    )

    @Serializable
    class Title(
        val title: String,
    )

    @Serializable
    class Language(
        val value: String,
    )

    @Serializable
    class Genres(
        @SerialName("md_genres")
        val genres: Name,
    )

    @Serializable
    class MangaUpdatesData(
        @SerialName("mu_comic_publishers")
        val publishers: List<Publisher>,
    )

    @Serializable
    class Publisher(
        @SerialName("mu_publishers")
        val publisher: Title,
    )
}

object TitleTransform : JsonTransformingSerializer<List<ComicData.Title>>(
    ListSerializer(ComicData.Title.serializer()),
) {
    override fun transformDeserialize(element: JsonElement): JsonElement {
        if (element !is JsonObject) return element
        return JsonArray(element.values.toList())
    }
}

@Serializable
class ChapterList(
    val data: List<Chapter>,
    val pagination: Pagination,
) {
    @Serializable
    class Chapter(
        private val hid: String,
        private val chap: String,
        private val vol: String?,
        val lang: String,
        private val title: String?,
        @SerialName("created_at")
        private val createdAt: String,
        @SerialName("group_name")
        private val groups: List<String>,
        @SerialName("up_count")
        private val upvotes: Long,
    ) {
        val number get() = chap.toDoubleOrNull() ?: Double.NaN

        fun toSChapter(slug: String) = SChapter(
            url = "/comic/$slug/$hid-chapter-$chap-$lang",
            name = buildString {
                if (!vol.isNullOrBlank()) append("Vol. ", vol, " ")
                append("Ch. ", chap)
                if (!title.isNullOrBlank()) append(": ", title)
            },
            volume = vol?.toIntOrNull(),
            number = number,
            scanlators = groups,
            dateUpload = Instant.tryParse(createdAt),
            language = lang,
            stats = SChapter.Stats(likes = upvotes),
        )
    }

    @Serializable
    class Pagination(
        @SerialName("last_page")
        val lastPage: Int,
    )
}

@Serializable
class PageListData(
    val chapter: ChapterData,
) {
    @Serializable
    class ChapterData(
        val images: List<Image>,
    ) {
        @Serializable
        class Image(
            val url: String,
        )
    }
}
