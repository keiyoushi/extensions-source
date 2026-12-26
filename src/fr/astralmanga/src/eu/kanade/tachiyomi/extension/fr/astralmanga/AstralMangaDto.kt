package eu.kanade.tachiyomi.extension.fr.astralmanga

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.comicTypeLanguage
import kotlinx.serialization.Serializable
import okhttp3.HttpUrl
import kotlin.time.Instant

const val CDN_HOST = "cdn.astral-manga.fr"

private fun String.toCdnUrl() = HttpUrl.Builder()
    .scheme("https")
    .host(CDN_HOST)
    .addPathSegments(removePrefix("s3:"))
    .build()
    .toString()

@Serializable
class CatalogDto(
    val mangas: List<MangaDto>,
    val total: Int,
)

@Serializable
class MangaDto(
    private val urlId: String,
    private val title: String,
    private val cover: CoverDto,
) {
    fun toSManga() = SManga(
        url = "/manga/$urlId",
        title = title,
        thumbnailUrl = cover.image.link.toCdnUrl(),
    )
}

@Serializable
class CoverDto(val image: ImageDto)

@Serializable
class ImageDto(val link: String)

@Serializable
class DetailsDto(
    private val urlId: String,
    private val title: String,
    private val cover: CoverDto,
    private val artists: List<NameDto>,
    private val authors: List<NameDto>,
    private val status: String,
    private val type: String,
    private val isAdult: Boolean,
    private val notes: List<NoteDto>,
    private val description: String,
    private val genres: List<NameDto>,
    private val publishDate: String,
    private val studios: List<NameDto>,
    private val teams: List<NameDto>,
    private val chapters: List<ChapterDto>,
) {
    fun toSManga() = SManga(
        url = "/manga/$urlId",
        title = title,
        thumbnailUrl = cover.image.link.toCdnUrl(),
        artist = artists.joinToString { it.name }.ifEmpty { null },
        author = authors.joinToString { it.name }.ifEmpty { null },
        status = when (status) {
            "ON_GOING" -> SManga.Status.ONGOING
            "COMPLETED" -> SManga.Status.COMPLETED
            "PAUSED" -> SManga.Status.ON_HIATUS
            "ABORTED" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        },
        originalLanguage = comicTypeLanguage(type),
        contentRating = if (isAdult) SManga.ContentRating.Adults else null,
        rating = SManga.Rating.of(notes.map { it.note }.average(), max = 5, votes = notes.size),
        description = MarkdownDescription.Builder().description(description).build(),
        genres = listOf(type.lowercase().replaceFirstChar(Char::uppercase)) + genres.map { it.name },
        extraInfo = listOf(
            SManga.ExtraInfo("Année de publication", publishDate.substringBefore('-')),
            SManga.ExtraInfo("Studio", studios.map { it.name }),
            SManga.ExtraInfo("Teams", teams.map { it.name }),
        ),
    )

    fun toSChapters() = chapters.map { it.toSChapter("/manga/$urlId", teams.map { team -> team.name }) }
}

@Serializable
class NameDto(val name: String)

@Serializable
class NoteDto(val note: Double)

@Serializable
class ChapterDto(
    private val id: String,
    private val name: String?,
    private val cover: String?,
    private val croppedCover: String?,
    private val orderId: Double,
    private val publishDate: Instant,
    private val views: Long,
) {
    fun toSChapter(mangaUrl: String, teams: List<String>) = SChapter(
        url = "$mangaUrl/chapter/$id",
        name = "Chapitre ${orderId.toString().removeSuffix(".0")}" + if (name.isNullOrBlank()) "" else " - $name",
        number = orderId,
        scanlators = teams,
        dateUpload = publishDate.toEpochMilliseconds(),
        thumbnail = (croppedCover ?: cover)?.let { SChapter.Thumbnail(it.toCdnUrl(), aspectRatio = 100.0 / 68) },
        stats = SChapter.Stats(views = views),
    )
}

@Serializable
class PageDto(
    val link: String,
    val orderId: Int,
)

@Serializable
class GenreDto(
    val name: String,
    val enabled: Boolean,
)
