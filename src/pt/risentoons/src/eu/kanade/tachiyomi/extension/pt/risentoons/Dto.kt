package eu.kanade.tachiyomi.extension.pt.risentoons

import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

@Serializable
class MangaListDto(
    private val data: List<MangaDto>,
    private val page: Int,
    private val limit: Int,
    private val total: Int,
) {
    fun toMangasPage(baseUrl: String) = MangasPage(
        data.map { it.toSManga(baseUrl) },
        page * limit < total,
    )
}

@Serializable
class DataDto<T>(val data: T)

@Serializable
class MangaDto(
    private val slug: String,
    private val title: String,
    @SerialName("cover_image") private val coverImage: String? = null,
    private val synopsis: String? = null,
    private val author: String? = null,
    private val artist: String? = null,
    private val genres: List<String> = emptyList(),
    private val status: String? = null,
    @SerialName("alternative_names") private val alternativeNames: List<AlternativeNameDto> = emptyList(),
) {
    fun toSManga(baseUrl: String) = SManga.create().apply {
        url = slug
        title = this@MangaDto.title
        thumbnailUrl = coverImage?.let { baseUrl + it }
        author = this@MangaDto.author?.takeIf { it.isNotBlank() }
        artist = this@MangaDto.artist?.takeIf { it.isNotBlank() }
        genre = this@MangaDto.genres.joinToString()
        description = buildString {
            synopsis?.let { append(it) }
            if (alternativeNames.isNotEmpty()) {
                if (isNotEmpty()) append("\n\n")
                append("Nomes alternativos:\n")
                alternativeNames.joinTo(this, "\n") { "• ${it.name}" }
            }
        }.ifEmpty { null }
        status = when (this@MangaDto.status) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            "dropped" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        }
    }
}

@Serializable
class AlternativeNameDto(val name: String)

@Serializable
class ChapterListDto(val chapters: List<ChapterDto>)

@Serializable
class ChapterDto(
    private val id: String,
    private val number: Double,
    private val title: String? = null,
    @SerialName("created_at") private val createdAt: String? = null,
) {
    fun toSChapter(mangaSlug: String) = SChapter.create().apply {
        val numberText = this@ChapterDto.number.toString().removeSuffix(".0")
        url = "/biblioteca/$mangaSlug/$numberText/read?chapter=$id"
        name = title?.takeIf { it.isNotBlank() } ?: "Capítulo $numberText"
        chapterNumber = this@ChapterDto.number.toFloat()
        dateUpload = dateFormat.tryParseDateTime(createdAt, ZoneOffset.UTC)
    }
}

@Serializable
class PageListDto(private val pages: List<PageDto>) {
    fun toPageList(baseUrl: String) = pages.sortedBy { it.pageNumber }
        .mapIndexed { i, page -> Page(i, imageUrl = baseUrl + page.imageUrl) }
}

@Serializable
class PageDto(
    @SerialName("page_number") val pageNumber: Int,
    @SerialName("image_url") val imageUrl: String,
)

@Serializable
class GenreDto(val name: String)

private val dateFormat = DateTimeFormatter.ISO_LOCAL_DATE_TIME
