package eu.kanade.tachiyomi.extension.es.colorcitoscan

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.Locale
import kotlin.time.Instant

@Serializable
class ComicsResponseDto(
    val response: List<ComicDataDto> = emptyList(),
)

@Serializable
class ComicDataDto(
    val name: String,
    private val slug: String,
    private val urlImg: String?,
    private val alternativeName: String?,
    @SerialName("state_id") val stateId: Int?,
    val origins: List<OriginItemDto> = emptyList(),
    val genders: List<GenderItemDto> = emptyList(),
    val trending: TrendingDto?,
    val actualizacionCap: String?,
    val averageRating: Double?,
) {
    fun toSManga() = SManga(url = "/ver/$slug", title = name, thumbnailUrl = urlImg)

    fun containsQuery(query: String): Boolean = name.contains(query, ignoreCase = true) ||
        alternativeName?.contains(query, ignoreCase = true) == true
}

@Serializable
class OriginItemDto(
    val origin: NamedDto?,
)

@Serializable
class GenderItemDto(
    val gender: NamedDto?,
)

@Serializable
class NamedDto(
    val name: String?,
)

@Serializable
class TrendingDto(
    val visitas: Long?,
)

@Serializable
class ProjectDetailsResponseDto(
    val response: ProjectDetailsDto,
)

@Serializable
class ProjectDetailsDto(
    private val name: String,
    private val sinopsis: String?,
    private val slug: String,
    private val urlImg: String?,
    private val banner: String?,
    private val alternativeName: String?,
    private val averageRating: Double?,
    private val ratingCount: Int?,
    private val trending: TrendingDto?,
    private val state: ProjectStateDto?,
    private val genders: List<GenderItemDto> = emptyList(),
    private val origins: List<OriginItemDto> = emptyList(),
    private val autors: List<NamedDto> = emptyList(),
    private val artists: List<NamedDto> = emptyList(),
    private val lastChapters: List<ChapterDto> = emptyList(),
) {
    fun toSManga() = SManga(url = "/ver/$slug", title = name).apply {
        altTitles = listOfNotNull(alternativeName?.takeIf { name -> name.any { it.isLetterOrDigit() } })
        thumbnailUrl = urlImg
        banner = this@ProjectDetailsDto.banner?.ifBlank { null }
        description = MarkdownDescription.Builder().description(sinopsis).build()
        rating = SManga.Rating.of(averageRating, max = 5, votes = ratingCount)
        stats = SManga.Stats(views = trending?.visitas)
        status = when (state?.estado?.lowercase(Locale.ROOT)) {
            "en emision", "en emisión" -> SManga.Status.ONGOING
            "finalizado" -> SManga.Status.COMPLETED
            "en pausa" -> SManga.Status.ON_HIATUS
            "cancelado" -> SManga.Status.CANCELLED
            "abandonado" -> SManga.Status.DROPPED
            else -> SManga.Status.UNKNOWN
        }
        genres = (
            origins.mapNotNull { it.origin?.name } +
                genders.mapNotNull { it.gender?.name }
            )
            .distinct()
        originalLanguage = comicTypeLanguage(origins.firstNotNullOfOrNull { it.origin?.name }?.substringBefore(" "))
        contentRating = if (origins.any { "+19" in it.origin?.name.orEmpty() }) SManga.ContentRating.Adults else null
        author = autors.mapNotNull { it.name }.joinToString().takeIf { it.isNotBlank() }
        artist = artists.mapNotNull { it.name }.joinToString().takeIf { it.isNotBlank() }
    }

    fun toChapterList(): List<SChapter> = lastChapters.map { chapter ->
        chapter.toSChapter(slug)
    }
}

@Serializable
class ProjectStateDto(
    val estado: String?,
)

@Serializable
class ChapterDto(
    private val num: String?,
    private val name: String?,
    private val slug: String,
    private val portada: String?,
    @SerialName("created_at") private val createdAt: String?,
) {
    fun toSChapter(projectSlug: String) = SChapter(
        url = "/ver/$projectSlug/$slug",
        name = if (!num.isNullOrBlank()) "Capítulo $num" else slug,
        number = num?.toDoubleOrNull() ?: Double.NaN,
        scanlators = listOfNotNull(name?.takeIf { it.isNotBlank() }),
        dateUpload = Instant.tryParse(createdAt),
        thumbnail = portada?.ifBlank { null }?.let { SChapter.Thumbnail(it, THUMBNAIL_RATIO) },
    )

    companion object {
        private const val THUMBNAIL_RATIO = 670.0 / 364.0
    }
}

@Serializable
class ReaderDto(private val pages: PagesDto?) {
    val images get() = pages?.urlImg?.parseAs<List<String>>().orEmpty()
}

// A list of addresses, written as JSON in a string
@Serializable
class PagesDto(val urlImg: String)
