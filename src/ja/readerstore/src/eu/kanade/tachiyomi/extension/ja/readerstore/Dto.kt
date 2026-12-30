package eu.kanade.tachiyomi.extension.ja.readerstore

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.toMarkdown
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
class SearchResponse(
    val response: Response,
)

@Serializable
class Response(
    private val numFound: Int,
    private val start: Int,
    val docs: List<Doc>,
) {
    fun hasNextPage() = start + docs.size < numFound
}

@Serializable
class Doc(
    private val iid: String,
    @SerialName("first_thumbnail_s") private val firstThumbnailS: String?,
    @SerialName("thumbnail_sm") private val thumbnailSm: List<String>?,
    @SerialName("name_su") private val nameSu: String,
) {
    fun toSManga() = SManga.create().apply {
        url = iid
        title = nameSu
        thumbnailUrl = (thumbnailSm?.firstOrNull() ?: firstThumbnailS)?.let { raw ->
            raw.substringBefore(",") + SIZES.firstOrNull { it in raw }
        }
    }
}

private val SIZES = listOf("XLARGE.jpg", "LARGE.jpg", "MIDDLE.jpg", "SMALL.jpg")

@Serializable
class MangaResponseItem(
    private val aid: String,
    private val detail: Detail,
    private val title: Title,
    private val authors: List<Author>?,
    private val floor: Floor?,
    private val price: Price?,
    private val browserView: BrowserView?,
) {
    fun toSManga(baseUrl: String) = SManga.create().apply {
        title = this@MangaResponseItem.title.titleNm
        author = authors?.joinToString { it.authorNm }
        description = detail.titleExplanationLong?.let { Jsoup.parseBodyFragment(it).toMarkdown() }
        if (detail.adultLevel == 1) contentRating = SManga.ContentRating.Adults
        extraInfo = listOf(
            SManga.ExtraInfo("Magazine", detail.magazineNm),
            SManga.ExtraInfo("Label", detail.labelNm),
            SManga.ExtraInfo("Publisher", detail.publisherNm),
        )
        genres = floor?.genres?.map { it.genreNm }.orEmpty()
        thumbnailUrl = baseUrl + (detail.rsThumbnailLL ?: detail.rsThumbnailL ?: detail.rsThumbnailM ?: detail.rsThumbnailS)
    }

    val isLocked: Boolean
        get() = price?.priceIncludeTax != 0 && browserView?.isBrowseSample == false && detail.paidVersionAid == null

    val isPreview: Boolean
        get() = price?.priceIncludeTax != 0 && browserView?.isBrowseSample == true && detail.paidVersionAid == null

    fun toSChapter(): SChapter = SChapter.create().apply {
        val preview = if (isPreview) "(Preview) " else ""
        url = aid
        name = preview + detail.contentsNm
        contentAccess = if (isLocked || isPreview) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open
        dateUpload = dateFormat.tryParseDateTime(detail.originalPublicDt)
        volume = title.titleIndexSeqNo
        memo = buildJsonObject {
            put("isSample", isPreview)
        }
    }
}

private val dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT).withZone(ZoneId.of("Asia/Tokyo"))

@Serializable
class Detail(
    val contentsNm: String,
    val magazineNm: String?,
    val labelNm: String?,
    val publisherNm: String?,
    val rsThumbnailLL: String?,
    val rsThumbnailL: String?,
    val rsThumbnailM: String?,
    val rsThumbnailS: String?,
    val adultLevel: Int?,
    val paidVersionAid: String?,
    val titleExplanationLong: String?,
    val originalPublicDt: String?,
)

@Serializable
class Title(
    val titleNm: String,
    val titleIndexSeqNo: Int?,
)

@Serializable
class Author(
    val authorNm: String,
)

@Serializable
class Floor(
    val genres: List<Genre>?,
)

@Serializable
class Genre(
    val genreNm: String,
)

@Serializable
class Price(
    val priceIncludeTax: Int?,
)

@Serializable
class BrowserView(
    val isBrowseSample: Boolean?,
)

@Serializable
class TokenResponse(
    val token: Token,
)

@Serializable
class Token(
    val authToken: String,
    val uuid: String,
    val browserContentsId: String,
)

@Serializable
class MetaResponse(
    val data: MetaData,
)

@Serializable
class MetaData(
    val type: String,
    val page: MetaPage,
)

@Serializable
class MetaPage(
    val all: Int?,
)

@Serializable
class ImageResponse(
    val data: Data,
)

@Serializable
class Data(
    val url: String,
    val meta: List<Meta>,
)

@Serializable
class Meta(
    val isCrypted: Boolean,
    val isScrambled: Boolean,
    val mimetype: String,
    val width: Int,
    val height: Int,
)
