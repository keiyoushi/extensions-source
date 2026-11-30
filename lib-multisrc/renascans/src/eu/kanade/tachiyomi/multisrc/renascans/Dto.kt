package eu.kanade.tachiyomi.multisrc.renascans

import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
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
        thumbnail_url = cover?.toCoverUrl(baseUrl)
        genre = genreOf(type, this@MangaDto.genres)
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
        thumbnail_url = cover?.toCoverUrl(baseUrl)
        author = this@MangaDetailsDto.author?.trim()?.takeIf { it.isNotEmpty() }
        artist = this@MangaDetailsDto.artist?.trim()?.takeIf { it.isNotEmpty() }
        genre = genreOf(type, this@MangaDetailsDto.genres)
        status = statusOf(this@MangaDetailsDto.status)
        description = MarkdownDescription.Builder()
            .field("Released", releaseYear?.toString())
            .description(this@MangaDetailsDto.description?.let { Jsoup.parseBodyFragment(it).body() })
            .altTitles(listOfNotNull(this@MangaDetailsDto.altTitles))
            .build()
    }
}

@Serializable
class ChapterDto(
    private val id: Int,
    @SerialName("chapter_number") val chapterNumber: Float,
    @SerialName("is_locked") val isLocked: Boolean,
    @SerialName("released_at") private val releasedAt: String?,
    @SerialName("created_at") private val createdAt: String?,
) {
    fun toSChapter(mangaSlug: String) = SChapter.create().apply {
        val number = chapterNumber.toString().removeSuffix(".0")
        url = "/manga/$mangaSlug/chapter-$number"
        name = if (isLocked) "🔒 Chapter $number" else "Chapter $number"
        chapter_number = chapterNumber
        date_upload = Instant.tryParse(releasedAt?.takeIf { it.isNotEmpty() } ?: createdAt)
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

private fun genreOf(type: String?, genres: List<String>) = (listOfNotNull(type?.replaceFirstChar(Char::titlecase)) + genres).takeIf { it.isNotEmpty() }?.joinToString()

private fun statusOf(status: String?) = when (status?.lowercase()) {
    "ongoing" -> SManga.ONGOING
    "completed" -> SManga.COMPLETED
    "hiatus" -> SManga.ON_HIATUS
    "cancelled", "dropped" -> SManga.CANCELLED
    else -> SManga.UNKNOWN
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
