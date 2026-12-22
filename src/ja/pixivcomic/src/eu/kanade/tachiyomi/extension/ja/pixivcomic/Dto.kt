package eu.kanade.tachiyomi.extension.ja.pixivcomic

import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.utils.MarkdownDescription
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.Jsoup

@Serializable
class ApiResponse<T>(
    val data: T,
)

@Serializable
class PopularResponse(
    val ranking: List<Ranking>,
)

@Serializable
class Ranking(
    private val id: Int,
    private val title: String,
    @SerialName("main_image_url") private val mainImageUrl: String?,
) {
    fun toSManga() = SManga(
        url = id.toString(),
        title = title,
        thumbnailUrl = mainImageUrl?.originalImageUrl(),
    )
}

@Serializable
class SeriesResponse(
    @SerialName("next_page_number") private val nextPageNumber: Int?,
    @SerialName("next_url") private val nextUrl: String?,
    @SerialName("official_works") val officialWorks: List<OfficialWork>,
) {
    fun hasNextPage() = nextPageNumber != null || nextUrl != null
}

@Serializable
class StoreSearchResponse(
    @SerialName("next_page_number") private val nextPageNumber: Int?,
    @SerialName("next_url") private val nextUrl: String?,
    val products: List<Product>,
) {
    fun hasNextPage() = nextPageNumber != null || nextUrl != null
}

@Serializable
class Product(
    private val key: String,
    private val title: String,
    private val explanation: String?,
    @SerialName("image_url") private val imageUrl: String?,
    @SerialName("author_name") private val authorName: String?,
    @SerialName("official_work_id") private val officialWorkId: Int?,
) {
    fun toSManga() = SManga(
        url = officialWorkId?.toString() ?: key,
        title = title,
        description = MarkdownDescription.Builder()
            .description(explanation?.let { Jsoup.parseBodyFragment(it).body() })
            .build(),
        author = authorName,
        thumbnailUrl = imageUrl?.originalImageUrl(),
        memo = buildJsonObject {
            if (officialWorkId == null) {
                put("store", "1")
            }
        },
    )
}

@Serializable
class OfficialWork(
    private val id: Int,
    private val name: String,
    private val author: String?,
    private val description: String?,
    private val categories: List<Genres>?,
    private val magazine: Magazine?,
    private val tags: List<Genres>?,
    @SerialName("store_product_key") val storeProductKey: String?,
    private val image: Image?,
) {
    fun toSManga() = SManga(
        url = id.toString(),
        title = name,
        description = MarkdownDescription.Builder()
            .description(description?.let { Jsoup.parseBodyFragment(it).body() })
            .build(),
        extraInfo = listOf(SManga.ExtraInfo("掲載誌", magazine?.name)),
        author = author,
        genres = categories?.map { it.name }.orEmpty() + tags?.map { it.name }.orEmpty(),
        thumbnailUrl = image?.mainBig,
    )
}

@Serializable
class Image(
    @SerialName("main_big") val mainBig: String?,
)

@Serializable
class Magazine(
    val name: String,
)

@Serializable
class Genres(
    val name: String,
)

@Serializable
class DetailsResponse(
    @SerialName("official_work") val officialWork: OfficialWork,
)

@Serializable
class ChapterResponse(
    val episodes: List<Episodes>,
)

@Serializable
class Episodes(
    val episode: Episode?,
)

@Serializable
class Episode(
    private val id: Int,
    @SerialName("numbering_title") private val numberingTitle: String,
    @SerialName("sub_title") private val subTitle: String?,
    @SerialName("read_start_at") private val readStartAt: Long?,
    private val state: String?,
) {
    val isLocked: Boolean
        get() = state != "readable"

    fun toSChapter(): SChapter {
        val title = if (subTitle.isNullOrEmpty()) "" else ": $subTitle"
        return SChapter(
            url = id.toString(),
            name = numberingTitle + title,
            dateUpload = readStartAt ?: 0L,
            contentAccess = if (isLocked) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open,
        )
    }
}

@Serializable
class ProductResponse(
    val product: Product,
    val variants: List<Variant>,
)

@Serializable
class VolumeResponse(
    val variants: List<Variant>,
)

@Serializable
class Variant(
    private val sku: String,
    private val name: String,
    @SerialName("permit_start_on") private val permitStartOn: Long?,
    private val price: Price?,
    @SerialName("purchased_at") private val purchasedAt: Long?,
) {
    val isLocked: Boolean
        get() = purchasedAt == null && price?.value != 0

    fun toSChapter(): SChapter = SChapter(
        url = sku,
        name = name,
        dateUpload = permitStartOn ?: 0L,
        contentAccess = if (isLocked) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open,
    )
}

@Serializable
class Price(
    val value: Int?,
)

@Serializable
class PageProps(
    val salt: String,
)

@Serializable
class ViewerResponse(
    @SerialName("reading_episode") val readingEpisode: ReadingEpisode,
)

@Serializable
class ReadingEpisode(
    val pages: List<Page>?,
)

@Serializable
class Page(
    val url: String,
    val key: String?,
    @SerialName("gridsize") val gridSize: Int = 32,
)

@Serializable
class CategoryResponse(
    val categories: List<Category>,
)

@Serializable
class Category(
    val name: String,
)

private fun String.originalImageUrl() = toHttpUrl().newBuilder()
    .removePathSegment(1)
    .removePathSegment(0)
    .build()
    .toString()
