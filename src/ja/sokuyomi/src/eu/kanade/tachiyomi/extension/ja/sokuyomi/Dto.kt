package eu.kanade.tachiyomi.extension.ja.sokuyomi

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.tryParse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNames
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Instant

// Variables
@Suppress("unused")
@Serializable
class ListVariables(
    private val perPage: Int,
    private val pageNumber: Int,
    private val field: String,
    private val sort: String,
    private val keyword: String?,
    private val tagSlug: String?,
)

@Suppress("unused")
@Serializable
class DetailsVariables(
    private val titleSlug: String,
    private val pageNumber: Int,
)

@Suppress("unused")
@Serializable
class ViewerVariables(
    private val slug: String,
)

@Suppress("unused")
@Serializable
class LoginVariables(
    @SerialName("mail_address") private val mailAddress: String,
    private val password: String,
)

@Suppress("unused")
@Serializable
class RefreshVariables(
    @SerialName("refresh_token") private val refreshToken: String,
)

// Responses
@Serializable
class SeriesResponse(
    val listTitle: ListTitle,
)

@Serializable
class ListTitle(
    val pageInfo: PageInfo,
    val edges: List<Edge>,
)

@Serializable
class PageInfo(
    private val totalPage: Int,
    private val currentPage: Int,
) {
    fun hasNextPage() = (currentPage + 1) < totalPage
}

@Serializable
class Edge(
    val node: Node,
)

@Serializable
class Node(
    private val name: String,
    private val slug: String,
    @SerialName("title_cover") private val titleCover: TitleCover?,
) {
    fun toSManga(cdnUrl: String) = SManga(
        url = slug,
        title = name,
        thumbnailUrl = titleCover?.key?.let { "$cdnUrl/$it" },
    )
}

@Serializable
class TitleCover(
    val key: String?,
    @SerialName("origin_key") val originKey: String?,
)

@Serializable
class DetailsResponse(
    val getTitle: GetTitle,
    val listVolume: ChapterList,
    val listChapter: ChapterList,
) {
    fun hasNextPage() = listVolume.pageInfo.hasNextPage() || listChapter.pageInfo.hasNextPage()
}

@Serializable
class GetTitle(
    private val name: String,
    @SerialName("name_hiragana") private val nameHiragana: String?,
    @SerialName("name_katakana") private val nameKatakana: String?,
    private val description: String?,
    @SerialName("is_adult") private val isAdult: Boolean?,
    @SerialName("is_finished") private val isFinished: Boolean?,
    private val label: Label?,
    private val genre: Genre?,
    @SerialName("title_cover") private val titleCover: TitleCover?,
    private val authors: List<Author>?,
    private val tags: List<Tag>?,
) {
    fun toSManga(slug: String, cdnUrl: String) = SManga(
        url = slug,
        title = name,
        altTitles = listOfNotNull(nameHiragana, nameKatakana),
        thumbnailUrl = titleCover?.originKey?.let { "$cdnUrl/$it" },
        author = authors?.joinToString { it.name },
        status = if (isFinished == true) SManga.Status.COMPLETED else SManga.Status.ONGOING,
        contentRating = if (isAdult == true) SManga.ContentRating.Adults else null,
        description = MarkdownDescription.Builder().description(description).build(),
        genres = buildList {
            genre?.name?.let { add(it) }
            tags?.mapTo(this) { it.name }
        },
        extraInfo = listOf(SManga.ExtraInfo("Publisher", label?.publisher?.name)),
    )
}

@Serializable
class Label(
    val publisher: Publisher?,
)

@Serializable
class Publisher(
    val name: String?,
)

@Serializable
class Author(
    val name: String,
)

@Serializable
class Genre(
    val name: String?,
)

@Serializable
class Tag(
    val name: String,
)

@Serializable
class ChapterList(
    val pageInfo: PageInfo,
    val edges: List<ChapterEdge>,
)

@Serializable
class ChapterEdge(
    val node: ChapterNode,
)

@Serializable
class ChapterNode(
    @JsonNames("volume_number", "chapter_number") private val number: Double?,
    private val name: String,
    @SerialName("consumption_coin") private val consumptionCoin: Int?,
    @SerialName("opend_at") private val opendAt: String?,
    private val slug: String,
    @SerialName("is_purchase") private val isPurchase: Boolean?,
    @SerialName("is_available_for_sale") private val isAvailableForSale: Boolean?,
    @JsonNames("volume_consumption_coin", "chapter_consumption_coin") private val campaignCoin: ConsumptionCoin?,
) {
    val isLocked: Boolean
        get() = consumptionCoin != 0 && isPurchase != true && (campaignCoin?.consumptionCoin != 0 || isAvailableForSale != true)

    fun toSChapter(type: String) = SChapter(
        url = slug,
        name = name,
        volume = number?.toInt().takeIf { type == "volume" },
        number = number.takeIf { type == "chapter" } ?: Double.NaN,
        dateUpload = Instant.tryParse(opendAt),
        contentAccess = if (isLocked) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open,
        memo = buildJsonObject { put("type", type) },
    )
}

@Serializable
class ConsumptionCoin(
    @SerialName("consumption_coin") val consumptionCoin: Int,
)

@Serializable
class ViewerResponse(
    @JsonNames("getVolumeViewer", "getChapterViewer") val viewer: Viewer,
)

@Serializable
class Viewer(
    @JsonNames("volume_pages", "chapter_pages") val pages: List<ViewerPage>,
)

@Serializable
class ViewerPage(
    @SerialName("page_number") val pageNumber: Int,
    val key: String,
)

@Serializable
class LoginResponse(
    val signin: Signin,
)

@Serializable
class RefreshResponse(
    val token: Signin,
)

@Serializable
class Signin(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String,
    @SerialName("expires_at") val expiresAt: Long,
)
