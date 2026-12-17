package eu.kanade.tachiyomi.extension.all.mangafire

import eu.kanade.tachiyomi.network.HttpException
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.getStringOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.jsoup.Jsoup
import java.io.IOException

@Serializable
class BridgeReply(
    val results: List<BridgeResult> = emptyList(),
    val error: String?,
)

@Serializable
class BridgeResult(
    private val status: Int,
    private val data: JsonElement?,
) {
    fun body(path: String): JsonElement {
        if (status in 200..299 && data != null) return data
        if (status == 404) throw HttpException(status)
        val reply = data as? JsonObject
        if (reply?.getStringOrNull("code") == "captcha_required") {
            throw IOException("Captcha detected. Open in WebView and solve it.")
        }
        val message = listOfNotNull("HTTP $status", reply?.getStringOrNull("message"), path.substringBefore("?")).joinToString(": ")
        throw IOException(message)
    }
}

@Serializable
class ListResponse<T>(
    val data: List<T> = emptyList(),
    val meta: ListMeta?,
)

@Serializable
class ListMeta(
    @SerialName("last_page") val lastPage: Int?,
    @SerialName("has_more") val hasMore: Boolean = false,
)

@Serializable
class DataResponse<T>(val data: T)

@Serializable
class TagDto(val id: Int, val type: String)

@Serializable
class MangaDto(
    val id: String,
    val slug: String?,
    val title: String,
    private val poster: PosterDto?,
) {
    fun toSManga() = SManga.create().apply {
        url = mangaUrl(id, slug)
        title = this@MangaDto.title
        thumbnailUrl = poster?.large ?: poster?.medium ?: poster?.small
    }
}

@Serializable
class MangaDetailsDto(
    private val id: String,
    private val slug: String?,
    private val title: String,
    private val type: String?,
    private val status: String?,
    private val poster: PosterDto?,
    @SerialName("synopsis_html") private val synopsisHtml: String?,
    private val authors: List<EntityDto>?,
    private val artists: List<EntityDto>?,
    private val genres: List<EntityDto>?,
    private val themes: List<EntityDto>?,
    private val demographics: List<EntityDto>?,
    private val formats: List<EntityDto>?,
    private val year: Int?,
    private val rating: RatingDto?,
    @SerialName("alt_titles") private val altTitles: List<String>?,
    private val links: List<LinkDto>?,
) {
    fun toSManga() = SManga.create().apply {
        url = mangaUrl(id, slug)
        title = this@MangaDetailsDto.title
        thumbnailUrl = poster?.large ?: poster?.medium ?: poster?.small
        author = authors?.joinToString { it.name }
        artist = artists?.joinToString { it.name }
        description = MarkdownDescription.Builder()
            .rating(rating?.average?.takeIf { (rating.count ?: 0) > 0 }, votes = rating?.count)
            .info(year?.toString())
            .description(synopsisHtml?.let { Jsoup.parseBodyFragment(it).body() })
            .altTitles(altTitles.orEmpty())
            .links(links.orEmpty().map { it.name to it.url })
            .build()
        genres = buildList {
            type?.replaceFirstChar { it.uppercase() }?.let { add(it) }
            this@MangaDetailsDto.genres?.forEach { add(it.name) }
            demographics?.forEach { add(it.name) }
            themes?.forEach { add(it.name) }
            formats?.forEach { add(it.name) }
        }
        status = when (this@MangaDetailsDto.status?.lowercase()) {
            "releasing" -> SManga.Status.ONGOING
            "finished" -> SManga.Status.COMPLETED
            "on_hiatus" -> SManga.Status.ON_HIATUS
            "discontinued" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        }
    }
}

private fun mangaUrl(id: String, slug: String?) = "/title/$id${slug?.let { "-$it" } ?: ""}"

@Serializable
class PosterDto(val small: String?, val medium: String?, val large: String?)

@Serializable
class EntityDto(val name: String)

@Serializable
class RatingDto(val average: Float?, val count: Int?)

@Serializable
class LinkDto(val name: String, val url: String)

@Serializable
class VolumeDto(
    private val id: String,
    private val number: Float,
    private val name: String?,
    val language: String,
) {
    fun toSChapter(mangaUrl: String): SChapter = SChapter.create().apply {
        val numberText = this@VolumeDto.number.toString().removeSuffix(".0")
        url = "$mangaUrl/volume/$id"
        chapterNumber = this@VolumeDto.number
        name = buildString {
            append("Vol. $numberText")
            if (!this@VolumeDto.name.isNullOrBlank()) {
                append(" - ")
                append(this@VolumeDto.name)
            }
        }
    }
}

@Serializable
class ChapterDto(
    val id: String,
    val number: Float,
    private val name: String?,
    @SerialName("created_at") private val createdAt: Long?,
    val type: String?,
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
class ChapterPagesDto(val pages: PageListDto)

@Serializable
class PageListDto(val items: List<PageDto> = emptyList())

@Serializable
class PageDto(val url: String)
