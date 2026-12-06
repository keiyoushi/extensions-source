package eu.kanade.tachiyomi.extension.pt.roxinha

import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
class LoginRequestDto(
    private val email: String,
    private val password: String,
    private val rememberMe: Boolean = true,
)

@Serializable
class LoginResponseDto(
    val token: String,
)

@Serializable
class ErrorDto(
    val error: String,
)

@Serializable
class SearchResponseDto(
    private val mangas: List<MangaDto> = emptyList(),
    val hasMore: Boolean = false,
) {
    fun toMangasPage(baseUrl: String): Pair<List<SManga>, Boolean> = mangas.map { it.toSManga(baseUrl) } to hasMore
}

@Serializable
class MangaDto(
    private val id: Int,
    private val title: String,
    private val cover: String? = null,
    private val author: String? = null,
    private val description: String? = null,
    private val status: String? = null,
    private val genres: String? = null,
    private val chapters: List<ChapterDto>? = null,
) {
    fun toSManga(baseUrl: String) = SManga.create().apply {
        url = "$id"
        this.title = this@MangaDto.title
        thumbnailUrl = cover?.let { baseUrl + it }
        this.author = this@MangaDto.author
        this.description = this@MangaDto.description
        genre = this@MangaDto.genres
        this.status = when (this@MangaDto.status) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            else -> SManga.Status.UNKNOWN
        }
    }

    fun toSChapters(): List<SChapter> = chapters?.map {
        SChapter.create().apply {
            url = "${it.id}"
            name = it.title?.takeIf { t -> t.isNotBlank() && t.toDoubleOrNull() == null }
                ?: "Capítulo ${it.chapterNumber?.toString()?.removeSuffix(".0") ?: ""}".trim()
            chapterNumber = it.chapterNumber ?: -1f
            dateUpload = Instant.tryParse(it.createdAt)
        }
    }?.sortedByDescending { it.chapterNumber } ?: emptyList()
}

@Serializable
class TicketDto(
    val ticket: String,
)

@Serializable
class ChapterDto(
    val id: Int,
    val chapterNumber: Float? = null,
    val title: String? = null,
    val createdAt: String? = null,
)

@Serializable
class ChapterDetailsDto(
    private val pages: List<String> = emptyList(),
) {
    fun toPages(baseUrl: String): List<Page> = pages.mapIndexed { index, url ->
        Page(index, imageUrl = baseUrl + url)
    }
}
