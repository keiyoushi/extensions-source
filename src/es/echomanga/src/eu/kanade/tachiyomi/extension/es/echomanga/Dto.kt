package eu.kanade.tachiyomi.extension.es.echomanga

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.Serializable
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Serializable
class LibraryDto(
    val items: List<MangaDto>,
    val pagination: PaginationDto,
) {
    fun hasNextPage() = pagination.page < pagination.totalPages
}

@Serializable
class PaginationDto(
    val page: Int,
    val totalPages: Int,
)

@Serializable
class MangaDto(
    val slug: String,
    val title: String,
    val alternativeTitle: String? = null,
    val coverThumbnail: String? = null,
    val description: String? = null,
    val genres: List<GenreDto>,
    val rating: Float? = null,
    val scanGroup: ScanDto? = null,
    val author: String? = null,
    val artist: String? = null,
    val status: String? = null,
    val chapters: List<ChapterDto> = emptyList(),
) {
    fun toSManga(baseUrl: String) = SManga(
        url = slug,
        title = this@MangaDto.title,
        thumbnailUrl = baseUrl + coverThumbnail,
        genres = this@MangaDto.genres.map { it.name },
        author = author,
        artist = artist,
        description = MarkdownDescription.Builder().apply {
            description(this@MangaDto.description)
            rating(this@MangaDto.rating, 10)
            alternativeTitle?.let { altTitles(listOf(it)) }
            scanGroup?.let { field("Scan", it.name) }
        }.build(),
        status = parseStatus(this@MangaDto.status),
    )

    private fun parseStatus(status: String?) = when (status) {
        "on_going" -> SManga.Status.ONGOING
        "completed" -> SManga.Status.COMPLETED
        "canceled" -> SManga.Status.CANCELLED
        else -> SManga.Status.UNKNOWN
    }
}

@Serializable
class GenreDto(
    val name: String,
)

@Serializable
class ScanDto(
    val name: String,
)

val dateFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'")

@Serializable
class ChapterDto(
    val slug: String,
    val name: String,
    val date: String,
    val vipUntil: String? = null,
    val chapterNumber: Float,
) {
    fun toSChapter(mangaSlug: String): SChapter {
        val vipDate = dateFormat.tryParseDate(this@ChapterDto.vipUntil, ZoneId.of("UTC"))
        val currentDate = System.currentTimeMillis()
        val lock = if (vipDate > currentDate) "🔒 " else ""
        return SChapter(
            url = "$mangaSlug/$slug",
            name = lock + this@ChapterDto.name,
            dateUpload = dateFormat.tryParseDate(this@ChapterDto.date, ZoneId.of("UTC")),
            chapterNumber = this@ChapterDto.chapterNumber,
        )
    }
}
