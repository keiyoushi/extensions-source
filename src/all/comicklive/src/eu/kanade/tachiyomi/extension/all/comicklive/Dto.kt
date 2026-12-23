package eu.kanade.tachiyomi.extension.all.comicklive

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonTransformingSerializer
import kotlinx.serialization.json.buildJsonObject
import org.jsoup.Jsoup
import kotlin.time.Instant

// The site's line breaks stay: its descriptions are Markdown, often with a list of links
private val SPACES = Regex("""[^\S\n]+""")
private val SENTENCE_END = Regex("""(?<=[^.]{12})(?<!\bMr|\bMs|\bMrs|\bDr|\bProf|\bSr|\bJr|\bVol|\bCh)\.\s+""")
private val COLON_END = Regex("""(?<=[^:]{12})(?<!\b[a-zA-Z]{1,10}):\s+""")

@Serializable
class Data<T>(
    val data: T,
)

@Serializable
class SearchResponse(
    val data: List<BrowseComic>,
    @SerialName("next_cursor")
    val cursor: String?,
)

@Serializable
class BrowseComic(
    @SerialName("default_thumbnail")
    private val thumbnail: String?,
    private val slug: String,
    private val title: String,
) {
    fun toSManga() = SManga(url = slug, title = title, thumbnailUrl = thumbnail)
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
    private val thumbnail: String,
    private val status: Int,
    @SerialName("translation_completed")
    private val translationCompleted: Boolean,
    private val artists: List<Name>,
    private val authors: List<Name>,
    private val desc: String?,
    @SerialName("content_rating")
    private val contentRating: String,
    private val country: String,
    @SerialName("demographic_name")
    private val demographic: String?,
    private val year: Int?,
    @SerialName("bayesian_rating")
    private val rating: String?,
    @SerialName("rating_count")
    private val votes: Int?,
    @SerialName("user_follow_count")
    private val followers: Long?,
    @SerialName("md_comic_md_genres")
    private val genres: List<Genres>,
    @SerialName("md_titles")
    @Serializable(with = TitleTransform::class)
    private val titles: List<Title>,
    @SerialName("mu_comics")
    private val mangaUpdates: MangaUpdates?,
    @Serializable(with = LinksTransform::class)
    private val links: Links?,
    @SerialName("relate_from")
    private val relations: List<Relation>?,
) {
    fun toSManga() = SManga(
        url = slug,
        title = title,
        altTitles = titles.map { it.title },
        thumbnailUrl = thumbnail,
        artist = artists.joinToString { it.name }.ifEmpty { null },
        author = authors.joinToString { it.name }.ifEmpty { null },
        status = when (status) {
            1 -> SManga.Status.ONGOING
            2 -> if (translationCompleted) SManga.Status.COMPLETED else SManga.Status.PUBLISHING_FINISHED
            3 -> SManga.Status.CANCELLED
            4 -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        },
        originalLanguage = when (country) {
            "jp" -> "ja"
            "kr" -> "ko"
            "cn", "zh" -> "zh"
            "gb", "en" -> "en"
            else -> null
        },
        contentRating = when (contentRating) {
            "safe" -> SManga.ContentRating.Everyone
            "suggestive" -> SManga.ContentRating.Teen
            "erotica" -> SManga.ContentRating.Mature
            else -> null
        },
        rating = votes?.takeIf { it > 0 }?.let { SManga.Rating.of(rating?.toDoubleOrNull(), 10, it) },
        description = MarkdownDescription.Builder()
            .markdown(
                desc?.let { Jsoup.parseBodyFragment(it).wholeText() }
                    ?.replace(SPACES, " ")
                    ?.replace(SENTENCE_END, ".\n\n")
                    ?.replace(COLON_END, ":\n\n"),
            )
            .build(),
        genres = buildList {
            when (country) {
                "jp" -> add("Manga")
                "kr" -> add("Manhwa")
                "cn", "zh" -> add("Manhua")
            }
            when (contentRating) {
                "suggestive" -> add("Content Rating: Suggestive")
                "erotica" -> add("Content Rating: Erotica")
            }
            if (!demographic.isNullOrEmpty()) add(demographic.replaceFirstChar(Char::uppercase))
            addAll(genres.map { it.genres.name })
        },
        externalLinks = listOf(
            SManga.ExternalLink("Raw", links?.raw),
            SManga.ExternalLink("Official English", links?.engtl, "en"),
            SManga.ExternalLink("BookWalker", links?.bw?.let { "https://bookwalker.jp/$it" }),
            SManga.ExternalLink("Amazon", links?.amz),
            SManga.ExternalLink("eBookJapan", links?.ebj),
            SManga.ExternalLink("CDJapan", links?.cdj),
        ),
        extraInfo = listOf(
            SManga.ExtraInfo("Published", year?.takeIf { it > 0 }?.toString()),
            SManga.ExtraInfo("Publishers", mangaUpdates?.publishers.orEmpty().map { it.publisher.title }),
        ),
        trackers = SManga.Trackers(
            aniList = links?.al,
            // Some series have the slug here, not the id
            kitsu = links?.kt?.takeIf { it.toIntOrNull() != null },
            // In base 36, like in MangaUpdates links; plain numbers are its old ids
            mangaUpdates = links?.mu?.takeIf { it.toIntOrNull() == null }?.toLongOrNull(36)?.toString(),
            myAnimeList = links?.mal,
            animePlanet = links?.ap,
            novelUpdates = links?.nu,
        ),
        stats = SManga.Stats(followers = followers?.takeIf { it > 0 }),
        readingMode = SManga.ReadingMode.LongStrip.takeIf { genres.any { it.genres.name == "Long Strip" } },
        memo = buildJsonObject {
            put("relations", relations.orEmpty().map { it.comic }.toJsonElement())
        },
    )

    @Serializable
    class Name(
        val name: String,
    )

    @Serializable
    class Title(
        val title: String,
    )

    @Serializable
    class Genres(
        @SerialName("md_genres")
        val genres: Name,
    )

    @Serializable
    class MangaUpdates(
        @SerialName("mu_comic_publishers")
        val publishers: List<Publisher>?,
    )

    @Serializable
    class Publisher(
        @SerialName("mu_publishers")
        val publisher: Title,
    )

    @Serializable
    class Links(
        val raw: String?,
        val engtl: String?,
        val bw: String?,
        val amz: String?,
        val ebj: String?,
        val cdj: String?,
        val al: String?,
        val ap: String?,
        val kt: String?,
        val mal: String?,
        val mu: String?,
        val nu: String?,
    )

    @Serializable
    class Relation(
        @SerialName("relate_to")
        val comic: BrowseComic,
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

object LinksTransform : JsonTransformingSerializer<ComicData.Links>(ComicData.Links.serializer()) {
    // No links is an empty array
    override fun transformDeserialize(element: JsonElement) = element as? JsonObject ?: JsonObject(emptyMap())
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
        private val lang: String,
        private val title: String?,
        @SerialName("created_at")
        private val createdAt: String,
        @SerialName("group_name")
        private val groups: List<String>,
        @SerialName("up_count")
        private val likes: Long?,
    ) {
        fun toSChapter(mangaSlug: String) = SChapter(
            url = "/comic/$mangaSlug/$hid-chapter-$chap-$lang",
            name = buildString {
                if (!vol.isNullOrBlank()) {
                    append("Vol. ", vol, " ")
                }
                append("Ch. ", chap)
                if (!title.isNullOrBlank()) {
                    append(": ", title)
                }
            },
            volume = vol?.toIntOrNull(),
            number = chap.toDoubleOrNull(),
            scanlators = groups,
            dateUpload = Instant.tryParse(createdAt),
            language = lang,
            stats = SChapter.Stats(likes = likes?.takeIf { it > 0 }),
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
