package eu.kanade.tachiyomi.extension.es.echomanga

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.escapeMarkdown
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import kotlin.time.Clock
import kotlin.time.Instant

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
        description = this@MangaDto.description?.trim()?.escapeMarkdown(),
        rating = SManga.Rating.of(this@MangaDto.rating?.takeIf { it > 0 }, 10),
        altTitles = listOfNotNull(alternativeTitle),
        extraInfo = listOf(SManga.ExtraInfo("Scan", scanGroup?.name)),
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

@Serializable
class ChapterDto(
    val slug: String,
    val name: String,
    val date: String,
    val vipUntil: String? = null,
    val chapterNumber: Double,
) {
    fun toSChapter(mangaSlug: String): SChapter {
        val vipDate = Instant.tryParse(this@ChapterDto.vipUntil)
        val currentDate = Clock.System.now().toEpochMilliseconds()
        return SChapter(
            url = "$mangaSlug/$slug",
            name = this@ChapterDto.name,
            dateUpload = Instant.tryParse(this@ChapterDto.date),
            number = this@ChapterDto.chapterNumber,
            contentAccess = if (vipDate > currentDate) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open,
        )
    }
}
