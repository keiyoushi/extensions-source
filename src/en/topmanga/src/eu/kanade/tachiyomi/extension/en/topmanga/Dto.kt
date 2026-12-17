package eu.kanade.tachiyomi.extension.en.topmanga

import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable
class CardDto(
    private val slug: String,
    private val title: String,
    private val cover: String?,
) {
    fun toSManga() = SManga.create().apply {
        url = slug
        title = this@CardDto.title
        thumbnailUrl = cover
    }
}

@Serializable
class ListDto(
    private val items: List<CardDto>,
    private val hasNext: Boolean,
) {
    fun toMangasPage() = MangasPage(items.map { it.toSManga() }, hasNext)
}

@Serializable
class GenreDto(val slug: String)

@Serializable
class MirrorsDto(val urls: List<String>)

@Serializable
class ChapterDto(
    private val number: String,
    private val name: String,
    private val publishedAt: Long,
) {
    fun toSChapter(slug: String) = SChapter.create().apply {
        url = "$slug/${this@ChapterDto.number}"
        name = this@ChapterDto.name
        chapterNumber = this@ChapterDto.number.toFloatOrNull() ?: -1f
        dateUpload = publishedAt
    }
}

@Serializable
class RatingDto(
    val avg: Double,
    val count: Int,
)

@Serializable
class SeriesDto(
    private val slug: String,
    private val title: String,
    private val cover: String?,
    private val status: String,
    private val lastChapter: String?,
    private val altTitles: List<String>,
    private val description: String,
    private val type: String?,
    private val genres: List<String>,
    private val authors: List<String>,
    private val releaseYear: Int?,
    private val completedYear: Int?,
    private val rating: RatingDto,
    private val chapterCount: Int,
    private val lastAt: Long,
    val chapters: List<ChapterDto>,
    val similar: List<CardDto>,
) {
    fun toSManga() = SManga.create().apply {
        url = slug
        title = this@SeriesDto.title
        thumbnailUrl = cover
        author = authors.joinToString().ifEmpty { null }
        genres = (listOfNotNull(type?.replaceFirstChar { it.uppercase() }) + this@SeriesDto.genres.map { it.toGenreName() })
        originalLanguage = when (type?.lowercase()) {
            "manga" -> "ja"
            "manhwa" -> "ko"
            "manhua" -> "zh"
            else -> null
        }
        status = when (this@SeriesDto.status.lowercase()) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            "cancelled", "canceled" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        }
        description = MarkdownDescription.Builder()
            .info(
                chapterCount.takeIf { it > 0 }?.let { "$it chapters" },
                years(),
                lastChapter?.let { "Latest: Chapter $it" },
                lastAt.takeIf { it > 0 }?.let { DATE_FORMAT.format(Instant.ofEpochMilli(it)) },
            )
            .separator()
            .description(this@SeriesDto.description)
            .build()
        rating = SManga.Rating.of(this@SeriesDto.rating.avg.takeIf { it > 0 }, max = 5, votes = this@SeriesDto.rating.count.takeIf { it > 0 })
        altTitles = this@SeriesDto.altTitles
    }

    private fun years() = when {
        releaseYear != null && completedYear != null && completedYear != releaseYear -> "$releaseYear–$completedYear"
        releaseYear != null -> "$releaseYear"
        else -> null
    }
}

private val DATE_FORMAT = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH).withZone(ZoneOffset.UTC)

@Serializable
class PagesDto(private val pages: List<String>) {
    fun toPages() = pages.mapIndexed { i, url -> Page(i, imageUrl = url) }
}

fun String.toGenreName() = split('-').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
