package eu.kanade.tachiyomi.extension.all.mangafire

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.jsoup.Jsoup

@Serializable
class ApiResponse<T>(
    val data: List<T> = emptyList(),
    val meta: ApiMeta?,
)

@Serializable
class ApiMeta(
    val page: Int = 1,
    @SerialName("last_page")
    val lastPage: Int = 1,
    @SerialName("has_more")
    val hasMore: Boolean = false,
)

@Serializable
class TagResponse(val data: List<TagDto> = emptyList())

@Serializable
class TagDto(val id: Int, val type: String)

@Serializable
class MangaDto(
    @SerialName("id")
    private val hid: String,
    private val slug: String?,
    private val title: String,
    private val poster: PosterDto?,
) {
    fun toSManga() = SManga(
        url = "/title/$hid${slug?.let { "-$it" } ?: ""}",
        title = title,
        thumbnailUrl = poster?.large ?: poster?.medium ?: poster?.small,
    )
}

@Serializable
class MangaDetailsResponse(val data: MangaDetailsDto)

@Serializable
class MangaDetailsDto(
    @SerialName("id")
    private val hid: String,
    private val slug: String?,
    private val title: String,
    private val type: String?,
    private val status: String?,
    private val poster: PosterDto?,
    @SerialName("synopsis_html")
    private val synopsisHtml: String?,
    private val authors: List<EntityDto>?,
    private val artists: List<EntityDto>?,
    private val genres: List<EntityDto>?,
    private val themes: List<EntityDto>?,
    private val demographics: List<EntityDto>?,
    private val year: Int?,
    private val rating: RatingDto?,
    @SerialName("alt_titles")
    private val altTitles: List<String>?,
    private val links: List<LinkDto>?,
) {
    fun toSManga() = SManga(
        url = "/title/$hid${slug?.let { "-$it" } ?: ""}",
        title = title,
        thumbnailUrl = poster?.large ?: poster?.medium ?: poster?.small,
        author = authors?.joinToString { it.name },
        artist = artists?.joinToString { it.name },
        description = MarkdownDescription.Builder()
            .rating(rating?.average?.takeIf { (rating.count ?: 0) > 0 }, votes = rating?.count)
            .info(year?.toString())
            .description(synopsisHtml?.let { Jsoup.parseBodyFragment(it).body() })
            .altTitles(altTitles.orEmpty())
            .links(links.orEmpty().mapNotNull { LINK_NAMES[it.site]?.let { name -> name to it.url } })
            .build(),
        genres = buildList {
            type?.replaceFirstChar { it.uppercase() }?.let { add(it) }
            genres?.forEach { add(it.name) }
            demographics?.forEach { add(it.name) }
            themes?.forEach { add(it.name) }
        },
        status = when (status?.lowercase()) {
            "releasing" -> SManga.Status.ONGOING
            "finished" -> SManga.Status.COMPLETED
            "on_hiatus" -> SManga.Status.ON_HIATUS
            "discontinued" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        },
    )

    companion object {
        private val LINK_NAMES = mapOf(
            "mal" to "MyAnimeList",
            "al" to "AniList",
            "mu" to "MangaUpdates",
            "md" to "MangaDex",
            "mb" to "MangaBaka",
        )
    }
}

@Serializable
class PosterDto(
    val small: String?,
    val medium: String?,
    val large: String?,
)

@Serializable
class EntityDto(val name: String)

@Serializable
class RatingDto(
    val average: Float?,
    val count: Int?,
)

@Serializable
class LinkDto(val site: String, val url: String)

@Serializable
class VolumeDto(
    private val id: String,
    private val number: Int,
    private val name: String?,
    val language: String,
) {
    fun toSChapter(mangaUrl: String): SChapter = SChapter(
        url = id,
        chapterNumber = number.toFloat(),
        name = buildString {
            append("Vol. ${this@VolumeDto.number}")
            if (!name.isNullOrBlank()) {
                append(" - ")
                append(name)
            }
        },
        memo = buildJsonObject {
            put("mangaUrl", mangaUrl)
            put("isVolume", true)
        },
    )
}

@Serializable
class ChapterDto(
    private val id: String,
    private val number: Float,
    private val name: String?,
    @SerialName("created_at")
    private val createdAt: Long?,
    private val type: String?,
) {
    fun toSChapter(mangaUrl: String, langCode: String): SChapter = SChapter(
        url = id,
        memo = buildJsonObject { put("mangaUrl", mangaUrl) },
        chapterNumber = number,
        name = buildString {
            append("Ch. ${number.toString().removeSuffix(".0")}")
            if (!name.isNullOrBlank()) {
                append(" - ")
                append(name)
            }
        },
        scanlators = listOfNotNull(type),
        dateUpload = createdAt?.let { it * 1000 } ?: 0L,
    )
}

@Serializable
class PagesResponse(val data: ChapterDataDto)

@Serializable
class ChapterDataDto(val pages: PagesDto)

@Serializable
class PagesDto(val items: List<PageDto>)

@Serializable
class PageDto(val url: String)
