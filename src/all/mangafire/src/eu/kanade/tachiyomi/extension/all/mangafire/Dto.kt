package eu.kanade.tachiyomi.extension.all.mangafire

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.string
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.jsoup.Jsoup

@Serializable
class ApiResponse<T>(
    val items: List<T> = emptyList(),
    val meta: ApiMeta? = null,
)

@Serializable
class ApiMeta(
    val lastPage: Int = 1,
    val hasNext: Boolean = false,
)

@Serializable
class TagResponse(val data: List<TagDto> = emptyList())

@Serializable
class TagDto(val id: Int, val type: String)

@Serializable
class MangaDto(
    private val hid: String,
    private val slug: String? = null,
    private val title: String,
    private val poster: PosterDto? = null,
) {
    fun toSManga() = SManga.create().apply {
        url = "/title/$hid${slug?.let { "-$it" } ?: ""}"
        title = this@MangaDto.title
        thumbnailUrl = poster?.large ?: poster?.medium ?: poster?.small
    }
}

@Serializable
class MangaDetailsResponse(val data: MangaDetailsDto)

@Serializable
class MangaDetailsDto(
    private val hid: String,
    private val slug: String? = null,
    private val title: String,
    private val type: String? = null,
    private val status: String? = null,
    private val poster: PosterDto? = null,
    private val synopsisHtml: String? = null,
    private val authors: List<EntityDto>? = null,
    private val artists: List<EntityDto>? = null,
    private val genres: List<EntityDto>? = null,
    private val themes: List<EntityDto>? = null,
    private val demographics: List<EntityDto>? = null,
    private val year: Int? = null,
    private val rating: Float? = null,
    private val ratingCount: Int? = null,
    private val altTitles: List<String>? = null,
    // Object of site links, or an empty array when the title has none
    private val links: JsonElement? = null,
) {
    fun toSManga() = SManga.create().apply {
        url = "/title/$hid${slug?.let { "-$it" } ?: ""}"
        title = this@MangaDetailsDto.title
        thumbnailUrl = poster?.large ?: poster?.medium ?: poster?.small
        author = authors?.joinToString { it.title }
        artist = artists?.joinToString { it.title }
        description = MarkdownDescription.Builder()
            .rating(this@MangaDetailsDto.rating?.takeIf { (ratingCount ?: 0) > 0 }, votes = ratingCount)
            .info(year?.toString())
            .description(synopsisHtml?.let { Jsoup.parseBodyFragment(it).body() })
            .altTitles(this@MangaDetailsDto.altTitles.orEmpty())
            .links((links as? JsonObject).orEmpty().mapNotNull { (key, url) -> LINK_NAMES[key]?.let { it to url.string } })
            .build()
        genres = buildList {
            type?.replaceFirstChar { it.uppercase() }?.let { add(it) }
            this@MangaDetailsDto.genres?.forEach { add(it.title) }
            demographics?.forEach { add(it.title) }
            themes?.forEach { add(it.title) }
        }
        status = when (this@MangaDetailsDto.status?.lowercase()) {
            "releasing" -> SManga.Status.ONGOING
            "finished" -> SManga.Status.COMPLETED
            "on_hiatus" -> SManga.Status.ON_HIATUS
            "discontinued" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        }
    }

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
class PosterDto(val small: String? = null, val medium: String? = null, val large: String? = null)

@Serializable
class EntityDto(val title: String)

@Serializable
class VolumeDto(
    private val id: Int,
    private val number: Int,
    private val name: String? = null,
    val language: String,
) {
    fun toSChapter(mangaUrl: String): SChapter = SChapter.create().apply {
        url = "$mangaUrl/volume/$id"
        chapterNumber = this@VolumeDto.number.toFloat()
        name = buildString {
            append("Vol. ${this@VolumeDto.number}")
            if (!this@VolumeDto.name.isNullOrBlank()) {
                append(" - ")
                append(this@VolumeDto.name)
            }
        }
    }
}

@Serializable
class ChapterDto(
    private val id: Int,
    private val number: Float,
    private val name: String? = null,
    private val createdAt: Long? = null,
    private val type: String? = null,
) {
    fun toSChapter(mangaUrl: String, langCode: String): SChapter = SChapter.create().apply {
        val numberText = this@ChapterDto.number.toString().removeSuffix(".0")
        url = "$mangaUrl/$id-chapter-$numberText-$langCode"
        chapterNumber = this@ChapterDto.number
        name = buildString {
            append("Ch. $numberText")
            if (!this@ChapterDto.name.isNullOrBlank()) {
                append(" - ")
                append(this@ChapterDto.name)
            }
        }
        scanlators = listOfNotNull(type)
        createdAt?.let { dateUpload = it * 1000 }
    }
}

@Serializable
class PagesResponse(val data: ChapterDataDto)

@Serializable
class ChapterDataDto(val pages: List<PageDto>)

@Serializable
class PageDto(val url: String)
