package eu.kanade.tachiyomi.extension.en.topmanga

import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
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
        thumbnail_url = cover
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
    private val isNew: Boolean,
) {
    fun toSChapter(slug: String) = SChapter.create().apply {
        url = "$slug/$number"
        name = this@ChapterDto.name
        chapter_number = number.toFloatOrNull() ?: -1f
        date_upload = publishedAt
        // Mirrors the site's NEW badge; the scanlator field is the only text shown next to the date.
        scanlator = if (isNew) "NEW" else null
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
        thumbnail_url = cover
        author = authors.joinToString().ifEmpty { null }
        genre = (listOfNotNull(type?.replaceFirstChar { it.uppercase() }) + genres.map { it.toGenreName() }).joinToString()
        status = when (this@SeriesDto.status.lowercase()) {
            "ongoing" -> SManga.ONGOING
            "completed" -> SManga.COMPLETED
            "hiatus" -> SManga.ON_HIATUS
            "cancelled", "canceled" -> SManga.CANCELLED
            else -> SManga.UNKNOWN
        }
        description = buildString {
            val stats = listOfNotNull(
                rating.takeIf { it.avg > 0 }?.let { "★ ${it.avg}" + if (it.count > 0) " (${it.count} votes)" else "" },
                chapterCount.takeIf { it > 0 }?.let { "$it chapters" },
                years(),
            )
            if (stats.isNotEmpty()) appendLine(stats.joinToString(" · "))
            if (lastChapter != null) {
                append("Latest: Chapter $lastChapter")
                if (lastAt > 0) append(" · ${DATE_FORMAT.format(Instant.ofEpochMilli(lastAt))}")
                appendLine()
            }
            if (isNotEmpty()) appendLine()
            append(this@SeriesDto.description.trim())
            if (altTitles.isNotEmpty()) {
                append("\n\nAlternative titles: ")
                append(altTitles.joinToString())
            }
        }.trim()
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
