package eu.kanade.tachiyomi.multisrc.renascans

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.Jsoup
import kotlin.time.Instant

@Serializable
class MangaDto(
    private val title: String,
    private val slug: String,
    private val cover: String?,
    private val status: String?,
    private val type: String?,
    private val genres: List<String> = emptyList(),
) {
    fun toSManga(baseUrl: String) = SManga.create().apply {
        url = slug
        title = this@MangaDto.title
        thumbnailUrl = cover?.toCoverUrl(baseUrl)
        genres = genreOf(type, this@MangaDto.genres)
        status = statusOf(this@MangaDto.status)
    }
}

@Serializable
class MangaDetailsDto(
    private val title: String,
    private val slug: String,
    private val cover: String?,
    private val description: String?,
    private val author: String?,
    private val artist: String?,
    private val status: String?,
    private val type: String?,
    private val genres: List<String> = emptyList(),
    @SerialName("alt_titles") private val altTitles: String?,
    @SerialName("release_year") private val releaseYear: Int?,
    val chapters: List<ChapterDto>,
) {
    fun toSManga(baseUrl: String) = SManga.create().apply {
        url = slug
        title = this@MangaDetailsDto.title
        thumbnailUrl = cover?.toCoverUrl(baseUrl)
        author = this@MangaDetailsDto.author?.trim()?.takeIf { it.isNotEmpty() }
        artist = this@MangaDetailsDto.artist?.trim()?.takeIf { it.isNotEmpty() }
        genres = genreOf(type, this@MangaDetailsDto.genres)
        status = statusOf(this@MangaDetailsDto.status)
        description = MarkdownDescription.Builder()
            .description(this@MangaDetailsDto.description?.let { Jsoup.parseBodyFragment(it).body() })
            .build()
        altTitles = listOfNotNull(this@MangaDetailsDto.altTitles)
        extraInfo = listOf(SManga.ExtraInfo("Released", releaseYear?.toString()))
    }
}

@Serializable
class ChapterDto(
    private val id: Int,
    @SerialName("chapter_number") val chapterNumber: Double,
    @SerialName("is_locked") val isLocked: Boolean,
    @SerialName("released_at") private val releasedAt: String?,
    @SerialName("created_at") private val createdAt: String?,
) {
    fun toSChapter(mangaSlug: String) = SChapter.create().apply {
        val numberString = this@ChapterDto.chapterNumber.toString().removeSuffix(".0")
        url = "/manga/$mangaSlug/chapter-$numberString"
        name = "Chapter $numberString"
        number = this@ChapterDto.chapterNumber
        contentAccess = if (isLocked) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open
        dateUpload = Instant.tryParse(releasedAt?.takeIf { it.isNotEmpty() } ?: createdAt)
        memo = buildJsonObject { put(MEMO_CHAPTER_ID, id) }
    }
}

@Serializable
class PagesDto(
    val content: List<String> = emptyList(),
)

@Serializable
class GenreDto(
    val title: String,
)

private fun genreOf(type: String?, genres: List<String>) = listOfNotNull(type?.replaceFirstChar(Char::titlecase)) + genres

private fun statusOf(status: String?) = when (status?.lowercase()) {
    "ongoing" -> SManga.Status.ONGOING
    "completed" -> SManga.Status.COMPLETED
    "hiatus" -> SManga.Status.ON_HIATUS
    "cancelled" -> SManga.Status.CANCELLED
    "dropped" -> SManga.Status.DROPPED
    else -> SManga.Status.UNKNOWN
}

// Site paths are used as they are when absolute, otherwise under /uploads/
fun String.toUploadPath() = if (startsWith("http") || startsWith("/")) this else "/uploads/$this"

// Covers come as an images.weserv.nl proxy url around the site's storage host
private fun String.toCoverUrl(baseUrl: String): String? {
    val url = baseUrl.toHttpUrl().resolve(toUploadPath()) ?: return null
    if (url.host != "images.weserv.nl") return url.toString()
    val origin = url.queryParameter("url")?.removePrefix("ssl:") ?: return url.toString()
    return if (origin.startsWith("http")) origin else "https://$origin"
}

const val MEMO_CHAPTER_ID = "chapterId"
