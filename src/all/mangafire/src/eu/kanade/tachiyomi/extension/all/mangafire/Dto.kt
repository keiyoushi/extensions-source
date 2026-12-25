package eu.kanade.tachiyomi.extension.all.mangafire

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup

@Serializable
class ApiResponse<T>(
    val data: List<T>,
    val meta: ApiMeta?,
)

@Serializable
class ApiMeta(
    @SerialName("last_page") val lastPage: Int = 1,
    @SerialName("has_more") val hasMore: Boolean = false,
)

@Serializable
class FilterOptionsResponse(val data: FilterOptionsDto)

@Serializable
class FilterOptionsDto(
    val genres: List<FilterOptionDto> = emptyList(),
    val themes: List<FilterOptionDto> = emptyList(),
    val demographics: List<FilterOptionDto> = emptyList(),
)

@Serializable
class FilterOptionDto(val id: Int, val name: String)

@Serializable
class TagResponse(val data: List<TagDto>)

@Serializable
class TagDto(val id: Int, val type: String)

@Serializable
class MangaDto(
    private val url: String,
    private val title: String,
    private val poster: PosterDto?,
) {
    fun toSManga() = SManga(
        url = url,
        title = title,
        thumbnailUrl = poster?.large,
    )
}

@Serializable
class MangaDetailsResponse(val data: MangaDetailsDto)

@Serializable
class MangaDetailsDto(
    private val url: String,
    private val title: String,
    private val type: String?,
    private val status: String?,
    @SerialName("content_rating") private val contentRating: String?,
    private val poster: PosterDto?,
    @SerialName("synopsis_html") private val synopsisHtml: String?,
    private val authors: List<EntityDto>?,
    private val artists: List<EntityDto>?,
    private val genres: List<EntityDto>?,
    private val themes: List<EntityDto>?,
    private val demographics: List<EntityDto>?,
    private val formats: List<EntityDto>?,
    private val year: Int?,
    private val follows: Long?,
    private val rating: RatingDto?,
    @SerialName("alt_titles") private val altTitles: List<String>?,
    private val links: List<LinkDto>?,
) {
    fun toSManga() = SManga(
        url = url,
        title = title,
        altTitles = altTitles.orEmpty(),
        thumbnailUrl = poster?.large,
        author = authors?.joinToString { it.name },
        artist = artists?.joinToString { it.name },
        status = when (status) {
            "releasing" -> SManga.Status.ONGOING
            "finished" -> SManga.Status.COMPLETED
            "on_hiatus" -> SManga.Status.ON_HIATUS
            "discontinued" -> SManga.Status.CANCELLED
            "not_yet_released" -> SManga.Status.UPCOMING
            else -> SManga.Status.UNKNOWN
        },
        originalLanguage = when (type) {
            "manga" -> "ja"
            "manhwa" -> "ko"
            "manhua" -> "zh"
            else -> null
        },
        contentRating = when (contentRating) {
            "safe" -> SManga.ContentRating.Everyone
            "suggestive" -> SManga.ContentRating.Teen
            "erotica" -> SManga.ContentRating.Mature
            "pornographic" -> SManga.ContentRating.Adults
            else -> null
        },
        rating = rating?.takeIf { it.count > 0 }?.let { SManga.Rating.of(it.average, max = 10, votes = it.count) },
        description = MarkdownDescription.Builder()
            .description(synopsisHtml?.let { Jsoup.parseBodyFragment(it).body() })
            .build(),
        genres = buildList {
            type?.replaceFirstChar { it.uppercase() }?.let { add(it) }
            genres?.forEach { add(it.name) }
            demographics?.forEach { add(it.name) }
            themes?.forEach { add(it.name) }
            formats?.forEach { add(it.name) }
        },
        externalLinks = links.orEmpty().map { SManga.ExternalLink(it.name, it.url) },
        extraInfo = listOf(SManga.ExtraInfo("Year", year?.toString())),
        trackers = SManga.Trackers(
            aniList = trackerId("al"),
            mangaBaka = trackerId("mb"),
            // Base 36 form of the series id
            mangaUpdates = trackerId("mu")?.toLongOrNull(36)?.toString(),
            myAnimeList = trackerId("mal"),
        ),
        stats = SManga.Stats(followers = follows),
        readingMode = SManga.ReadingMode.LongStrip.takeIf { formats.orEmpty().any { it.name == "Long Strip" } },
    )

    private fun trackerId(site: String) = links?.firstOrNull { it.site == site }?.url?.toHttpUrlOrNull()?.pathSegments?.lastOrNull()
}

@Serializable
class PosterDto(val large: String?)

@Serializable
class EntityDto(val name: String)

@Serializable
class RatingDto(val average: Double?, val count: Int)

@Serializable
class LinkDto(val site: String, val name: String, val url: String)

@Serializable
class VolumeDto(
    private val id: String,
    private val number: Double,
    private val name: String?,
    @SerialName("poster_url") private val posterUrl: String?,
) {
    fun toSChapter(memo: JsonObject): SChapter {
        val numberText = number.toString().removeSuffix(".0")
        return SChapter(
            url = MangaFire.VOLUME_PREFIX + id,
            name = if (name.isNullOrBlank()) "Vol. $numberText" else "Vol. $numberText - $name",
            number = number,
            thumbnail = posterUrl?.let { SChapter.Thumbnail(it, aspectRatio = 2.0 / 3) },
            memo = memo,
        )
    }
}

@Serializable
class ChapterDto(
    private val id: String,
    private val number: Double,
    private val name: String?,
    private val volume: Double?,
    @SerialName("created_at") private val createdAt: Long?,
    private val type: String?,
) {
    fun toSChapter(memo: JsonObject): SChapter {
        val numberText = number.toString().removeSuffix(".0")
        return SChapter(
            url = id,
            name = if (name.isNullOrBlank()) "Ch. $numberText" else "Ch. $numberText - $name",
            volume = volume?.toInt(),
            number = number,
            scanlators = listOfNotNull(type),
            dateUpload = createdAt?.let { it * 1000 } ?: 0L,
            memo = memo,
        )
    }
}

@Serializable
class PagesResponse(val data: ChapterDataDto)

@Serializable
class ChapterDataDto(val pages: PageListDto)

@Serializable
class PageListDto(val items: List<PageDto>)

@Serializable
class PageDto(val url: String)
