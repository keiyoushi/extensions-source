package eu.kanade.tachiyomi.extension.ko.mrblue

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.jsoup.Jsoup
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Serializable
class MangaListDto(val contents: List<MangaDto>, val totalCount: Int)

@Serializable
class MangaDto(
    @SerialName("subdir") private val id: String,
    private val title: String,
    private val thumbnail: ThumbnailDto,
    // The volumes of other entries, sold together
    val isSpecialSet: Boolean,
) {
    fun toSManga() = SManga(
        url = id,
        title = title.trim(),
        thumbnailUrl = thumbnail.url.ifEmpty { null },
    )
}

@Serializable
class ThumbnailDto(val url: String)

@Serializable
class ProductResponseDto(
    @SerialName("prodInfo") private val product: ProductDto?,
    @SerialName("reviewInfo") private val reviews: ReviewsDto?,
    @SerialName("keywordTag") private val tags: List<TagDto> = emptyList(),
) {
    fun getProduct() = product?.takeIf { it.section != NOVEL } ?: error("웹툰이나 만화를 찾을 수 없습니다")

    fun toSManga() = getProduct().toSManga().apply {
        rating = reviews?.takeIf { it.count > 0 }?.let { SManga.Rating.of(it.point, 5, it.count) }
        genres = (genres + tags.map { it.keyword }.filterNot(SHOP_TAG_REGEX::matches)).distinct()
    }

    companion object {
        // Prices, lengths, offers and formats
        private val SHOP_TAG_REGEX = Regex("""\d.*|별점.*|댓글.*|.*무료.*|.*이벤트|정액제|스크롤|단행본|연재중|완결|대여|만화|웹툰|선물함|점핑패스|특가세트|캐시백|미블뿐|오리지널|패키지""")
    }
}

@Serializable
class ReviewsDto(val point: Double, val count: Int)

@Serializable
class TagDto(val keyword: String)

@Serializable
class ProductDto(
    @SerialName("pid") private val id: String,
    val section: String,
    private val title: String,
    @SerialName("thumbUrl") private val cover: String,
    @SerialName("thumbWideUrl") private val banner: String,
    val genreCode: String,
    @SerialName("category1") private val genre: String,
    private val summary: String,
    @SerialName("provider") private val publisher: String,
    val authors: List<AuthorDto>,
    private val age: Int,
    @SerialName("flagEnd") private val isCompleted: String,
    private val updateState: String,
    private val updateCycleType: String,
    private val updateCycle: String,
    private val pageType: String,
    @SerialName("viewCnt") private val views: Long,
) {
    fun toSManga() = SManga(
        url = id,
        title = title.trim(),
        thumbnailUrl = cover,
        banner = banner.ifEmpty { null },
        author = names { it.isWriter || it.isOriginalWriter },
        artist = names { it.isPainter },
        status = when {
            isCompleted == "Y" -> SManga.Status.COMPLETED
            updateState == "PAUSE" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.ONGOING
        },
        contentRating = when {
            age >= 19 -> SManga.ContentRating.Adults
            age > 0 -> SManga.ContentRating.Teen
            else -> SManga.ContentRating.Everyone
        },
        description = MarkdownDescription.Builder().description(Jsoup.parseBodyFragment(summary).body()).build(),
        genres = listOf(genre),
        extraInfo = listOf(
            SManga.ExtraInfo("연재", "$updateCycleType $updateCycle"),
            SManga.ExtraInfo("출판사", publisher),
        ),
        stats = SManga.Stats(views = views),
        readingMode = when (pageType) {
            "S" -> SManga.ReadingMode.LongStrip
            "PL" -> SManga.ReadingMode.RightToLeft
            "PR" -> SManga.ReadingMode.LeftToRight
            else -> null
        },
    )

    private fun names(predicate: (AuthorDto) -> Boolean) = authors.filter(predicate).joinToString { it.name }
}

@Serializable
class AuthorDto(
    @SerialName("authorId") val id: Long,
    @SerialName("authorName") val name: String,
    val isWriter: Boolean,
    val isPainter: Boolean,
    val isOriginalWriter: Boolean,
)

@Serializable
class RelatedDto(
    @SerialName("SwapBundle") private val volumes: RelatedListDto?,
    @SerialName("SwapOriginalRevision") private val revisions: RelatedListDto?,
    @SerialName("RelatedSeries") private val series: RelatedListDto?,
    @SerialName("related") private val byAuthors: RelatedListDto?,
    @SerialName("DibsTogether") private val byReaders: RelatedListDto?,
) {
    val products get() = listOfNotNull(volumes, revisions, series, byAuthors, byReaders).flatMap { it.products }
}

@Serializable
class RelatedListDto(@SerialName("productList") val products: List<RelatedProductDto>)

@Serializable
class RelatedProductDto(
    @SerialName("pid") private val id: String,
    private val section: String,
    private val title: String,
    @SerialName("thumbUrl") private val cover: String,
    val isAdult: Boolean,
) {
    val isNovel get() = section == NOVEL

    fun toSManga() = SManga(
        url = id,
        title = title.trim(),
        thumbnailUrl = cover.takeIf { it.startsWith("https://") },
    )
}

@Serializable
class VolumeListDto(@SerialName("volList") val volumes: List<VolumeDto>)

@Serializable
class VolumeDto(
    @SerialName("no") private val index: Int,
    private val title: String,
    private val subTitle: String?,
    @SerialName("thumbUrl") private val thumbnail: String,
    private val startDate: String,
    private val needLogin: Boolean,
    private val rentalInfo: OfferDto,
    private val buyInfo: OfferDto,
    private val ticketInfo: OfferDto,
) {
    fun toSChapter(mangaId: String, isLoggedIn: Boolean): SChapter {
        val title = title.trim()
        val volume = VOLUME_REGEX.matchEntire(title)?.groupValues?.get(1)?.toInt()
        val isOwned = rentalInfo.isAuth || buyInfo.isAuth || ticketInfo.isAuth
        val isFree = rentalInfo.price == "0" || buyInfo.price == "0"
        return SChapter(
            url = index.toString(),
            name = listOfNotNull(title, subTitle?.trim()?.ifEmpty { null }).joinToString(" - "),
            volume = volume,
            number = when {
                volume != null || title.none { it.isDigit() } -> null
                CHAPTER_REGEX.matches(title) -> title.dropLast(1).replace('-', '.').toDouble()
                // Seasons and side stories count from 1 again
                else -> index.toDouble()
            },
            dateUpload = DATE_FORMAT.tryParseDateTime(startDate, ZoneId.of("Asia/Seoul")),
            thumbnail = SChapter.Thumbnail(thumbnail, if (mangaId.startsWith("wt_")) 1.3 else 0.7),
            contentAccess = when {
                // Most free volumes are for members only
                !needLogin || (isFree && isLoggedIn) -> SChapter.ContentAccess.Open
                isOwned -> SChapter.ContentAccess.Unlocked
                else -> SChapter.ContentAccess.Locked
            },
            memo = buildJsonObject {
                put("manga", mangaId)
                put("isPaid", !isFree && !isOwned)
            },
        )
    }

    companion object {
        private val VOLUME_REGEX = Regex("""(\d+)권""")
        private val CHAPTER_REGEX = Regex("""\d+(-\d)?[화회]""")
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss", Locale.ROOT)
    }
}

@Serializable
class OfferDto(val price: String, val isAuth: Boolean)

@Serializable
class PagesDto(
    private val sd: List<PageDto>,
    private val hd: List<PageDto>,
) {
    val images get() = hd.map { "https://comicshd-c.mrblue.com${it.path}" }
        .ifEmpty { sd.map { "https://comics-c.mrblue.com${it.path}" } }
}

@Serializable
class PageDto(val path: String)

private const val NOVEL = "EB"
