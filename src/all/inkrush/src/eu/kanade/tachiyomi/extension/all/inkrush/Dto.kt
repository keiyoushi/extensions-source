package eu.kanade.tachiyomi.extension.all.inkrush

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
class CatalogDto(
    val comics: List<ComicDto>,
    val hasNextPage: Boolean = false,
)

@Serializable
class ComicDto(
    private val id: String,
    private val title: String,
    private val cover: String? = null,
) {
    fun toSManga(baseUrl: String) = SManga.create().apply {
        url = id
        title = this@ComicDto.title
        thumbnailUrl = cover?.let { baseUrl + it }
    }
}

@Serializable
class DetailDto(
    private val id: String,
    private val title: String,
    private val altTitles: List<String>? = null,
    private val author: String? = null,
    private val description: String? = null,
    private val cover: String? = null,
    private val format: String? = null,
    private val status: String? = null,
    private val genre: List<String> = emptyList(),
    private val themes: List<String> = emptyList(),
    val chapters: List<ChapterDto> = emptyList(),
) {
    fun toSManga(baseUrl: String) = SManga.create().apply {
        url = id
        title = this@DetailDto.title
        thumbnailUrl = cover?.let { baseUrl + it }
        author = this@DetailDto.author?.takeIf { it.isNotBlank() }
        description = buildString {
            this@DetailDto.description?.takeIf { it.isNotBlank() }?.let(::append)
            if (!this@DetailDto.altTitles.isNullOrEmpty()) {
                if (isNotEmpty()) append("\n\n")
                append("Alternative titles:\n")
                this@DetailDto.altTitles.joinTo(this, "\n") { "- $it" }
            }
        }
        genre = (listOfNotNull(format) + this@DetailDto.genre + themes).distinct().joinToString()
        status = when (this@DetailDto.status?.lowercase()) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            "cancelled" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        }
    }
}

@Serializable
class ChapterDto(
    private val id: String,
    private val chapterNumber: Float,
    private val name: String,
    private val releaseDate: String? = null,
) {
    fun toSChapter(mangaId: String) = SChapter.create().apply {
        url = "$mangaId/$id"
        name = this@ChapterDto.name
        chapterNumber = this@ChapterDto.chapterNumber
        dateUpload = Instant.tryParse(releaseDate)
    }
}

@Serializable
class PagesDto(
    val pages: List<PageDto>,
)

@Serializable
class PageDto(
    val src: String,
)
