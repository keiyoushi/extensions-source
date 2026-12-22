package eu.kanade.tachiyomi.extension.es.komiwa

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Instant

@Serializable
class ResponseDto<T>(val data: T)

@Serializable
class CatalogBodyDto(
    private val page: Int,
    private val limit: Int,
    private val sortBy: String,
    private val sortOrder: String,
    private val q: String? = null,
    private val genres: List<String>? = null,
    private val types: List<String>? = null,
    private val demographics: List<String>? = null,
    private val status: String? = null,
    private val ageRating: String? = null,
)

@Serializable
class CatalogDto(
    val items: List<MangaDto>,
    val hasMore: Boolean,
)

@Serializable
class MangaDto(
    val id: String,
    private val slug: String,
    private val title: String,
    private val cover: String? = null,
    private val synopsis: String? = null,
    private val ratingAvg: Double? = null,
    private val year: Int? = null,
    private val type: TaxonomyDto? = null,
    private val demography: TaxonomyDto? = null,
    private val status: TaxonomyDto? = null,
    private val altTitles: List<String>? = null,
    private val genres: List<TaxonomyDto>? = null,
    private val authors: List<TaxonomyDto>? = null,
) {
    fun toSManga() = SManga.create().apply {
        url = slug
        title = this@MangaDto.title
        thumbnailUrl = cover
        memo = buildJsonObject {
            put("id", id)
        }
    }

    fun toSMangaDetails() = toSManga().apply {
        author = authors?.joinToString { it.name }?.ifEmpty { null }
        genres = listOfNotNull(type?.name, demography?.name).plus(this@MangaDto.genres.orEmpty().map { it.name })
        originalLanguage = when (type?.name?.lowercase()) {
            "manga" -> "ja"
            "manhwa" -> "ko"
            "manhua" -> "zh"
            else -> null
        }
        status = when (this@MangaDto.status?.slug) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            "cancelled" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        }
        description = MarkdownDescription.Builder()
            .description(synopsis)
            .build()
        extraInfo = listOf(SManga.ExtraInfo("Año", year?.toString()))
        rating = SManga.Rating.of(ratingAvg, max = 10)
        altTitles = this@MangaDto.altTitles.orEmpty()
    }
}

@Serializable
class TaxonomyDto(
    val id: String? = null,
    val name: String,
    val slug: String? = null,
)

@Serializable
class FiltersDto(
    val genres: List<TaxonomyDto>,
    val types: List<TaxonomyDto>,
    val demographics: List<TaxonomyDto>,
    val statuses: List<TaxonomyDto>,
)

@Serializable
class ChapterListDto(val chapters: List<ChapterDto>)

@Serializable
class ChapterDto(
    val id: String,
    private val number: String,
    private val publishedAt: String? = null,
    private val createdAt: String? = null,
    private val group: TaxonomyDto? = null,
) {
    fun toSChapter() = SChapter.create().apply {
        url = id
        // The site lists chapters by number; their titles mostly repeat the series title
        name = "Capítulo ${this@ChapterDto.number}"
        chapterNumber = this@ChapterDto.number.toFloatOrNull() ?: -1f
        scanlators = listOfNotNull(group?.name)
        // The newest chapters can have no publication date yet
        dateUpload = Instant.tryParse(publishedAt ?: createdAt)
    }
}

@Serializable
class LinkedDataDto(val isPartOf: LinkedDataSeriesDto? = null)

@Serializable
class LinkedDataSeriesDto(val url: String)
