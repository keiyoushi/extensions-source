package eu.kanade.tachiyomi.extension.es.platinumlilyscan

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Instant

@Serializable
class SeriesDto(
    private val title: String,
    val slug: String,
    private val description: String? = null,
    private val coverUrl: String? = null,
    private val author: String? = null,
    private val artist: String? = null,
    private val genres: List<SeriesGenreDto>? = emptyList(),
    val chapters: List<ChapterDto>? = emptyList(),
    @SerialName("_count") private val count: CountDto? = null,
    private val updatedAt: String? = null,
    private val type: String? = null,
    private val status: String? = null,
    private val contentRating: String? = null,
    private val altTitles: String? = null,
) {
    val bookmarkCount: Int get() = count?.bookmarks ?: 0

    val updatedAtMillis: Long get() = Instant.tryParse(updatedAt)

    fun toSManga(baseUrl: String) = SManga.create().apply {
        this.title = this@SeriesDto.title.trim()
        this.url = slug // store only the slug
        this.thumbnailUrl = this@SeriesDto.coverUrl?.let { baseUrl + it }
        this.description = this@SeriesDto.description
        this.author = this@SeriesDto.author
        this.artist = this@SeriesDto.artist
        this.genres = this@SeriesDto.genres?.mapNotNull { it.genre?.name }.orEmpty()
        this.originalLanguage = when (type) {
            "MANGA" -> "ja"
            "MANHWA" -> "ko"
            "MANHUA" -> "zh"
            else -> null
        }
        this.status = when (this@SeriesDto.status) {
            "ONGOING" -> SManga.Status.ONGOING
            "COMPLETED" -> SManga.Status.COMPLETED
            "HIATUS" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        }
        this.initialized = true
    }

    fun hasGenre(genreName: String): Boolean = genres?.any { it.genre?.name.equals(genreName, ignoreCase = true) } == true

    fun matchQuery(query: String): Boolean {
        if (title.contains(query, ignoreCase = true)) return true
        if (altTitles?.contains(query, ignoreCase = true) == true) return true
        return false
    }

    fun matches(type: String?, status: String?, rating: String?, genre: String?): Boolean {
        val matchType = type == null || this.type == type
        val matchStatus = status == null || this.status == status
        val matchRating = rating == null || this.contentRating == rating
        val matchGenre = genre == null || hasGenre(genre)
        return matchType && matchStatus && matchRating && matchGenre
    }
}

@Serializable
class SeriesGenreDto(
    val genre: GenreDto? = null,
)

@Serializable
class GenreDto(
    val name: String,
)

@Serializable
class CountDto(
    val bookmarks: Int = 0,
)

@Serializable
class ChapterDto(
    val id: String = "",
    private val number: Float = -1f,
    private val title: String? = null,
    private val publishedAt: String? = null,
    val pages: List<PageDto>? = emptyList(),
) {
    fun toSChapter(seriesSlug: String) = SChapter.create().apply {
        this.url = "$seriesSlug#$id" // store only slug#chapterId
        this.chapterNumber = this@ChapterDto.number
        this.dateUpload = Instant.tryParse(this@ChapterDto.publishedAt)
        this.name = buildString {
            append("Capítulo ")
            append(this@ChapterDto.number.toString().removeSuffix(".0"))
            if (!this@ChapterDto.title.isNullOrBlank()) {
                append(" - ")
                append(this@ChapterDto.title)
            }
        }
    }
}

@Serializable
class PageDto(
    val imageUrl: String,
)
