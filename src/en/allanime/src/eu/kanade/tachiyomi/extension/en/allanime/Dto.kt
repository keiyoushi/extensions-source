package eu.kanade.tachiyomi.extension.en.allanime

import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.Jsoup
import kotlin.time.Instant

@Serializable
class Edges<T>(val edges: List<T>)

@Serializable
class PopularData(
    @SerialName("queryPopular") val popular: PopularMangas?,
)

@Serializable
class PopularMangas(
    @SerialName("recommendations") val mangas: List<PopularManga>,
)

@Serializable
class PopularManga(
    @SerialName("anyCard") val manga: SearchManga?,
)

@Serializable
class SearchData(
    val mangas: Edges<SearchManga>?,
)

@Serializable
class SearchManga(
    @SerialName("_id") val id: String,
    private val name: String,
    private val thumbnail: String?,
    private val englishName: String?,
) {
    fun toSManga() = SManga(
        url = id,
        title = englishName ?: name,
        thumbnailUrl = thumbnail?.toThumbnailUrl(),
    )
}

@Serializable
class MangaUpdateData(
    val manga: Manga?,
    @SerialName("episodeInfos") val chapterList: List<ChapterData>,
)

@Serializable
class Manga(
    @SerialName("_id") private val id: String,
    private val name: String,
    private val englishName: String?,
    private val nativeName: String?,
    private val altNames: List<String>?,
    private val thumbnail: String?,
    private val banner: String?,
    private val description: String?,
    private val authors: List<String>?,
    private val genres: List<String>?,
    private val tags: List<String>?,
    private val status: String?,
    private val countryOfOrigin: String?,
    private val airedStart: AiredDate?,
    private val magazine: String?,
    private val isAdult: Boolean?,
    private val malId: String?,
    private val aniListId: String?,
    private val relatedMangas: List<Related>?,
    private val pageStatus: PageStatus?,
    val availableChaptersDetail: AvailableChaptersDetail,
) {
    fun toSManga() = SManga(
        url = id,
        title = englishName ?: name,
        altTitles = listOfNotNull(name, nativeName) + altNames.orEmpty(),
        thumbnailUrl = thumbnail?.toThumbnailUrl(),
        banner = banner?.takeIf { it.startsWith("http") },
        author = authors.orEmpty().joinToString { it.trim() }.ifEmpty { null },
        status = parseStatus(),
        originalLanguage = when (countryOfOrigin) {
            "JP" -> "ja"
            "KR" -> "ko"
            "CN" -> "zh"
            else -> null
        },
        contentRating = if (isAdult == true) SManga.ContentRating.Adults else null,
        rating = pageStatus?.toRating(),
        stats = SManga.Stats(views = pageStatus?.views),
        description = MarkdownDescription.Builder()
            .description(description?.let { Jsoup.parseBodyFragment(it).body() }, keepNewlines = true)
            .build(),
        genres = (genres.orEmpty() + tags.orEmpty().map(String::tagName)).distinct(),
        extraInfo = listOf(
            SManga.ExtraInfo("Year", airedStart?.year?.toString()),
            SManga.ExtraInfo("Magazine", magazine),
        ),
        readingMode = if ("format:long_strip" in tags.orEmpty()) SManga.ReadingMode.LongStrip else null,
        externalLinks = listOf(
            SManga.ExternalLink("AniList", aniListId?.let { "https://anilist.co/manga/$it" }),
            SManga.ExternalLink("MyAnimeList", malId?.let { "https://myanimelist.net/manga/$it" }),
        ),
        trackers = SManga.Trackers(aniList = aniListId, myAnimeList = malId),
        memo = buildJsonObject {
            relatedMangas?.also { put("relatedMangas", it.toJsonElement()) }
            genres?.also { put("genres", it.toJsonElement()) }
        },
    )

    private fun parseStatus() = when (status) {
        "Releasing" -> SManga.Status.ONGOING
        "Finished" -> SManga.Status.COMPLETED
        "Cancelled" -> SManga.Status.CANCELLED
        "Not Yet Released" -> SManga.Status.UPCOMING
        else -> SManga.Status.UNKNOWN
    }
}

@Serializable
class AiredDate(
    val year: Int?,
)

@Serializable
class PageStatus(
    val views: Long?,
    private val userScoreCount: Int?,
    private val userScoreAverValue: Double?,
) {
    fun toRating() = userScoreCount?.takeIf { it > 0 }?.let { SManga.Rating.of(userScoreAverValue, 10, it) }
}

@Serializable
class Related(
    val mangaId: String,
)

@Serializable
class RelatedData(
    @SerialName("mangas") val search: Edges<SearchManga>?,
    val fewerGenresSearch: Edges<SearchManga>?,
    val mangasWithIds: List<SearchManga>?,
)

@Serializable
class AvailableChaptersDetail(
    val sub: List<String>,
)

@Serializable
class ChapterData(
    @SerialName("episodeIdNum") val chapterNum: JsonPrimitive,
    @SerialName("notes") private val title: String?,
    private val thumbnails: List<String>?,
    private val uploadDates: DateDto?,
) {
    fun toSChapter(mangaId: String, legacySlug: String?) = SChapter(
        // TODO: remove this path after a while, kept for downloaded chapters compatibility
        url = if (legacySlug != null) {
            "/read/$mangaId/$legacySlug/chapter-${chapterNum.content}-sub"
        } else {
            chapterNum.content
        },
        name = buildString {
            append("Chapter ${chapterNum.content}")
            if (!title.isNullOrEmpty() && trailingNumberRegex.find(title)?.value?.toDouble() != chapterNum.double) {
                append(": $title")
            }
        },
        number = chapterNum.double,
        dateUpload = Instant.tryParse(uploadDates?.sub),
        thumbnail = thumbnails?.firstOrNull { THUMBNAIL_PATH in it }?.let { SChapter.Thumbnail("https://$THUMBNAIL_HOST/$it", 16.0 / 9) },
        memo = buildJsonObject {
            put("mangaId", mangaId)
        },
    )
}

private const val THUMBNAIL_HOST = "aln.youtube-anime.com"
private const val THUMBNAIL_PATH = "_tbs/"
private val trailingNumberRegex = Regex("""\d+(?:\.\d+)?$""")

@Serializable
class DateDto(
    val sub: String?,
)

@Serializable
class EncryptedData(
    @SerialName("tobeparsed") val payload: String?,
)

@Serializable
class PageListData(
    @SerialName("chapterPages") private val pageList: Edges<Server>?,
) {
    fun toPageList(): List<Page> = pageList?.edges?.firstOrNull { it.pictureUrls != null }?.toPageList().orEmpty()
}

@Serializable
class Server(
    @SerialName("pictureUrlHead") private val serverUrl: String?,
    val pictureUrls: List<PageUrl>?,
) {
    fun toPageList() = pictureUrls.orEmpty().mapIndexed { index, image ->
        Page(index, imageUrl = serverUrl!!.toHttpUrl().resolve(image.url)!!.toString())
    }
}

@Serializable
class PageUrl(
    val url: String,
)

private fun String.toThumbnailUrl() = if (startsWith("http")) this else "$IMAGE_PROXY/$THUMBNAIL_HOST/$this?w=250"

// theme:male_protagonist
private fun String.tagName() = if (':' in this) {
    substringAfter(':').split('_').joinToString(" ") { word -> word.replaceFirstChar(Char::uppercase) }
} else {
    this
}
