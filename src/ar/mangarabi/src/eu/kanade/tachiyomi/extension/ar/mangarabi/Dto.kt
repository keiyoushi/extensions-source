package eu.kanade.tachiyomi.extension.ar.mangarabi

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Instant

@Serializable
class DataDto<T>(val data: T)

@Serializable
class ListDto<T>(val data: List<T>, private val meta: MetaDto) {
    val lastPage get() = meta.pagination.lastPage
    val hasNextPage get() = meta.pagination.currentPage < lastPage
}

@Serializable
class MetaDto(val pagination: PaginationDto)

@Serializable
class PaginationDto(
    @SerialName("current_page") val currentPage: Int,
    @SerialName("last_page") val lastPage: Int,
)

@Serializable
class SeriesDto(
    private val slug: String,
    private val title: String,
    @SerialName("cover_url") private val coverUrl: String?,
) {
    fun toSManga() = SManga(
        url = slug,
        title = title,
        thumbnailUrl = coverUrl,
    )
}

@Serializable
class DetailsDto(
    private val slug: String,
    private val title: String,
    @SerialName("arabic_name") private val arabicName: String?,
    @SerialName("alternative_titles") private val alternativeTitles: List<String>,
    @SerialName("cover_url") private val coverUrl: String?,
    @SerialName("banner_url") private val bannerUrl: String?,
    private val author: String?,
    private val artist: String?,
    private val description: String?,
    private val type: String,
    private val status: String,
    private val genres: List<GenreDto>,
    @SerialName("age_rating") private val ageRating: Int?,
    private val rating: RatingDto,
    @SerialName("views_count") private val views: Long,
    @SerialName("followers_count") private val followers: Long,
    @SerialName("publication_year") private val year: Int?,
    private val anilist: AniListDto?,
) {
    fun toSManga() = SManga(
        url = slug,
        title = title,
        altTitles = listOfNotNull(arabicName) + alternativeTitles,
        thumbnailUrl = coverUrl,
        banner = bannerUrl,
        author = author,
        artist = artist,
        description = MarkdownDescription.Builder().description(description).build(),
        genres = listOfNotNull(TYPES[type]) + genres.map { it.name },
        status = when (status) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            "cancelled" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        },
        originalLanguage = comicTypeLanguage(type),
        contentRating = when (ageRating) {
            12 -> SManga.ContentRating.Teen
            15 -> SManga.ContentRating.Mature
            18 -> SManga.ContentRating.Adults
            else -> null
        },
        rating = SManga.Rating.of(rating.average, max = 10, votes = rating.count),
        stats = SManga.Stats(views = views, followers = followers),
        extraInfo = listOf(
            SManga.ExtraInfo("بدأ في", year?.toString()),
            SManga.ExtraInfo("الشخصيات", anilist?.characters.orEmpty().map { it.name }),
        ),
    )
}

@Serializable
class GenreDto(val slug: String, val name: String)

@Serializable
class RatingDto(val average: Double?, val count: Int)

@Serializable
class AniListDto(val characters: List<CharacterDto> = emptyList())

@Serializable
class CharacterDto(val name: String)

@Serializable
class ChapterDto(
    private val slug: String,
    private val number: String,
    private val title: String?,
    @SerialName("published_at") private val publishedAt: String?,
    @SerialName("views_count") private val views: Long,
) {
    fun toSChapter(mangaSlug: String) = SChapter(
        url = slug,
        name = listOfNotNull("الفصل $number", title).distinct().joinToString(" - "),
        number = number.toDouble(),
        dateUpload = Instant.tryParse(publishedAt),
        stats = SChapter.Stats(views = views),
        memo = buildJsonObject { put(MANGA_SLUG, mangaSlug) },
    )
}

@Serializable
class ReaderDto(
    val chapterId: String,
    @SerialName("initialState") val state: StateDto,
    @SerialName("initialAccess") private val access: AccessDto?,
) {
    val images get() = access?.pages.orEmpty().map { it.url }
}

@Serializable
class StateDto(private val status: String) {
    val isIdle get() = status == "cold" || status == "failed"
    val isWorking get() = status == "processing" || status == "partial_ready"
}

@Serializable
class AccessDto(val pages: List<PageDto>)

@Serializable
class PageDto(val url: String)
