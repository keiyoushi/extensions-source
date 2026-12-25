package eu.kanade.tachiyomi.extension.ko.kakaopage

import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Clock
import kotlin.time.Instant

@Serializable
class ResultDto<T>(private val message: String, private val result: T?) {
    fun get(): T = result ?: error(message)
}

@Serializable
class GenreListDto(@SerialName("subcat_opt") val genres: List<GenreDto>)

@Serializable
class GenreDto(val name: String, val param: String)

@Serializable
class MangaListDto(
    private val list: List<MangaDto>,
    @SerialName("is_end") private val isEnd: Boolean,
) {
    fun toMangasPage() = MangasPage(list.map { it.toSManga() }, !isEnd)
}

@Serializable
class MangaDto(
    @SerialName("series_id") private val id: Long,
    @SerialName("category_uid") private val category: Int,
    private val title: String,
    private val thumbnail: String?,
    @SerialName("asset_property") private val images: ImagesDto?,
) {
    val isWebtoon get() = category == WEBTOON

    fun toSManga() = SManga(
        url = id.toString(),
        title = title.trim(),
        thumbnailUrl = (thumbnail ?: images?.card)?.let { smallImageUrl(it) },
    )
}

// The lists by day have no cover, only one of these cards
@Serializable
class ImagesDto(
    @SerialName("card_set") private val cardSet: CardSetDto?,
    @SerialName("card_img") private val cardImage: String?,
) {
    val card get() = cardSet?.image ?: cardImage
}

@Serializable
class CardSetDto(@SerialName("background_img") val image: String?)

@Serializable
class RecommendationsDto(private val layout: List<SeriesListDto>) {
    val series get() = layout.flatMap { it.series }
}

@Serializable
class SeriesListDto(@SerialName("series_list") val series: List<MangaDto>)

@Serializable
class OverviewDto(val content: MangaDetailsDto)

@Serializable
class MangaDetailsDto(
    @SerialName("series_id") private val id: Long,
    @SerialName("category_uid") private val category: Int,
    @SerialName("sub_category") private val genre: String,
    private val title: String,
    private val thumbnail: String,
    @SerialName("land_thumbnail") private val banner: String?,
    @SerialName("age_grade") private val age: Int,
    @SerialName("on_issue") private val state: String,
    @SerialName("pub_period") private val days: String?,
    private val description: String,
    @SerialName("service_property") private val stats: StatsDto,
    @SerialName("operator_property") private val format: FormatDto,
) {
    val isWebtoon get() = category == WEBTOON

    fun toSManga(about: AboutDto) = SManga(
        url = id.toString(),
        title = title.trim(),
        thumbnailUrl = imageUrl(thumbnail),
        banner = banner?.let { imageUrl(it) },
        author = about.names("writer", "original_author"),
        artist = about.names("illustrator"),
        status = when (state) {
            "Y" -> SManga.Status.ONGOING
            "N" -> SManga.Status.COMPLETED
            "P" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        },
        contentRating = when {
            age >= ADULT_AGE -> SManga.ContentRating.Adults
            age > 0 -> SManga.ContentRating.Teen
            else -> SManga.ContentRating.Everyone
        },
        rating = stats.rating,
        description = MarkdownDescription.Builder().description(description).build(),
        genres = listOf(genre) + about.keywords,
        extraInfo = listOf(
            SManga.ExtraInfo("연재", days),
            SManga.ExtraInfo("발행자", about.publisher),
        ),
        stats = SManga.Stats(views = stats.views),
        readingMode = when {
            format.isManga -> SManga.ReadingMode.RightToLeft
            stats.isScroll -> SManga.ReadingMode.LongStrip
            else -> null
        },
    )
}

@Serializable
class StatsDto(
    @SerialName("view_count") val views: Long,
    @SerialName("rating_count") private val votes: Int = 0,
    @SerialName("rating_sum") private val ratingSum: Double = 0.0,
    private val preview: PreviewDto?,
) {
    val rating get() = SManga.Rating.of(ratingSum / votes, 10, votes)
    val isScroll get() = preview?.usingScroll == true
}

@Serializable
class PreviewDto(@SerialName("using_scroll") val usingScroll: Boolean = false)

@Serializable
class FormatDto(@SerialName("is_manga") val isManga: Boolean)

@Serializable
class AboutDto(
    @SerialName("theme_keyword_list") private val themes: List<ThemeDto>,
    @SerialName("author_list") private val authors: List<AuthorDto>,
    @SerialName("same_series_list") val editions: List<MangaDto>,
    private val detail: PublicationDto,
) {
    val keywords get() = themes.map { it.title }
    val publisher get() = detail.publisher

    fun names(vararg roles: String) = authors.filter { it.role in roles }.map { it.name }.distinct().joinToString()
}

@Serializable
class ThemeDto(val title: String)

@Serializable
class AuthorDto(val name: String, val role: String)

@Serializable
class PublicationDto(@SerialName("publisher_name") val publisher: String)

@Serializable
class ChapterListDto(private val list: List<ChapterEntryDto>) {
    fun toSChapters(seriesId: String) = list.map { it.item }.filter { it.isComic }.map { it.toSChapter(seriesId) }.asReversed()
}

@Serializable
class ChapterEntryDto(val item: ChapterDto)

@Serializable
class ChapterDto(
    @SerialName("product_id") private val id: Long,
    private val title: String,
    private val thumbnail: String,
    @SerialName("slide_type") private val type: String,
    @SerialName("is_free") private val isFree: Boolean,
    @SerialName("age_grade") private val age: Int = 0,
    @SerialName("start_sale_dt") private val releasedAt: String,
    @SerialName("free_change_dt") private val freeAt: String,
) {
    // Trailers and music videos have other types
    val isComic get() = type == "SD03"

    fun toSChapter(seriesId: String): SChapter {
        val released = Instant.tryParse(releasedAt)
        val free = Instant.tryParse(freeAt)
        val opensAt = when {
            // Adult chapters ask for a verified account, free or not
            age >= ADULT_AGE -> null
            isFree -> maxOf(released, free)
            free > Clock.System.now().toEpochMilliseconds() -> free
            else -> null
        }
        return SChapter(
            url = id.toString(),
            name = title.trim(),
            dateUpload = if (isFree) maxOf(released, free) else released,
            thumbnail = SChapter.Thumbnail(smallImageUrl(thumbnail), 0.7),
            contentAccess = when {
                opensAt == null -> SChapter.ContentAccess.Locked
                isFree -> SChapter.ContentAccess.Open
                else -> SChapter.ContentAccess.Scheduled(Instant.fromEpochMilliseconds(opensAt))
            },
            memo = buildJsonObject {
                put("series", seriesId)
                put("opensAt", opensAt)
            },
        )
    }
}

@Serializable
class ViewerDto(
    private val message: String?,
    @SerialName("viewer_data") private val data: ViewerDataDto?,
) {
    fun images() = data?.download?.files ?: error(message.orEmpty())
}

@Serializable
class ViewerDataDto(@SerialName("imageDownloadData") val download: DownloadDto)

@Serializable
class DownloadDto(val files: List<ImageDto>)

@Serializable
class ImageDto(
    @SerialName("secureUrl") val url: String,
    @SerialName("decryptKey") val key: String,
)

const val WEBTOON = 10
private const val ADULT_AGE = 19

private fun imageUrl(id: String) = "https://page-images.kakaoentcdn.com/download/resource?kid=$id"

private fun smallImageUrl(id: String) = "${imageUrl(id)}&filename=th3"
