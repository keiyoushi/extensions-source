package eu.kanade.tachiyomi.extension.en.neonichiban

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.Locale
import kotlin.time.Instant

// Set on issues that cost money and aren't in the user's collection
const val PAID_KEY = "paid"

private const val COVER_RATIO = 0.65

@Serializable
class SeriesRunListDto(
    @SerialName("pages_count") val pagesCount: Int,
    @SerialName("series_run") val seriesRuns: List<SeriesRunDto>,
)

@Serializable
class SeriesRunResponseDto(
    @SerialName("series_run") val seriesRun: SeriesRunDto,
)

@Serializable
class SeriesRunDto(
    val id: Int,
    private val title: String,
    private val cover: ImageDto?,
    private val banner: BannerDto?,
    private val description: String?,
    private val publisher: PublisherDto?,
    @SerialName("end_date") private val endDate: String?,
    // Only in the run's own response, not in lists or issues
    val series: SeriesDto?,
) {
    fun toSManga() = SManga(
        url = id.toString(),
        title = title,
        thumbnailUrl = cover?.url,
    )

    fun toSManga(series: SeriesDto, firstIssue: IssueDto?) = toSManga().apply {
        val synopsis = listOf(this@SeriesRunDto.description, series.description, firstIssue?.description).firstOrNull { !it.isNullOrEmpty() }
        banner = this@SeriesRunDto.banner?.url
        author = firstIssue?.creditsOf("Writer")
        artist = firstIssue?.creditsOf("Artist", "Penciller")
        contentRating = firstIssue?.contentRating
        status = if (endDate == null) SManga.Status.ONGOING else SManga.Status.COMPLETED
        description = MarkdownDescription.Builder().description(synopsis).build()
        genres = listOfNotNull(series.category?.replaceFirstChar { it.uppercase() }) + firstIssue?.genres.orEmpty().map { it.name }
        readingMode = when (series.readingDirection) {
            "rtl" -> SManga.ReadingMode.RightToLeft
            "ltr" -> SManga.ReadingMode.LeftToRight
            else -> null
        }
        extraInfo = listOf(
            SManga.ExtraInfo("Publisher", publisher?.name),
            SManga.ExtraInfo("Imprint", firstIssue?.imprintName),
            SManga.ExtraInfo("Age rating", firstIssue?.ageRating),
            SManga.ExtraInfo("Inker", firstIssue?.creditsOf("Inker")),
            SManga.ExtraInfo("Colorist", firstIssue?.creditsOf("Colorist")),
            SManga.ExtraInfo("Letterer", firstIssue?.creditsOf("Letterer")),
            SManga.ExtraInfo("Cover artist", firstIssue?.creditsOf("Cover Artist")),
        )
    }
}

@Serializable
class SeriesResponseDto(
    val series: SeriesDto,
)

@Serializable
class SeriesDto(
    val id: Int,
    val description: String?,
    @SerialName("series_category") val category: String?,
    @SerialName("reading_direction") val readingDirection: String?,
)

@Serializable
class ImageDto(
    @SerialName("original_url") val url: String?,
    @SerialName("medium_url") val thumbnailUrl: String?,
)

@Serializable
class BannerDto(
    @SerialName("series_run_banner_url") val url: String?,
)

@Serializable
class PublisherListDto(
    val publishers: List<PublisherDto>,
)

@Serializable
class PublisherDto(
    val name: String,
    val slug: String,
)

@Serializable
class IssueListDto(
    @SerialName("pages_count") val pagesCount: Int,
    val issues: List<IssueRowDto>,
)

@Serializable
class IssueRowDto(
    val id: Int,
    val uuid: String,
    @SerialName("full_title") private val fullTitle: String,
    @SerialName("price_usd") private val priceCents: Int,
    @SerialName("original_publication_date") private val publicationDate: String?,
    private val cover: ImageDto?,
) {
    private val isFree get() = priceCents == 0

    fun toSChapter(isOwned: Boolean) = SChapter(
        url = id.toString(),
        name = fullTitle,
        dateUpload = Instant.tryParse(publicationDate),
        contentAccess = if (isOwned) SChapter.ContentAccess.Unlocked else SChapter.ContentAccess.Locked,
        thumbnail = cover?.thumbnailUrl?.let { SChapter.Thumbnail(it, COVER_RATIO) },
        note = when {
            isOwned -> null
            isFree -> "Free"
            else -> "$%.2f".format(Locale.ROOT, priceCents / 100.0)
        },
        memo = buildJsonObject { if (!isFree && !isOwned) put(PAID_KEY, true) },
    )
}

@Serializable
class IssueResponseDto(
    val issue: IssueDto,
)

@Serializable
class IssueDto(
    val description: String?,
    private val creators: List<CreditDto>,
    val genres: List<GenreDto>,
    @SerialName("age_rating") val ageRating: String?,
    @SerialName("publisher_imprint") private val imprint: ImprintDto?,
    @SerialName("series_run") val seriesRun: SeriesRunDto,
) {
    // "primary" is the publisher itself
    val imprintName get() = imprint?.takeIf { it.type == "imprint" }?.name

    // Publishers write it their own way: "12+", "9", "all-ages", "T+"
    val contentRating get() = when (ageRating?.takeWhile { it.isDigit() }?.toIntOrNull()) {
        null -> when (ageRating) {
            "all-ages" -> SManga.ContentRating.Everyone
            "T", "T+", "Teen", "Teen+" -> SManga.ContentRating.Teen
            "M", "Mature" -> SManga.ContentRating.Mature
            else -> null
        }
        in 0..11 -> SManga.ContentRating.Everyone
        in 12..15 -> SManga.ContentRating.Teen
        in 16..17 -> SManga.ContentRating.Mature
        else -> SManga.ContentRating.Adults
    }

    fun creditsOf(vararg roles: String): String? = creators.filter { it.role in roles }
        .map { it.creator.name }
        .distinct()
        .takeIf { it.isNotEmpty() }
        ?.joinToString()
}

@Serializable
class ImprintDto(
    val name: String,
    @SerialName("imprint_type") val type: String?,
)

@Serializable
class CreditDto(
    val creator: CreatorDto,
    @SerialName("creator_role") val role: String,
)

@Serializable
class CreatorDto(
    @SerialName("display_name") val name: String,
)

@Serializable
class GenreDto(
    val name: String,
)

@Serializable
class CollectionDto(
    @SerialName("pages_count") val pagesCount: Int,
    @SerialName("series_runs") val seriesRuns: List<CollectionSeriesRunDto>,
)

@Serializable
class CollectionSeriesRunDto(
    val uuid: String,
)

@Serializable
class OwnedDto(
    val uuids: Set<String>,
)

@Serializable
class ReaderDto(
    private val issue: ReaderIssueDto,
) {
    val imageUrls get() = with(issue.frameflow) { listOf(cover.url) + pages.map { it.image.url } }
}

@Serializable
class ReaderIssueDto(
    val frameflow: FrameflowDto,
)

@Serializable
class FrameflowDto(
    @SerialName("cover_image") val cover: PageImageDto,
    val pages: List<ReaderPageDto>,
)

@Serializable
class ReaderPageDto(
    val image: PageImageDto,
)

@Serializable
class PageImageDto(
    val url: String,
)
