package eu.kanade.tachiyomi.multisrc.hiper

import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Instant

@Serializable
class WrapperContent(
    val hits: List<MangaDto>,
)

@Serializable
class MangaDto(
    val id: Long,
    val slug: String,
    val title: String,
    val synopsis: String?,
    val coverUrl: String?,
    val status: String?,
    val genres: List<String>? = null,
    val authors: List<String>? = null,
    val artists: List<String>? = null,
    val type: String?,
    val contentRating: String?,
) {
    fun toSManga(mangaPath: String) = SManga.create().apply {
        title = this@MangaDto.title
        description = synopsis
        thumbnailUrl = coverUrl
        artist = artists?.joinToString()
        author = authors?.joinToString()
        genres = ((this@MangaDto.genres ?: emptyList()) + listOfNotNull(type, this@MangaDto.contentRating))
        originalLanguage = when (type?.lowercase()) {
            "manga" -> "ja"
            "manhwa" -> "ko"
            "manhua" -> "zh"
            else -> null
        }
        status = when (this@MangaDto.status?.lowercase()) {
            "ongoing" -> SManga.Status.ONGOING
            "hiatus" -> SManga.Status.ON_HIATUS
            "cancelled" -> SManga.Status.CANCELLED
            "completed" -> SManga.Status.COMPLETED
            else -> SManga.Status.UNKNOWN
        }
        url = "/$mangaPath/$slug"
        memo = buildJsonObject {
            put("mangaId", id)
        }
        initialized = true
    }
}

@Serializable
class ChapterDto(
    val id: Long,
    val number: Float,
    val title: String?,
    val createdAt: String,
) {
    fun toSChapter(mangaPath: String, isDuplicate: Boolean = false) = SChapter.create().apply {
        name = buildChapterName()
        chapterNumber = this@ChapterDto.number
        dateUpload = Instant.parseOrNull(createdAt)?.toEpochMilliseconds() ?: 0L
        url = "$mangaPath/" + (if (isDuplicate) "$id" else "${this@ChapterDto.number}")
        memo = buildJsonObject {
            put("chapterId", id)
        }
    }

    private fun buildChapterName(): String = title?.let {
        when {
            NUMBER_REGEX.findAll(it).any { match -> match.value.toFloat() == number } -> it
            else -> "$labelNumber $it"
        }
    } ?: labelNumber

    private val labelNumber: String get() = "Chapter ${number.toString().removeSuffix(".0")}"

    companion object {
        private val NUMBER_REGEX = """\d+(?:\.\d+)?""".toRegex()
    }
}

@Serializable
class GenreDto(
    val name: String,
)

@Serializable
class PageDto(
    val pageOrder: Int,
    val webpUrl: String,
    val avifUrl: String?,
) {
    fun toPage() = Page(pageOrder, imageUrl = avifUrl ?: webpUrl)
}
