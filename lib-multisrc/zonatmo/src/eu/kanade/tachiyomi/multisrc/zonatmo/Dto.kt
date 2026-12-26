package eu.kanade.tachiyomi.multisrc.zonatmo

import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import org.jsoup.parser.Parser
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable
class DataDto<T>(val data: T)

@Serializable
class ListDto<T>(
    val items: List<T>,
    val pagination: PaginationDto,
)

@Serializable
class PaginationDto(
    @SerialName("has_next") val hasNext: Boolean,
    @SerialName("total_pages") val totalPages: Int,
)

@Serializable
class MangaDto(
    private val slug: String,
    private val title: String,
    private val subtitle: String,
    @SerialName("alt_titles") private val altTitles: List<String>,
    private val synonyms: List<SynonymDto>,
    private val overview: String,
    private val cover: String?,
    private val author: List<NameDto>,
    private val score: Double,
    // Only ZonaTMO.net sends it
    @SerialName("is_erotic") private val isErotic: Int?,
    private val types: List<Int>,
    private val demography: List<Int>,
    private val genres: List<Int>,
    private val status: List<Int>,
) {
    fun toSManga(baseUrl: String) = SManga(
        url = slug,
        title = title.unescape(),
        altTitles = altTitles + synonyms.map { it.text } + subtitle,
        thumbnailUrl = cover?.let { "$baseUrl/wp-content/uploads$it" },
        author = author.joinToString { it.name.unescape() }.ifEmpty { null },
        status = when (status.firstNotNullOfOrNull(STATUSES::get)) {
            "Publicándose" -> SManga.Status.ONGOING
            "Finalizado" -> SManga.Status.COMPLETED
            "Pausado" -> SManga.Status.ON_HIATUS
            "Cancelado" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        },
        originalLanguage = types.firstNotNullOfOrNull { comicTypeLanguage(TYPES[it]) },
        contentRating = if (isErotic == 1) SManga.ContentRating.Adults else null,
        // 0.0 means no rating
        rating = SManga.Rating.of(score.takeIf { it > 0 }, max = 10),
        description = MarkdownDescription.Builder()
            .description(overview.unescape().takeIf { it != NO_OVERVIEW })
            .build(),
        genres = (types.mapNotNull(TYPES::get) + demography.mapNotNull(DEMOGRAPHIES::get) + genres.mapNotNull(GENRES::get)).distinct(),
    )

    private fun String.unescape() = Parser.unescapeEntities(this, false)

    companion object {
        private const val NO_OVERVIEW = "Información no completada"
    }
}

@Serializable
class SynonymDto(val text: String)

@Serializable
class NameDto(val name: String)

@Serializable
class ChapterDto(
    private val id: Int,
    private val slug: String,
    @SerialName("chapter_number") private val number: Double,
    private val title: String,
    @SerialName("release_date") private val releaseDate: String?,
    private val group: NameDto?,
) {
    fun toSChapter(mangaSlug: String): SChapter {
        // Many titles only repeat the number: "Capítulo 60.00", "<series> Capítulo 60"
        val ownTitle = title.takeIf { it.substringAfterLast("Capítulo ").toDoubleOrNull() != number }
        // Chapters saved from Zonatmo.to have the id in their address
        val storedUrl = "$mangaSlug/$slug#$id"
        return SChapter(
            url = storedUrl,
            name = listOfNotNull("Capítulo ${number.toString().removeSuffix(".0")}", ownTitle).joinToString(" - "),
            number = number,
            scanlators = listOfNotNull(group?.name),
            dateUpload = DATE_FORMAT.tryParseDateTime(releaseDate, ZoneOffset.UTC),
        )
    }

    companion object {
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
    }
}

@Serializable
class ReaderDto(val chapter: PagesDto)

@Serializable
class PagesDto(
    private val jit: String,
    private val images: List<ImageDto>,
) {
    fun toPages() = images.sortedBy { it.number }.mapIndexed { i, image -> Page(i, imageUrl = "$CDN_URL/$jit/${image.fileName}") }

    companion object {
        // Every site of the theme loads its pages from there
        private const val CDN_URL = "https://cdn.zonatmo.to/manga"
    }
}

@Serializable
class ImageDto(
    @SerialName("image_url") val fileName: String,
    @SerialName("page_number") val number: Int,
)
